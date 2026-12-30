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

/**
 * A 24-hour clock with midnight at the top, and a longer mark for each hour pressed on more days.
 *
 * @param days on how many dates each hour was pressed, midnight first
 */
internal fun hourRing(days: List<Int>, favorite: Int): String {
    val max = days.max()
    val marks = days.mapIndexed { hour, count ->
        val angle = hour * 2 * PI / 24 - PI / 2
        val end = 115 + 57.0 * count / max
        val (x1, y1) = 180 + 114 * cos(angle) to 180 + 114 * sin(angle)
        val (x2, y2) = 180 + end * cos(angle) to 180 + end * sin(angle)
        val style = if (hour == favorite) "class=\"favorite\" style=\"--i: $hour\"" else "style=\"--i: $hour\""
        """<line $style x1="${x1.svg()}" y1="${y1.svg()}" x2="${x2.svg()}" y2="${y2.svg()}"/>"""
    }.joinToString("")
    val labels = """<text x="180" y="98">12AM</text><text x="267" y="185">6AM</text>""" +
        """<text x="180" y="272">12PM</text><text x="93" y="185">6PM</text>"""
    return svg(360, 360, "The days you pressed, by hour of the day", marks + labels)
}

/** A line from the middle of the party to each name. */
internal fun partyLines(slots: List<NameSlot>): String {
    val lines = slots.joinToString("") {
        """<line x1="$PARTY_CENTER_X" y1="$PARTY_CENTER_Y" x2="${it.x}" y2="${it.y}"/>"""
    }
    return """<svg viewBox="0 0 $PARTY_WIDTH $PARTY_HEIGHT" aria-hidden="true">$lines</svg>"""
}

/** The tallest stack in [weekdayStacks]. A year has up to 53 of each weekday. */
private const val MOST_DISCS = 12

/**
 * A stack of little buttons for each day of the week, Sunday first: one for each date pressed on that
 * weekday, or scaled so the tallest stack has [MOST_DISCS].
 */
internal fun weekdayStacks(days: Map<DayOfWeek, Int>, favorite: DayOfWeek): String {
    val max = days.values.max()
    val sundayFirst = listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }
    val stacks = sundayFirst.mapIndexed { column, day ->
        val count = days.getValue(day)
        // Rounds down, so only as many days as the most gives a stack as tall
        val discs = when {
            max <= MOST_DISCS -> count
            count == 0 -> 0
            else -> maxOf(1, count * MOST_DISCS / max)
        }
        val x = 24.0 + column * 48.3
        val left = (x - 22).svg()
        val stack = (0 until discs).joinToString("") { level ->
            val y = 355 - level * 31
            """<g class="coin" style="--i: ${column + level}">""" +
                """<path class="edge" d="M$left ${y}v19a22 10 0 0 0 44 0v-19z"/>""" +
                """<ellipse class="top" cx="${x.svg()}" cy="$y" rx="22" ry="10"/></g>"""
        }
        val empty = """<ellipse class="empty" cx="${x.svg()}" cy="374" rx="22" ry="10"/>"""
        val favoriteClass = if (day == favorite) " favorite" else ""
        """<g class="stack$favoriteClass">${stack.ifEmpty { empty }}""" +
            """<text x="${x.svg()}" y="416">${day.name.first()}</text></g>"""
    }.joinToString("")
    return svg(338, 424, "The days you pressed, by day of the week", stacks)
}
