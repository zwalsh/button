package sh.zachwal.button.db.jdbi

import java.time.Instant

/**
 * A row of the notification table: a time that a notification was sent to Button contacts.
 *
 * The counts are null for notifications sent before they were recorded.
 */
data class Notification(
    val id: Int,
    val sentDate: Instant,
    /** Null if the presser was anonymous. */
    val triggeredByContactId: Int?,
    /** Contacts we tried to text. */
    val eligibleCount: Int?,
    val quietHoursCount: Int?,
    val snoozedCount: Int?,
    val notificationsOffCount: Int?,
    val inactiveCount: Int?,
)
