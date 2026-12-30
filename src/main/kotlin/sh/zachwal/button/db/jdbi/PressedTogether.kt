package sh.zachwal.button.db.jdbi

/** Two contacts who pressed in the same minute at least once. */
data class PressedTogether(
    val contactId: Int,
    val otherContactId: Int,
    val sharedMinutes: Int,
    /** Minutes in which either of them pressed. */
    val combinedMinutes: Int,
)
