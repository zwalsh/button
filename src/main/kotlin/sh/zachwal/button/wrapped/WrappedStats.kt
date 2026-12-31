package sh.zachwal.button.wrapped

import java.time.Instant
import java.time.LocalDate

/** One contact's numbers for a year. */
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
    /** On how many dates they pressed in each of the 24 hours, midnight first. */
    val daysByHour: List<Int>,
    /** Presses in each of the 24 hours over the whole year, midnight first. */
    val pressesByHour: List<Int>,
    val busiestMinute: BusiestMinuteStats,
    /** Texts sent to other people because of this contact's presses. */
    val textsTriggered: Int,
    /** Null if they never pressed in the same minute as anyone else. */
    val biggestParty: BiggestPartyStats?,
    /** Texts set off by someone else that they pressed soon after. */
    val textsAnswered: Int,
    /** From a text to their first press. Null if they never answered one. */
    val fastestAnswerMillis: Long?,
    /** How many other contacts pressed in the same minute as them at least once. */
    val peoplePressedWith: Int,
    val buddy: BuddyStats?,
    /** In days. */
    val longestStreak: Int,
    val longestSession: LongestSessionStats,
    /** How long they spent pressing. See [WrappedStatsCalculator] for what counts. */
    val totalTimeMillis: Long,
    val everyone: EveryoneStats,
)

data class LongestSessionStats(val startedAt: Instant, val millis: Long)

/** The same for every contact. */
data class EveryoneStats(
    /** Includes signed-out presses. */
    val presses: Int,
)

/** The person they pressed with most, stored by contact id since names can change. */
data class BuddyStats(
    val contactId: Int,
    /** Clock minutes in which both pressed. */
    val sharedMinutes: Int,
)

data class BusiestMinuteStats(val startedAt: Instant, val presses: Int)

/** Other people are kept by contact id, since names can change. */
data class BiggestPartyStats(val minute: Instant, val otherContactIds: List<Int>)
