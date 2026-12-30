package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.jdbi.BiggestParty
import sh.zachwal.button.db.jdbi.BusiestMinute
import sh.zachwal.button.db.jdbi.HourlyPresses
import sh.zachwal.button.db.jdbi.PressedTogether
import sh.zachwal.button.db.jdbi.TextsAnswered
import sh.zachwal.button.db.jdbi.TextsTriggered
import java.time.Instant
import java.time.LocalDate

class WrappedStatsCalculatorTest {

    private val monday = LocalDate.of(2025, 6, 2)
    private val from = Instant.parse("2025-01-01T05:00:00Z")
    private val to = Instant.parse("2026-01-01T05:00:00Z")

    private fun calculate(
        vararg hourlyPresses: HourlyPresses,
        textsAnswered: List<TextsAnswered> = emptyList(),
        pressedTogether: List<PressedTogether> = emptyList(),
    ): Map<Int, WrappedStats> {
        val wrappedDAO: WrappedDAO = mockk {
            every { hourlyPresses(from, to) } returns hourlyPresses.toList()
            // Everyone who pressed has a busiest minute
            every { busiestMinutes(from, to) } returns
                hourlyPresses.map { it.contactId }.distinct().map { BusiestMinute(it, from, 1) }
            every { textsTriggered(from, to) } returns emptyList()
            every { biggestParties(from, to) } returns emptyList()
            every { textsAnswered(from, to) } returns textsAnswered
            every { pressedTogether(from, to) } returns pressedTogether
        }
        return WrappedStatsCalculator(wrappedDAO).calculate(from, to)
    }

    /** Contact 1's stats, having shared minutes with these people. */
    private fun calculatePressedWith(vararg others: PressedTogether) =
        calculate(HourlyPresses(1, monday, 12, 100), pressedTogether = others.toList()).getValue(1)

    private fun together(otherContactId: Int, shared: Int, combined: Int) =
        PressedTogether(1, otherContactId, sharedMinutes = shared, combinedMinutes = combined)

    /** Stats for contacts 1, 2, 3... who pressed this many times each. */
    private fun calculateForCounts(vararg counts: Int) = calculate(
        *counts.mapIndexed { i, count -> HourlyPresses(i + 1, monday, 12, count) }.toTypedArray()
    )

    @Test
    fun `ranks go from the most presses to the fewest, and ties share one`() {
        val stats = calculateForCounts(10, 40, 10, 5)

        assertThat(stats.mapValues { it.value.rank }).containsExactly(1, 2, 2, 1, 3, 2, 4, 4)
    }

    @Test
    fun `percentiles go from 1 for first place to 100 for last`() {
        val stats = calculateForCounts(50, 40, 30, 20, 10)

        assertThat(stats.values.map { it.percentile }).containsExactly(1, 25, 50, 75, 100).inOrder()
    }

    @Test
    fun `someone who is the only presser is first`() {
        val stats = calculateForCounts(1).getValue(1)

        assertThat(stats.rank).isEqualTo(1)
        assertThat(stats.percentile).isEqualTo(1)
    }

    @Test
    fun `days are ranked separately from presses`() {
        val stats = calculate(
            HourlyPresses(1, monday, 12, 100),
            HourlyPresses(2, monday, 12, 1),
            HourlyPresses(2, monday.plusDays(1), 12, 1),
        )

        assertThat(stats.getValue(1).rank).isEqualTo(1)
        assertThat(stats.getValue(1).uniqueDaysRank).isEqualTo(2)
        assertThat(stats.getValue(1).uniqueDaysPercentile).isEqualTo(100)
        assertThat(stats.getValue(2).rank).isEqualTo(2)
        assertThat(stats.getValue(2).uniqueDaysRank).isEqualTo(1)
        assertThat(stats.getValue(2).uniqueDaysPercentile).isEqualTo(1)
    }

    @Test
    fun `adds up hours into dates and hours of the day`() {
        val nextMonday = monday.plusDays(7)
        val sunday = monday.plusDays(6)

        val stats = calculate(
            HourlyPresses(1, monday, 0, 1),
            HourlyPresses(1, monday, 23, 2),
            HourlyPresses(1, sunday, 23, 4),
            HourlyPresses(1, nextMonday, 23, 8),
        ).getValue(1)

        assertThat(stats.count).isEqualTo(15)
        assertThat(stats.uniqueDaysCount).isEqualTo(3)
        assertThat(stats.pressesByDate).containsExactly(monday, 3, sunday, 4, nextMonday, 8)
        assertThat(stats.daysByHour).isEqualTo(hours(0 to 1, 23 to 3))
        assertThat(stats.pressesByHour).isEqualTo(hours(0 to 1, 23 to 14))
    }

