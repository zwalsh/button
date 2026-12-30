package sh.zachwal.button.db.jdbi

import java.time.Instant

data class SentMessage(
    // SID field from Twilio API
    val twilioId: String,
    val sentDate: Instant,
    val contactId: Int,
    /** The notification this text was sent for. Null for other texts, such as Wrapped links. */
    val notificationId: Int? = null,
)
