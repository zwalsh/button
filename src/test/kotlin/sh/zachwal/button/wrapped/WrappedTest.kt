package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

class WrappedTest {

    private val monday = LocalDate.of(2025, 6, 2)
    private val wednesday = monday.plusDays(2)

    private fun wrapped(
        pressesByDate: Map<LocalDate, Int> = mapOf(monday to 1),
        daysByHour: List<Int> = hours(12 to 1),
        pressesByHour: List<Int> = hours(12 to 1),
    ) = Wrapped(
        2025,
        "Ann",
        wrappedStats().copy(pressesByDate = pressesByDate, daysByHour = daysByHour, pressesByHour = pressesByHour)
    )

    @Test
    fun `favorite day is the weekday pressed on the most dates, not the one with the most presses`() {
        val wrapped = wrapped(pressesByDate = mapOf(monday to 500, wednesday to 1, wednesday.plusWeeks(1) to 1))

        assertThat(wrapped.favoriteDay).isEqualTo(DayOfWeek.WEDNESDAY)
        assertThat(wrapped.daysByWeekday.getValue(DayOfWeek.WEDNESDAY)).isEqualTo(2)
        assertThat(wrapped.daysByWeekday.getValue(DayOfWeek.MONDAY)).isEqualTo(1)
        assertThat(wrapped.daysByWeekday.getValue(DayOfWeek.SUNDAY)).isEqualTo(0)
    }

    @Test
    fun `weekdays tied on dates go to the one with more presses`() {
        val wrapped = wrapped(pressesByDate = mapOf(monday to 1, wednesday to 2))

        assertThat(wrapped.favoriteDay).isEqualTo(DayOfWeek.WEDNESDAY)
    }

    @Test
    fun `weekdays tied on dates and presses go to the earlier one, starting from Monday`() {
        val sunday = monday.minusDays(1)

        val wrapped = wrapped(pressesByDate = mapOf(sunday to 1, wednesday to 1))

        assertThat(wrapped.favoriteDay).isEqualTo(DayOfWeek.WEDNESDAY)
    }

    @Test
    fun `favorite hour is the one pressed on the most dates, not the one with the most presses`() {
        val wrapped = wrapped(daysByHour = hours(9 to 3, 16 to 1), pressesByHour = hours(9 to 3, 16 to 500))

        assertThat(wrapped.favoriteHour).isEqualTo(9)
    }

    @Test
    fun `hours tied on dates go to the one with more presses`() {
        val wrapped = wrapped(daysByHour = hours(9 to 2, 16 to 2), pressesByHour = hours(9 to 2, 16 to 3))

        assertThat(wrapped.favoriteHour).isEqualTo(16)
    }

    @Test
    fun `hours tied on dates and presses go to the earlier one`() {
        val wrapped = wrapped(daysByHour = hours(9 to 2, 16 to 2), pressesByHour = hours(9 to 2, 16 to 2))

        assertThat(wrapped.favoriteHour).isEqualTo(9)
    }

    @Test
    fun `favorite hour counts every weekday, not only the favorite one`() {
        val wrapped = wrapped(
            pressesByDate = mapOf(wednesday to 1, wednesday.plusWeeks(1) to 1, monday to 1),
            daysByHour = hours(9 to 2, 16 to 3),
        )

        assertThat(wrapped.favoriteDay).isEqualTo(DayOfWeek.WEDNESDAY)
        assertThat(wrapped.favoriteHour).isEqualTo(16)
    }

    @Test
    fun `biggest day is the date with the most presses`() {
        val wrapped = wrapped(pressesByDate = mapOf(monday to 1, wednesday to 3, wednesday.plusDays(1) to 2))

        assertThat(wrapped.biggestDay).isEqualTo(wednesday)
    }

    @Test
    fun `dates tied on presses go to the earlier one`() {
        val wrapped = wrapped(pressesByDate = mapOf(wednesday to 2, monday to 2))

        assertThat(wrapped.biggestDay).isEqualTo(monday)
    }

    @Test
    fun `formats dates`() {
        assertThat(formatMonthAndDay(LocalDate.of(2026, 8, 9))).isEqualTo("August 9")
        assertThat(formatMonthAndDay(LocalDate.of(2026, 9, 30))).isEqualTo("September 30")
    }

    @Test
    fun `formats durations`() {
        assertThat(listOf(1_000L, 45_999, 60_000, 191_000, 3_599_000, 3_720_000).map { formatDuration(it) })
            .containsExactly("1s", "45s", "1m 0s", "3m 11s", "59m 59s", "1h 2m").inOrder()
    }

    @Test
    fun `formats hours`() {
        assertThat(listOf(0, 1, 11, 12, 13, 23).map { formatHour(it) })
            .containsExactly("12AM", "1AM", "11AM", "12PM", "1PM", "11PM").inOrder()
    }

    @Test
    fun `formats ordinals`() {
        assertThat(listOf(1, 2, 3, 4, 11, 12, 13, 21, 111, 122).map { ordinal(it) })
            .containsExactly("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "111th", "122nd").inOrder()
    }

    @Test
    fun `text only shrinks when it wouldn't fit`() {
        assertThat(fitSize("170", maxSize = 90, maxWidth = 270)).isEqualTo(90)
        assertThat(fitSize("2,222,222", maxSize = 90, maxWidth = 270)).isLessThan(60)
    }

    @Test
    fun `texts triggered are only shown from 2026, and when there were some`() {
        val stats = wrappedStats().copy(textsTriggered = 3)

        assertThat(Wrapped(2026, "Ann", stats).textsTriggered).isEqualTo(3)
        assertThat(Wrapped(2025, "Ann", stats).textsTriggered).isNull()
        assertThat(Wrapped(2026, "Ann", stats.copy(textsTriggered = 0)).textsTriggered).isNull()
    }

    @Test
    fun `formats dates and times in Eastern`() {
        // Still the 4th of July in New York
        val instant = Instant.parse("2026-07-05T01:41:00Z")

        assertThat(formatDate(instant)).isEqualTo("Sat, Jul 4")
        assertThat(formatDateTime(instant)).isEqualTo("Sat, Jul 4 · 9:41PM")
        assertThat(formatDateTime(Instant.parse("2026-03-18T16:05:00Z"))).isEqualTo("Wed, Mar 18 · 12:05PM")
    }

    @Test
    fun `formats presses per second to one decimal`() {
        assertThat(listOf(60, 63, 384).map { formatPerSecond(it) }).containsExactly("1.0", "1.1", "6.4").inOrder()
    }
}
