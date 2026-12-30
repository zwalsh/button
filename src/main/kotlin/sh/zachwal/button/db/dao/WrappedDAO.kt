package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.customizer.BindBean
import org.jdbi.v3.sqlobject.statement.SqlBatch
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.sqlobject.statement.SqlUpdate
import sh.zachwal.button.db.jdbi.BiggestParty
import sh.zachwal.button.db.jdbi.BusiestMinute
import sh.zachwal.button.db.jdbi.HourlyPresses
import sh.zachwal.button.db.jdbi.LongestSession
import sh.zachwal.button.db.jdbi.PressedTogether
import sh.zachwal.button.db.jdbi.StoredWrappedStats
import sh.zachwal.button.db.jdbi.TextsAnswered
import sh.zachwal.button.db.jdbi.TextsTriggered
import sh.zachwal.button.db.jdbi.WrappedLink
import java.time.Instant

interface WrappedDAO {

    /**
     * Presses per person for each Eastern hour that has any. Signed-out presses have a null contactId.
     */
    @SqlQuery(
        """
            select
              contact_id,
              (time at time zone 'America/New_York')::date as date,
              extract(hour from time at time zone 'America/New_York')::int as hour,
              count(*) as presses
            from press
            where time >= :from and time < :to
            group by 1, 2, 3
        """
    )
    fun hourlyPresses(from: Instant, to: Instant): List<HourlyPresses>

    /**
     * Each contact's most presses in any 60 seconds, not just clock minutes. The earliest wins a tie.
     */
    @SqlQuery(
        """
            select distinct on (contact_id) contact_id, time as started_at, presses
            from (
              select contact_id, time,
                count(*) over (
                  partition by contact_id order by time
                  range between current row and interval '59.999999 seconds' following
                ) as presses
              from press
              where time >= :from and time < :to and contact_id is not null
            ) minutes
            order by contact_id, presses desc, time
        """
    )
    fun busiestMinutes(from: Instant, to: Instant): List<BusiestMinute>

    /**
     * Notifications each contact set off, and the texts those sent to other people. Someone texted
     * twice for one notification counts once.
     */
    @SqlQuery(
        """
            select
              n.triggered_by_contact_id as contact_id,
              count(distinct n.id) as notifications,
              count(distinct (s.notification_id, s.contact_id))
                filter (where s.contact_id <> n.triggered_by_contact_id) as texts
            from notification n
              left join sent_message s on s.notification_id = n.id
            where n.sent_date >= :from and n.sent_date < :to and n.triggered_by_contact_id is not null
            group by n.triggered_by_contact_id
        """
    )
    fun textsTriggered(from: Instant, to: Instant): List<TextsTriggered>

    /**
     * The clock minute each contact shared with the most other contacts. The earliest wins a tie, and
     * contacts who never shared one are left out.
     */
    @SqlQuery(
        """
            with active as (
              select distinct contact_id, date_trunc('minute', time) as minute
              from press
              where time >= :from and time < :to and contact_id is not null
            ),
            sizes as (
              select minute, count(*) as size from active group by minute having count(*) > 1
            ),
            biggest as (
              select distinct on (a.contact_id) a.contact_id, a.minute
              from active a join sizes s on s.minute = a.minute
              order by a.contact_id, s.size desc, a.minute
            )
            select b.contact_id, b.minute, array_agg(o.contact_id order by o.contact_id) as other_contact_ids
            from biggest b join active o on o.minute = b.minute and o.contact_id <> b.contact_id
            group by b.contact_id, b.minute
        """
    )
    fun biggestParties(from: Instant, to: Instant): List<BiggestParty>

