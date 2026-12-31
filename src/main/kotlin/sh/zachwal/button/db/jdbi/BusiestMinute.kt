package sh.zachwal.button.db.jdbi

import java.time.Instant

data class BusiestMinute(val contactId: Int, val startedAt: Instant, val presses: Int)
