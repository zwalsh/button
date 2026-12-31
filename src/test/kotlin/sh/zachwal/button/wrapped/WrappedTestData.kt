package sh.zachwal.button.wrapped

import java.time.Instant
import java.time.LocalDate

/** A value for each of the 24 hours, from (hour to value) pairs. The other hours are 0. */
fun hours(vararg byHour: Pair<Int, Int>): List<Int> {
    val values = byHour.toMap()
    return List(24) { values[it] ?: 0 }
}

fun wrappedStats() = WrappedStats(
    count = 3131,
    rank = 2,
    percentile = 50,
    uniqueDaysCount = 2,
    uniqueDaysRank = 3,
    uniqueDaysPercentile = 60,
    pressesByDate = mapOf(LocalDate.of(2023, 12, 10) to 3000, LocalDate.of(2023, 12, 13) to 131),
    daysByHour = hours(12 to 1, 16 to 1),
    pressesByHour = hours(12 to 3000, 16 to 131),
    busiestMinute = BusiestMinuteStats(Instant.parse("2023-12-10T17:00:00Z"), 384),
    textsTriggered = 1232,
    biggestParty = BiggestPartyStats(Instant.parse("2023-07-05T01:41:00Z"), listOf(7, 8)),
    textsAnswered = 16,
    fastestAnswerMillis = 15_000,
    peoplePressedWith = 24,
    buddy = BuddyStats(contactId = 2, sharedMinutes = 12),
    longestStreak = 1,
    longestSession = LongestSessionStats(Instant.parse("2023-12-10T17:00:00Z"), 191_000),
    totalTimeMillis = 18_305_000,
    everyone = EveryoneStats(presses = 4_499_389),
)
