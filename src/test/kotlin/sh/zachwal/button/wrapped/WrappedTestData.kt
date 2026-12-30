package sh.zachwal.button.wrapped

import java.time.Instant
import java.time.LocalDate

/** Seven days from Monday, with [presses] given as (day index, hour) to count. */
fun weekdayHours(vararg presses: Pair<Pair<Int, Int>, Int>): List<List<Int>> {
    val counts = presses.toMap()
    return List(7) { day -> List(24) { hour -> counts[day to hour] ?: 0 } }
}

fun wrappedStats() = WrappedStats(
    count = 3131,
    rank = 2,
    percentile = 50,
    uniqueDaysCount = 2,
    uniqueDaysRank = 3,
    uniqueDaysPercentile = 60,
    pressesByDate = mapOf(LocalDate.of(2023, 12, 10) to 3000, LocalDate.of(2023, 12, 13) to 131),
    pressesByWeekdayHour = weekdayHours((6 to 12) to 3000, (2 to 16) to 131),
    longestStreak = 1,
    busiestMinute = BusiestMinuteStats(Instant.parse("2023-12-10T17:00:00.123456Z"), 384),
    longestSession = LongestSessionStats(Instant.parse("2023-12-10T17:00:00Z"), 191_000),
    notificationsTriggered = 1,
    textsTriggered = 20,
    textsAnswered = 0,
    fastestAnswerMillis = null,
    biggestParty = BiggestPartyStats(Instant.parse("2023-12-10T17:00:00Z"), listOf(4, 5)),
    peoplePressedWith = 2,
    buddy = null,
    everyone = EveryoneStats(presses = 100_000, contacts = 5, days = 30),
)
