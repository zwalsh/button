package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.config.KeyColumn
import org.jdbi.v3.sqlobject.config.ValueColumn
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.sqlobject.statement.SqlUpdate
import sh.zachwal.button.db.jdbi.LongestPress
import sh.zachwal.button.db.jdbi.Press
import sh.zachwal.button.db.jdbi.RecentPressCount
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.stream.Stream

interface PressDAO {

    @SqlQuery(
        """
            insert into public.press (remote, contact_id) values (:remote, :contactId)
            returning *
        """
    )
    fun createPress(remote: String, contactId: Int?): Press

    @SqlQuery(
        """
            insert into public.press (remote, contact_id, time) values (:remote, :contactId, :time)
            returning *
        """
    )
    fun createPressAtTime(remote: String, contactId: Int?, time: Instant): Press

    /**
     * Records when a press ended. Only sets released_at the first time (a release followed by a
     * disconnect won't overwrite it). Returns false if the press doesn't exist or was already released.
     */
    @SqlUpdate(
        """
            update public.press set released_at = :releasedAt
            where id = :id and released_at is null
        """
    )
    fun markReleased(id: Int, releasedAt: Instant): Boolean

    @SqlQuery(
        "select count(*) from public.press where time > ?"
    )
    fun countSince(time: Instant): Long

    @SqlQuery(
        """
            select name, count(*), max(time) as mostRecent
            from press p
                left join contact c on p.contact_id = c.id
            where time > now() -interval '7 day'
            group by name
            order by max(time) desc;
        """
    )
    fun recentPresses(): List<RecentPressCount>

    @SqlQuery(
        """
            select * 
            from public.press 
            where contact_id = :contactId 
            order by time;
        """
    )
    fun allPressesForContact(contactId: Int): Stream<Press>

    @SqlQuery(
        """
        select min(time) from public.press where contact_id = :contactId
        """
    )
    fun firstPressTimestampForContact(contactId: Int): Timestamp?

    @SqlQuery(
        """
        select date(time at time zone 'UTC') as date, count(*) as press_count
        from public.press
        where contact_id = :contactId and date(time at time zone 'UTC') between :startDate and :endDate
        group by date
        order by date
        """
    )
    @KeyColumn("date")
    @ValueColumn("press_count")
    fun aggregatePressCountsByDate(
        contactId: Int,
        startDate: LocalDate,
        endDate: LocalDate
    ): Map<LocalDate, Int>

    @KeyColumn("contact_id")
    @ValueColumn("count")
    @SqlQuery(
        """
        select contact_id, count(*) as count
        from press
        where time >= :since and contact_id is not null
        group by contact_id
        """
    )
    fun countByContactSince(since: Instant): Map<Int, Long>

    @KeyColumn("contact_id")
    @ValueColumn("count")
    @SqlQuery(
        """
        select contact_id, count(*) as count
        from press
        where time >= :start and time < :end and contact_id is not null
        group by contact_id
        """
    )
    fun countByContactBetween(start: Instant, end: Instant): Map<Int, Long>

    /**
     * How long each person has pressed since [dayStart], in milliseconds. A person's overlapping presses count once,
     * and presses that began before [dayStart] count only from then. Presses with no released_at are skipped.
     *
     * People are identified by contact id, or by remote when there is no contact. [searchFrom] is the earliest press
     * start to look at, so the query can use the index on time.
     */
    @KeyColumn("person")
    @ValueColumn("millis")
    @SqlQuery(
        """
        select person, cast(sum(extract(epoch from upper(pressing) - lower(pressing))) * 1000 as bigint) as millis
        from (
            select coalesce(cast(contact_id as text), remote) as person,
                unnest(range_agg(tstzrange(greatest(time, :dayStart), released_at))) as pressing
            from public.press
            where time >= :searchFrom and released_at > :dayStart and released_at > time
            group by person
        ) merged
        group by person
        """
    )
    fun pressMillisByPersonSince(dayStart: Instant, searchFrom: Instant): Map<String, Long>

    /**
     * Each contact's longest press that started at or after [since], longest first. Presses under a second, still open,
     * or with no contact are skipped.
     *
     * The 1-second condition has to match the where clause of idx_press_long_duration, or Postgres can't use that index.
     */
    @SqlQuery(
        """
        select c.name, best.time, best.released_at
        from (
            select distinct on (contact_id) contact_id, time, released_at
            from public.press
            where released_at - time >= interval '1 second' and time >= :since and contact_id is not null
            order by contact_id, released_at - time desc, time
        ) best
            join public.contact c on c.id = best.contact_id
        order by best.released_at - best.time desc, best.time
        limit :limit
        """
    )
    fun longestPressByContact(since: Instant, limit: Int): List<LongestPress>
}
