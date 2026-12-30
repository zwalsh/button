package sh.zachwal.button.wrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// SVGs for the Wrapped page. Colors come from the classes in wrapped.css. They only hold numbers and
// fixed text, so nothing needs escaping.

private fun svg(width: Int, height: Int, label: String, content: String) =
    """<svg viewBox="0 0 $width $height" role="img" aria-label="$label">$content</svg>"""

private fun Double.svg() = String.format(Locale.US, "%.1f", this)

/** The whole year, a row for each month, with a tiny button on each of the [dates]. */
internal fun yearGrid(year: Int, dates: Set<LocalDate>): String {
    val rows = (1..12).joinToString("") { month ->
        val y = month * 33 - 20
        val days = (1..YearMonth.of(year, month).lengthOfMonth()).joinToString("") { day ->
            val x = (22 + day * 10.6).svg()
            if (LocalDate.of(year, month, day) in dates) {
                """<circle class="edge" cx="$x" cy="${y + 2}" r="4.6"/><circle class="top" cx="$x" cy="$y" r="4.6"/>"""
            } else {
                """<circle class="empty" cx="$x" cy="$y" r="1.8"/>"""
            }
        }
        """<g style="--i: $month"><text x="10" y="${y + 5}">${"JFMAMJJASOND"[month - 1]}</text>$days</g>"""
    }
    return svg(362, 392, "The days you pressed, month by month", rows)
}

/** A 24-hour clock with midnight at the top, and a longer mark for each hour with more presses. */
internal fun hourRing(hours: List<Int>, favorite: Int): String {
    val max = hours.max()
    val marks = hours.mapIndexed { hour, presses ->
        val angle = hour * 2 * PI / 24 - PI / 2
        val end = 111 + 58.0 * presses / max
        val (x1, y1) = 175 + 110 * cos(angle) to 175 + 110 * sin(angle)
        val (x2, y2) = 175 + end * cos(angle) to 175 + end * sin(angle)
        val style = if (hour == favorite) "class=\"favorite\" style=\"--i: $hour\"" else "style=\"--i: $hour\""
        """<line $style x1="${x1.svg()}" y1="${y1.svg()}" x2="${x2.svg()}" y2="${y2.svg()}"/>"""
    }.joinToString("")
    return svg(350, 350, "Your presses by hour of the day", marks)
}

internal fun weekdayBars(presses: Map<DayOfWeek, Int>, favorite: DayOfWeek): String {
    val max = presses.values.max()
    // Sunday first
    val days = listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }
    val bars = days.mapIndexed { i, day ->
        val height = 8 + 80.0 * presses.getValue(day) / max
        val x = 6 + i * 47
        val attributes = """x="$x" width="34" height="${height.svg()}" rx="8""""
        val favoriteClass = if (day == favorite) " favorite" else ""
        """<g class="bar$favoriteClass" style="--i: $i">""" +
            """<rect class="edge" y="${(96 - height).svg()}" $attributes/>""" +
            """<rect class="top" y="${(90 - height).svg()}" $attributes/>""" +
            """<text x="${x + 17}" y="118">${day.name.first()}</text></g>"""
    }.joinToString("")
    return svg(328, 122, "Your presses by day of the week", bars)
}
