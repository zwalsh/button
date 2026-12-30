package sh.zachwal.button.db.jdbi

import java.time.Instant

data class BiggestParty(val contactId: Int, val minute: Instant, val otherContactIds: List<Int>)
