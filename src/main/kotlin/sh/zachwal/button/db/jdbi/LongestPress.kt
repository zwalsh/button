package sh.zachwal.button.db.jdbi

import java.time.Duration
import java.time.Instant

data class LongestPress(
    val name: String,
    val time: Instant,
    val releasedAt: Instant,
) {
    val duration: Duration get() = Duration.between(time, releasedAt)
}
