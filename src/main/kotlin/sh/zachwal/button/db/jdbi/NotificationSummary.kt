package sh.zachwal.button.db.jdbi

import java.time.Instant

/**
 * A notification with who triggered it and what happened to each contact.
 *
 * The eligible and skip counts are null for notifications sent before they were recorded.
 */
data class NotificationSummary(
    val id: Int,
    val sentDate: Instant,
    /** Null if the presser was anonymous. */
    val triggeredByName: String?,
    val sentCount: Int,
    val eligibleCount: Int?,
    val quietHoursCount: Int?,
    val snoozedCount: Int?,
    val notificationsOffCount: Int?,
    val inactiveCount: Int?,
)
