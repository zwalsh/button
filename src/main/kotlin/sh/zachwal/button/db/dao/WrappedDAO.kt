package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.customizer.BindBean
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.sqlobject.statement.SqlUpdate
import sh.zachwal.button.db.jdbi.HourlyPresses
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
