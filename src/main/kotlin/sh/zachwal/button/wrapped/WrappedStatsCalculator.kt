package sh.zachwal.button.wrapped

import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.jdbi.HourlyPresses
import java.time.DayOfWeek
import java.time.Instant
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Calculates everyone's [WrappedStats] together, since ranks compare them anyway.
 */
class WrappedStatsCalculator @Inject constructor(
    private val wrappedDAO: WrappedDAO
) {

    /** Stats by contact id, for contacts who pressed between [from] (inclusive) and [to] (exclusive). */
    fun calculate(from: Instant, to: Instant): Map<Int, WrappedStats> {
        val hourlyByContact = wrappedDAO.hourlyPresses(from, to).groupBy { it.contactId }
        val counts = hourlyByContact.mapValues { (_, hours) -> hours.sumOf { it.presses } }
        val uniqueDays = hourlyByContact.mapValues { (_, hours) -> hours.distinctBy { it.date }.size }
        val countStandings = standings(counts)
        val uniqueDaysStandings = standings(uniqueDays)

        return hourlyByContact.mapValues { (contactId, hours) ->
            val pressesByDate = sumPresses(hours) { it.date }.toSortedMap()
            val pressesByWeekdayHour = sumPresses(hours) { it.date.dayOfWeek to it.hour }

            WrappedStats(
                count = counts.getValue(contactId),
                rank = countStandings.getValue(contactId).rank,
                percentile = countStandings.getValue(contactId).percentile,
                uniqueDaysCount = uniqueDays.getValue(contactId),
                uniqueDaysRank = uniqueDaysStandings.getValue(contactId).rank,
                uniqueDaysPercentile = uniqueDaysStandings.getValue(contactId).percentile,
                pressesByDate = pressesByDate,
                pressesByWeekdayHour = DayOfWeek.entries.map { day ->
                    (0..23).map { hour -> pressesByWeekdayHour[day to hour] ?: 0 }
                },
            )
        }
    }

    private fun <K> sumPresses(hours: List<HourlyPresses>, key: (HourlyPresses) -> K): Map<K, Int> =
        hours.groupingBy(key).fold(0) { total, hour -> total + hour.presses }

    private data class Standing(val rank: Int, val percentile: Int)

    /**
     * Ranks contacts from highest to lowest; ties share a rank. The percentile is the "top X%" they're
     * in: 1 for first place, 100 for last.
     */
    private fun standings(values: Map<Int, Int>): Map<Int, Standing> = values.mapValues { (_, value) ->
        val ahead = values.values.count { it > value }
        val percentile = if (values.size == 1) 0.0 else 100.0 * ahead / (values.size - 1)
        Standing(rank = ahead + 1, percentile = percentile.roundToInt().coerceAtLeast(1))
    }
}
