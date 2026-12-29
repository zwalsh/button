package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.statement.SqlQuery
import sh.zachwal.button.db.jdbi.Notification
import sh.zachwal.button.db.jdbi.NotificationSummary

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
     * The most recent notifications, newest first. Texts aren't linked to a notification, so sentCount is
     * the texts sent in the 10 minutes after it. Notifications are at least a day apart, and sending takes
     * a few minutes at most. Twilio's dates have no fractional seconds, so the first text can look slightly
     * earlier than its notification.
     */
    @SqlQuery(
        """
            select n.*, c.name as triggered_by_name,
                (
                    select count(*) from public.sent_message s
                    where s.sent_date >= date_trunc('second', n.sent_date)
                        and s.sent_date < n.sent_date + interval '10 minutes'
                ) as sent_count
            from public.notification n
                left join public.contact c on c.id = n.triggered_by_contact_id
            order by n.sent_date desc
            limit :limit;
        """
    )
    fun recentNotifications(limit: Int): List<NotificationSummary>
}
