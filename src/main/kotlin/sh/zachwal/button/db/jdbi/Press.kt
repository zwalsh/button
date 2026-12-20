package sh.zachwal.button.db.jdbi

import java.time.Instant

data class Press(
    val id: Int,
    val time: Instant,
    val remote: String,
    val contactId: Int?,
    /**
     * When the press ended (release or disconnect). Null when the press is still open or its end was
     * never recorded (server crash, or presses from before release tracking existed).
     */
    val releasedAt: Instant? = null,
)
