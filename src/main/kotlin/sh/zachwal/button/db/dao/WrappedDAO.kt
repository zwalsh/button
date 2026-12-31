package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.customizer.BindBean
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.sqlobject.statement.SqlUpdate
import sh.zachwal.button.db.jdbi.BiggestParty
import sh.zachwal.button.db.jdbi.BusiestMinute
import sh.zachwal.button.db.jdbi.HourlyPresses
import sh.zachwal.button.db.jdbi.TextsTriggered
import sh.zachwal.button.db.jdbi.WrappedLink
import java.time.Instant

interface WrappedDAO {

    /**
     * Presses per contact for each Eastern hour that has any.
     */
    @SqlQuery(
        """
            select
              contact_id,
              (time at time zone 'America/New_York')::date as date,
              extract(hour from time at time zone 'America/New_York')::int as hour,
              count(*) as presses
            from press
            where time >= :from and time < :to and contact_id is not null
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
     * The texts sent to other people because of each contact's presses. Someone texted twice for one
     * notification counts once. Contacts who caused none are left out.
     */
    @SqlQuery(
        """
            select
              n.triggered_by_contact_id as contact_id,
              count(distinct (s.notification_id, s.contact_id)) as texts
            from notification n
              join sent_message s on s.notification_id = n.id and s.contact_id <> n.triggered_by_contact_id
            where n.sent_date >= :from and n.sent_date < :to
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
