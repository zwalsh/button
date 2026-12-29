package sh.zachwal.button.db.jdbi

import org.jdbi.v3.core.mapper.Nested

/**
 * A query result, not a table: a [Notification] with values looked up from the contact and sent_message tables.
 */
data class NotificationDetails(
    @Nested val notification: Notification,
    /** Null if the presser was anonymous. */
    val triggeredByName: String?,
    val sentCount: Int,
)
