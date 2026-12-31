package sh.zachwal.button.db.jdbi

import java.time.Instant

data class LongestSession(
    val contactId: Int,
    val startedAt: Instant,
    val millis: Long,
    /** Every session's length added up, including this one. */
    val allSessionsMillis: Long,
)
