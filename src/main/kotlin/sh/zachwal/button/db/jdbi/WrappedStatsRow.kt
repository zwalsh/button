package sh.zachwal.button.db.jdbi

import sh.zachwal.button.wrapped.BiggestPartyStats
import sh.zachwal.button.wrapped.BuddyStats
import sh.zachwal.button.wrapped.BusiestMinuteStats
import sh.zachwal.button.wrapped.EveryoneStats
import sh.zachwal.button.wrapped.LongestSessionStats
import sh.zachwal.button.wrapped.WrappedStats
import java.time.Instant
import java.time.LocalDate

/** A row of wrapped_stats: one contact's [WrappedStats] for a year, flattened into columns. */
data class WrappedStatsRow(
    val year: Int,
    val contactId: Int,
    val pressCount: Int,
    val pressRank: Int,
    val pressPercentile: Int,
    val uniqueDaysCount: Int,
    val uniqueDaysRank: Int,
    val uniqueDaysPercentile: Int,
    val pressDates: List<LocalDate>,
    /** In the same order as [pressDates]. */
    val pressDateCounts: List<Int>,
    val daysByHour: List<Int>,
    val pressesByHour: List<Int>,
    val busiestMinuteStartedAt: Instant,
    val busiestMinutePresses: Int,
    val textsTriggered: Int,
    val biggestPartyMinute: Instant?,
    val biggestPartyOtherContactIds: List<Int>?,
    val textsAnswered: Int,
    val fastestAnswerMillis: Long?,
    val peoplePressedWith: Int,
    val buddyContactId: Int?,
    val buddySharedMinutes: Int?,
    val longestStreakDays: Int,
    val longestSessionStartedAt: Instant,
    val longestSessionMillis: Long,
    val totalTimeMillis: Long,
    val everyonePresses: Int,
) {
    fun toStats() = WrappedStats(
        count = pressCount,
        rank = pressRank,
        percentile = pressPercentile,
        uniqueDaysCount = uniqueDaysCount,
        uniqueDaysRank = uniqueDaysRank,
        uniqueDaysPercentile = uniqueDaysPercentile,
        pressesByDate = pressDates.zip(pressDateCounts).toMap(),
        daysByHour = daysByHour,
        pressesByHour = pressesByHour,
        busiestMinute = BusiestMinuteStats(busiestMinuteStartedAt, busiestMinutePresses),
        textsTriggered = textsTriggered,
        biggestParty = biggestPartyMinute?.let {
            BiggestPartyStats(it, biggestPartyOtherContactIds!!)
        },
        textsAnswered = textsAnswered,
        fastestAnswerMillis = fastestAnswerMillis,
        peoplePressedWith = peoplePressedWith,
        buddy = buddyContactId?.let { BuddyStats(it, buddySharedMinutes!!) },
        longestStreak = longestStreakDays,
        longestSession = LongestSessionStats(longestSessionStartedAt, longestSessionMillis),
        totalTimeMillis = totalTimeMillis,
        everyone = EveryoneStats(everyonePresses),
    )

    companion object {
        fun of(year: Int, contactId: Int, stats: WrappedStats): WrappedStatsRow {
            val pressesByDate = stats.pressesByDate.toSortedMap()
            return WrappedStatsRow(
                year = year,
                contactId = contactId,
                pressCount = stats.count,
                pressRank = stats.rank,
                pressPercentile = stats.percentile,
                uniqueDaysCount = stats.uniqueDaysCount,
                uniqueDaysRank = stats.uniqueDaysRank,
                uniqueDaysPercentile = stats.uniqueDaysPercentile,
                pressDates = pressesByDate.keys.toList(),
                pressDateCounts = pressesByDate.values.toList(),
                daysByHour = stats.daysByHour,
                pressesByHour = stats.pressesByHour,
                busiestMinuteStartedAt = stats.busiestMinute.startedAt,
                busiestMinutePresses = stats.busiestMinute.presses,
                textsTriggered = stats.textsTriggered,
                biggestPartyMinute = stats.biggestParty?.minute,
                biggestPartyOtherContactIds = stats.biggestParty?.otherContactIds,
                textsAnswered = stats.textsAnswered,
                fastestAnswerMillis = stats.fastestAnswerMillis,
                peoplePressedWith = stats.peoplePressedWith,
                buddyContactId = stats.buddy?.contactId,
                buddySharedMinutes = stats.buddy?.sharedMinutes,
                longestStreakDays = stats.longestStreak,
                longestSessionStartedAt = stats.longestSession.startedAt,
                longestSessionMillis = stats.longestSession.millis,
                totalTimeMillis = stats.totalTimeMillis,
                everyonePresses = stats.everyone.presses,
            )
        }
    }
}