    @Test
    fun `one huge session doesn't outweigh an hour used on more days`() {
        val stats = calculate(
            HourlyPresses(1, monday, 16, 1000),
            HourlyPresses(1, monday.plusDays(1), 9, 1),
            HourlyPresses(1, monday.plusDays(2), 9, 1),
        ).getValue(1)

        assertThat(Wrapped(2025, "Ann", stats).favoriteHour).isEqualTo(9)
    }

    @Test
    fun `gives each contact their own busiest minute, texts and party`() {
        val noon = Instant.parse("2025-06-02T16:00:00Z")
        val wrappedDAO: WrappedDAO = mockk {
            every { hourlyPresses(from, to) } returns
                listOf(HourlyPresses(1, monday, 12, 9), HourlyPresses(2, monday, 12, 1))
            every { busiestMinutes(from, to) } returns listOf(BusiestMinute(1, noon, 9), BusiestMinute(2, noon, 1))
            every { textsTriggered(from, to) } returns listOf(TextsTriggered(1, 40))
            every { biggestParties(from, to) } returns listOf(BiggestParty(1, noon, listOf(2, 3)))
        }

        val stats = WrappedStatsCalculator(wrappedDAO).calculate(from, to)

        assertThat(stats.getValue(1).busiestMinute).isEqualTo(BusiestMinuteStats(noon, 9))
        assertThat(stats.getValue(1).textsTriggered).isEqualTo(40)
        assertThat(stats.getValue(1).biggestParty).isEqualTo(BiggestPartyStats(noon, listOf(2, 3)))
        assertThat(stats.getValue(2).busiestMinute).isEqualTo(BusiestMinuteStats(noon, 1))
        assertThat(stats.getValue(2).textsTriggered).isEqualTo(0)
        assertThat(stats.getValue(2).biggestParty).isNull()
    }

    @Test
    fun `answered texts and the fastest answer are each contact's own`() {
        val stats = calculate(
            HourlyPresses(1, monday, 12, 1),
            HourlyPresses(2, monday, 12, 1),
            textsAnswered = listOf(TextsAnswered(1, answered = 16, fastestMillis = 15_000)),
        )

        assertThat(stats.getValue(1).textsAnswered).isEqualTo(16)
        assertThat(stats.getValue(1).fastestAnswerMillis).isEqualTo(15_000)
        assertThat(stats.getValue(2).textsAnswered).isEqualTo(0)
        assertThat(stats.getValue(2).fastestAnswerMillis).isNull()
    }

    @Test
    fun `counts everyone pressed with, however briefly`() {
        val stats = calculatePressedWith(together(2, shared = 1, combined = 50), together(3, shared = 9, combined = 10))

        assertThat(stats.peoplePressedWith).isEqualTo(2)
    }

    @Test
    fun `someone who always pressed alone has no buddy`() {
        val stats = calculatePressedWith()

        assertThat(stats.peoplePressedWith).isEqualTo(0)
        assertThat(stats.buddy).isNull()
    }

    @Test
    fun `buddy is the biggest overlap, not the most shared minutes`() {
        val stats = calculatePressedWith(together(2, shared = 5, combined = 40), together(3, shared = 4, combined = 5))

        assertThat(stats.buddy).isEqualTo(BuddyStats(3, 4))
    }

    @Test
    fun `a buddy needs at least 3 shared minutes`() {
        assertThat(calculatePressedWith(together(2, shared = 2, combined = 2)).buddy).isNull()
        assertThat(calculatePressedWith(together(2, shared = 2, combined = 2), together(3, shared = 3, combined = 90)).buddy)
            .isEqualTo(BuddyStats(3, 3))
    }

    @Test
    fun `equal overlaps go to more shared minutes, then the older contact`() {
        val moreMinutes = calculatePressedWith(together(2, shared = 3, combined = 6), together(3, shared = 6, combined = 12))
        val older = calculatePressedWith(together(3, shared = 3, combined = 6), together(2, shared = 3, combined = 6))

        assertThat(moreMinutes.buddy).isEqualTo(BuddyStats(3, 6))
        assertThat(older.buddy).isEqualTo(BuddyStats(2, 3))
    }
}
