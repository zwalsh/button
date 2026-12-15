package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.config.KeyColumn
import org.jdbi.v3.sqlobject.config.ValueColumn
import org.jdbi.v3.sqlobject.customizer.BindBean
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.sqlobject.statement.SqlUpdate
import sh.zachwal.button.db.jdbi.ContactPressCount
import java.time.Instant
import java.time.LocalDate

interface ContactPressCountDAO {
    @SqlUpdate(
        """
        insert into contact_press_counts (contact_id, date, press_count)
        values (:contactId, :date, :pressCount)
        on conflict (contact_id, date) do update set press_count = excluded.press_count
    """
    )
    fun upsert(@BindBean contactPressCount: ContactPressCount)

    @SqlQuery(
        """
        select contact_id, date, press_count
        from contact_press_counts
        where contact_id = :contactId and date = :date
    """
    )
    fun find(contactId: Int, date: LocalDate): ContactPressCount?

    @SqlQuery(
        """
        select contact_id, date, press_count
        from contact_press_counts
        where contact_id = :contactId
        order by date desc
    """
    )
    fun findAllForContact(contactId: Int): List<ContactPressCount>

    @KeyColumn("contact_id") @ValueColumn("press_count")
    @SqlQuery(
        """
        select contact_id, sum(press_count) as press_count
        from contact_press_counts
        where date >= :startDate and date <= :endDate
        group by contact_id
    """
    )
    fun aggregateCountsByContact(startDate: LocalDate, endDate: LocalDate): Map<Int, Int>

    /**
     * Counts each contact's presses from [since] until now. [since] can be any instant, so callers
     * can start at midnight in any time zone even though contact_press_counts holds UTC days.
     *
     * Three disjoint pieces are added up:
     *  1. raw presses from [since] to the first UTC midnight at or after it
     *  2. materialized counts for the whole UTC days from there on
     *  3. raw presses after the contact's last materialized day
     *
     * Piece 3 starts at each contact's own last materialized day, not at today's UTC midnight,
     * because the materialization task can be hours behind and skips inactive contacts. This relies
     * on the task filling in each contact's days in order, without gaps.
     */
    @KeyColumn("contact_id") @ValueColumn("press_count")
    @SqlQuery(
        """
        with first_whole_day as (
            select cast(
                (cast(:since as timestamptz) at time zone 'UTC')
                    + interval '1 day' - interval '1 microsecond' as date
            ) as day
        ),
        bounds as (
            select day, cast(day as timestamp) at time zone 'UTC' as day_start
            from first_whole_day
        ),
        counts as (
            select p.contact_id, count(*) as press_count
            from press p
            where p.contact_id is not null
                and p.time >= cast(:since as timestamptz)
                and p.time < (select day_start from bounds)
            group by p.contact_id

            union all

            select m.contact_id, m.press_count
            from contact_press_counts m, bounds
            where m.date >= bounds.day

            union all

            select c.id, live.press_count
            from contact c
                cross join bounds
                cross join lateral (
                    select cast(max(m.date) + 1 as timestamp) at time zone 'UTC' as day_start
                    from contact_press_counts m
                    where m.contact_id = c.id
                ) unmaterialized
                cross join lateral (
                    select count(*) as press_count
                    from press p
                    where p.contact_id = c.id
                        -- greatest() ignores nulls, i.e. contacts that were never materialized
                        and p.time >= greatest(bounds.day_start, unmaterialized.day_start)
                ) live
        )
        select contact_id, cast(sum(press_count) as bigint) as press_count
        from counts
        group by contact_id
        having sum(press_count) > 0
    """
    )
    fun countByContactSince(since: Instant): Map<Int, Long>
}
