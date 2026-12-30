package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.statement.SqlQuery
import sh.zachwal.button.db.jdbi.Notification
import sh.zachwal.button.db.jdbi.NotificationDetails

interface NotificationDAO {

    @SqlQuery(
        """
            insert into public.notification (
                triggered_by_contact_id, eligible_count,
                quiet_hours_count, snoozed_count, notifications_off_count, inactive_count
            )
            values (
                :triggeredByContactId, :eligibleCount,
                :quietHoursCount, :snoozedCount, :notificationsOffCount, :inactiveCount
            )
            returning *;
        """
    )
    fun createNotification(
        triggeredByContactId: Int?,
        eligibleCount: Int,
        quietHoursCount: Int,
        snoozedCount: Int,
        notificationsOffCount: Int,
        inactiveCount: Int,
    ): Notification

    @SqlQuery(
        """
            select * from public.notification 
            order by sent_date desc 
            limit 1;
        """
    )
    fun getLatestNotification(): Notification?

    /**
     * Gets the most recent notifications, newest first. Each one comes with the name of the contact who
     * triggered it and the number of texts sent for it.
     */
    @SqlQuery(
        """
            select n.*, c.name as triggered_by_name,
                (select count(*) from public.sent_message s where s.notification_id = n.id) as sent_count
            from public.notification n
                left join public.contact c on c.id = n.triggered_by_contact_id
            order by n.sent_date desc
            limit :limit;
        """
    )
    fun recentNotifications(limit: Int): List<NotificationDetails>
}
