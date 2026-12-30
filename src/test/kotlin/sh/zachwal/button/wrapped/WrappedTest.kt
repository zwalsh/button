package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek

class WrappedTest {

    @Test
    fun `favorite hour is the busiest hour of the favorite day, not of the week`() {
        val wrapped = Wrapped(
            2026,
            "Ann",
            wrappedStats().copy(
                // Wednesday is the busiest day, but 9AM Monday is the busiest hour
                pressesByWeekdayHour = weekdayHours((0 to 9) to 50, (2 to 16) to 40, (2 to 17) to 30)
            )
        )

        assertThat(wrapped.favoriteDay).isEqualTo(DayOfWeek.WEDNESDAY)
        assertThat(wrapped.favoriteHour).isEqualTo(16)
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
}
