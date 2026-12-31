package sh.zachwal.button.wrapped

import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.jdbi.HourlyPresses
import sh.zachwal.button.db.jdbi.LongestSession
import sh.zachwal.button.db.jdbi.PressedTogether
import java.time.Instant
import java.time.LocalDate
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
        val countRankings = rankContacts(counts)
        val uniqueDaysRankings = rankContacts(uniqueDays)
        val busiestMinutes = wrappedDAO.busiestMinutes(from, to).associateBy { it.contactId }
        val textsTriggered = wrappedDAO.textsTriggered(from, to).associateBy { it.contactId }
        val biggestParties = wrappedDAO.biggestParties(from, to).associateBy { it.contactId }

        val textsAnswered = wrappedDAO.textsAnswered(from, to).associateBy { it.contactId }
        val pressedTogether = wrappedDAO.pressedTogether(from, to).groupBy { it.contactId }
        val longestSessions = wrappedDAO.longestSessions(from, to).associateBy { it.contactId }
        val everyone = EveryoneStats(presses = wrappedDAO.totalPresses(from, to))

        return hourlyByContact.mapValues { (contactId, hours) ->
            val pressesByDate = sumPresses(hours) { it.date }.toSortedMap()
            // There's one row for each date and hour, so an hour's rows are the dates it was pressed on
            val daysByHour = hours.groupingBy { it.hour }.eachCount()
            val pressesByHour = sumPresses(hours) { it.hour }
            val others = pressedTogether[contactId].orEmpty()

            WrappedStats(
                count = counts.getValue(contactId),
                rank = countRankings.getValue(contactId).rank,
                percentile = countRankings.getValue(contactId).percentile,
                uniqueDaysCount = uniqueDays.getValue(contactId),
                uniqueDaysRank = uniqueDaysRankings.getValue(contactId).rank,
                uniqueDaysPercentile = uniqueDaysRankings.getValue(contactId).percentile,
                pressesByDate = pressesByDate,
                daysByHour = (0..23).map { daysByHour[it] ?: 0 },
                pressesByHour = (0..23).map { pressesByHour[it] ?: 0 },
                busiestMinute = busiestMinutes.getValue(contactId).let {
                    BusiestMinuteStats(it.startedAt, it.presses)
                },
                textsTriggered = textsTriggered[contactId]?.texts ?: 0,
                biggestParty = biggestParties[contactId]?.let {
                    BiggestPartyStats(it.minute, it.otherContactIds)
                },
                textsAnswered = textsAnswered[contactId]?.answered ?: 0,
                fastestAnswerMillis = textsAnswered[contactId]?.fastestMillis,
                peoplePressedWith = others.size,
                buddy = buddy(others),
                longestStreak = longestStreak(pressesByDate.keys),
                longestSession = longestSessions.getValue(contactId).let {
                    LongestSessionStats(it.startedAt, it.millis)
                },
                totalTimeMillis = totalTimeMillis(longestSessions.getValue(contactId)),
                everyone = everyone,
            )
        }
    }

    /**
     * The time from the first press to the last of every session, added up. That includes the pauses
     * between presses, because we only know how long presses were held since December 21, 2026.
     *
     * TODO: from 2027, use the time that presses were actually held (press.released_at) instead,
     *  counting overlapping presses once. PressDAO.pressMillisByPersonSince does this for one day.
     */
    private fun totalTimeMillis(sessions: LongestSession): Long = sessions.allSessionsMillis

    private fun <K> sumPresses(hours: List<HourlyPresses>, key: (HourlyPresses) -> K): Map<K, Int> =
        hours.groupingBy(key).fold(0) { total, hour -> total + hour.presses }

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

    private data class Ranking(val rank: Int, val percentile: Int)

    /**
     * Ranks each contact by their total, highest first. Contacts with equal totals share a rank.
     *
     * @param totalByContact contact id to their total for the year, such as presses or days pressed
     */
    private fun rankContacts(totalByContact: Map<Int, Int>): Map<Int, Ranking> {
        val otherContacts = totalByContact.size - 1
        return totalByContact.mapValues { (_, total) ->
            val contactsAhead = totalByContact.values.count { it > total }
            Ranking(rank = contactsAhead + 1, percentile = topPercent(contactsAhead, otherContacts))
        }
    }

    /** The X in "top X%": 1 for first place, 100 for last. */
    private fun topPercent(contactsAhead: Int, otherContacts: Int): Int {
        if (contactsAhead == 0) return 1
        return (100.0 * contactsAhead / otherContacts).roundToInt().coerceAtLeast(1)
    }

    /** The person they shared the most minutes of pressing with. Ties go to the older contact. */
    private fun buddy(others: List<PressedTogether>): BuddyStats? = others
        .maxWithOrNull(compareBy<PressedTogether> { it.sharedMinutes }.thenByDescending { it.otherContactId })
        ?.let { BuddyStats(it.otherContactId, it.sharedMinutes) }
}
