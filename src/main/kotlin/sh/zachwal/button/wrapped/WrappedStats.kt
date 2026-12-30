package sh.zachwal.button.wrapped

import java.time.Instant
import java.time.LocalDate

/**
 * One contact's numbers for a year. Stored as JSON in wrapped_stats, so a field added later needs a
 * default value to read years that are already stored.
 *
 * Other people are stored by contact id, since names can change.
 */
data class WrappedStats(
    val count: Int,
    val rank: Int,
    /** 1-100 */
    val percentile: Int,
    val uniqueDaysCount: Int,
    val uniqueDaysRank: Int,
    /** 1-100 */
    val uniqueDaysPercentile: Int,
    /** Only days with presses. */
    val pressesByDate: Map<LocalDate, Int>,
    /** Seven days, Monday first, each with 24 hours, midnight first. */
    val pressesByWeekdayHour: List<List<Int>>,
    /** In days. */
    val longestStreak: Int,
    val busiestMinute: BusiestMinuteStats,
    val longestSession: LongestSessionStats,
    val notificationsTriggered: Int,
    /** Texts sent to other people because of this contact's presses. */
    val textsTriggered: Int,
    val textsAnswered: Int,
    val fastestAnswerMillis: Long?,
    val biggestParty: BiggestPartyStats?,
    val peoplePressedWith: Int,
    val buddy: BuddyStats?,
    val everyone: EveryoneStats,
)

data class BusiestMinuteStats(val startedAt: Instant, val presses: Int)

data class LongestSessionStats(val startedAt: Instant, val millis: Long)

data class BiggestPartyStats(val minute: Instant, val otherContactIds: List<Int>)

data class BuddyStats(val contactId: Int, val sharedMinutes: Int)

data class EveryoneStats(
    /** Includes signed-out presses. */
    val presses: Int,
    val contacts: Int,
    val days: Int,
)
