package sh.zachwal.button.wrapped

import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.jdbi.HourlyPresses
import sh.zachwal.button.db.jdbi.PressedTogether
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

/** Fewer shared minutes than this could be a coincidence. */
private const val MIN_BUDDY_MINUTES = 3

/**
 * Calculates everyone's [WrappedStats] together, since most queries read the whole year anyway.
 */
class WrappedStatsCalculator @Inject constructor(
    private val wrappedDAO: WrappedDAO
) {

    /** Stats by contact id, for contacts who pressed between [from] (inclusive) and [to] (exclusive). */
    fun calculate(from: Instant, to: Instant): Map<Int, WrappedStats> {
        val hourly = wrappedDAO.hourlyPresses(from, to)
        val hourlyByContact = hourly.filter { it.contactId != null }.groupBy { it.contactId!! }
        val counts = hourlyByContact.mapValues { (_, hours) -> hours.sumOf { it.presses } }
        val uniqueDays = hourlyByContact.mapValues { (_, hours) -> hours.distinctBy { it.date }.size }
        val countStandings = standings(counts)
        val uniqueDaysStandings = standings(uniqueDays)
        val everyone = EveryoneStats(
            presses = hourly.sumOf { it.presses },
            contacts = hourlyByContact.size,
            days = hourly.distinctBy { it.date }.size,
        )

        val busiestMinutes = wrappedDAO.busiestMinutes(from, to).associateBy { it.contactId }
        val longestSessions = wrappedDAO.longestSessions(from, to).associateBy { it.contactId }
        val textsTriggered = wrappedDAO.textsTriggered(from, to).associateBy { it.contactId }
        val textsAnswered = wrappedDAO.textsAnswered(from, to).associateBy { it.contactId }
        val biggestParties = wrappedDAO.biggestParties(from, to).associateBy { it.contactId }
        val pressedTogether = wrappedDAO.pressedTogether(from, to).groupBy { it.contactId }

        return hourlyByContact.mapValues { (contactId, hours) ->
            val pressesByDate = sumPresses(hours) { it.date }.toSortedMap()
            val pressesByWeekdayHour = sumPresses(hours) { it.date.dayOfWeek to it.hour }
            val others = pressedTogether[contactId].orEmpty()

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
                longestStreak = longestStreak(pressesByDate.keys),
                busiestMinute = busiestMinutes.getValue(contactId).let {
                    BusiestMinuteStats(it.startedAt, it.presses)
                },
                longestSession = longestSessions.getValue(contactId).let {
                    LongestSessionStats(it.startedAt, it.millis)
                },
                notificationsTriggered = textsTriggered[contactId]?.notifications ?: 0,
                textsTriggered = textsTriggered[contactId]?.texts ?: 0,
                textsAnswered = textsAnswered[contactId]?.answered ?: 0,
                fastestAnswerMillis = textsAnswered[contactId]?.fastestMillis,
                biggestParty = biggestParties[contactId]?.let {
                    BiggestPartyStats(it.minute, it.otherContactIds)
                },
                peoplePressedWith = others.size,
                buddy = buddy(others),
                everyone = everyone,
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

    /** [dates] must be in order. */
    private fun longestStreak(dates: Collection<LocalDate>): Int {
        var longest = 0
        var current = 0
        var previous: LocalDate? = null
        for (date in dates) {
            current = if (previous?.plusDays(1) == date) current + 1 else 1
            longest = maxOf(longest, current)
            previous = date
        }
        return longest
    }

    /**
     * The person whose pressing overlapped most with this contact's, relative to how much both pressed.
     * Going by shared minutes alone would give nearly everyone the same few heavy pressers.
     */
    private fun buddy(others: List<PressedTogether>): BuddyStats? = others
        .filter { it.sharedMinutes >= MIN_BUDDY_MINUTES }
        .maxWithOrNull(
            compareBy({ it.sharedMinutes.toDouble() / it.combinedMinutes }, { it.sharedMinutes }, { -it.otherContactId })
        )
        ?.let { BuddyStats(it.otherContactId, it.sharedMinutes) }
}