    /**
     * Every pair of contacts who pressed in the same clock minute, once in each direction.
     */
    @SqlQuery(
        """
            with active as (
              select distinct contact_id, date_trunc('minute', time) as minute
              from press
              where time >= :from and time < :to and contact_id is not null
            ),
            totals as (
              select contact_id, count(*) as minutes from active group by contact_id
            ),
            pairs as (
              select a.contact_id, b.contact_id as other_contact_id, count(*) as shared
              from active a join active b on b.minute = a.minute and b.contact_id <> a.contact_id
              group by a.contact_id, b.contact_id
            )
            select
              p.contact_id,
              p.other_contact_id,
              p.shared as shared_minutes,
              mine.minutes + theirs.minutes - p.shared as combined_minutes
            from pairs p
              join totals mine on mine.contact_id = p.contact_id
              join totals theirs on theirs.contact_id = p.other_contact_id
        """
    )
    fun pressedTogether(from: Instant, to: Instant): List<PressedTogether>

    /**
     * Each contact's longest run of presses without a gap of more than a minute.
     */
    @SqlQuery(
        """
            with gaps as (
              select contact_id, time,
                time - lag(time) over (partition by contact_id order by time) > interval '60 seconds' as new_session
              from press
              where time >= :from and time < :to and contact_id is not null
            ),
            numbered as (
              select contact_id, time,
                count(*) filter (where new_session) over (partition by contact_id order by time) as session
              from gaps
            )
            select distinct on (contact_id)
              contact_id,
              min(time) as started_at,
              (extract(epoch from max(time) - min(time)) * 1000)::bigint as millis
            from numbered
            group by contact_id, session
            order by contact_id, millis desc, started_at
        """
    )
    fun longestSessions(from: Instant, to: Instant): List<LongestSession>

    /**
     * How often each contact pressed within 10 minutes of a text that someone else set off. Texts that
     * arrived while they were already pressing (in the 10 minutes before) don't count.
     */
    @SqlQuery(
        """
            with texts as (
              select s.contact_id, s.notification_id, min(s.sent_date) as sent_date
              from sent_message s join notification n on n.id = s.notification_id
              where s.sent_date >= :from and s.sent_date < :to
                and n.triggered_by_contact_id is distinct from s.contact_id
              group by s.contact_id, s.notification_id
            )
            select
              t.contact_id,
              count(*) as answered,
              (extract(epoch from min(answer.time - t.sent_date)) * 1000)::bigint as fastest_millis
            from texts t
              cross join lateral (
                select min(p.time) as time from press p
                where p.contact_id = t.contact_id
                  and p.time > t.sent_date and p.time < t.sent_date + interval '10 minutes'
              ) answer
            where answer.time is not null
              and not exists (
                select 1 from press p
                where p.contact_id = t.contact_id
                  and p.time <= t.sent_date and p.time > t.sent_date - interval '10 minutes'
              )
            group by t.contact_id
        """
    )
    fun textsAnswered(from: Instant, to: Instant): List<TextsAnswered>

    @SqlBatch(
        """
            insert into wrapped_stats (year, contact_id, stats)
            values (:year, :contactId, cast(:stats as jsonb))
            on conflict do nothing
        """
    )
    fun insertStats(year: Int, @BindBean stats: List<StoredWrappedStats>)

    @SqlQuery("select contact_id, cast(stats as text) as stats from wrapped_stats where year = :year")
    fun findStats(year: Int): List<StoredWrappedStats>

    @SqlQuery(
        """
            select
              distinct(c.id)
            from 
              contact c 
              join press p on p.contact_id = c.id
            where 
              p.time >= ? and p.time < ?;
        """
    )
    fun contactsWithPresses(fromInstant: Instant, toInstant: Instant): List<Int>

    @SqlUpdate(
        """
            insert into public.wrapped_link
            (id, contact_id, year)
            values (:wrappedId, :contactId, :year)
        """
    )
    fun insertWrappedLink(@BindBean wrappedLink: WrappedLink)

    @SqlQuery(
        """
            select 
              id as wrappedId,
              year,
              contact_id as contactId
            from
              wrapped_link;
        """
    )
    fun wrappedLinks(): List<WrappedLink>
}
