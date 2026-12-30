package sh.zachwal.button.db.jdbi

import java.time.Instant
import java.time.LocalDate

// Results of the WrappedDAO queries

data class HourlyPresses(val contactId: Int?, val date: LocalDate, val hour: Int, val presses: Int)

data class BusiestMinute(val contactId: Int, val startedAt: Instant, val presses: Int)

data class TextsTriggered(val contactId: Int, val notifications: Int, val texts: Int)

data class BiggestParty(val contactId: Int, val minute: Instant, val otherContactIds: List<Int>)

data class PressedTogether(
    val contactId: Int,
    val otherContactId: Int,
    val sharedMinutes: Int,
    /** Minutes in which either of them pressed. */
    val combinedMinutes: Int,
)

data class LongestSession(val contactId: Int, val startedAt: Instant, val millis: Long)

data class TextsAnswered(val contactId: Int, val answered: Int, val fastestMillis: Long)

/** A wrapped_stats row, with [stats] as JSON. */
data class StoredWrappedStats(val contactId: Int, val stats: String)
