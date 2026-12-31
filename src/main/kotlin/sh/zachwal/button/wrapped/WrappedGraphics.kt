package sh.zachwal.button.wrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// SVGs for the Wrapped page. Colors come from the classes in css/wrapped/. They only hold numbers
// and fixed text, so nothing needs escaping.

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

/** A text arriving, and the Button being pressed in reply. */
internal fun answeredText(): String {
    val bubble = """<g class="bubble">""" +
        """<path class="shadow" d="$BUBBLE" transform="translate(0 8)"/><path class="paper" d="$BUBBLE"/>""" +
        """<circle class="edge" cx="52" cy="53" r="25"/><circle class="top" cx="52" cy="48" r="25"/>""" +
        """<path class="words" d="M93 37h107M93 62h70"/></g>"""
    val button = """<g class="reply">""" +
        """<circle class="halo" cx="215" cy="220" r="112"/><circle class="halo" cx="215" cy="220" r="94"/>""" +
        """<circle class="edge-pressed" cx="215" cy="226" r="76"/><circle class="pressed" cx="215" cy="220" r="76"/></g>"""
    val taps = """<path class="taps" d="M118 154l-24-16M104 204l-30-3M150 119l-12-24"/>"""
    return svg(338, 318, "A text, and the Button being pressed", bubble + button + taps)
}

/** A speech bubble with its tail at the bottom left. */
private const val BUBBLE = "M40 8H214a36 36 0 0 1 36 36v14a36 36 0 0 1-36 36H62L20 118l10-32" +
    "C16 80 8 68 8 54v-10A36 36 0 0 1 40 8z"

private const val CROWD_WIDTH = 338.0
private const val CROWD_HEIGHT = 390.0

/** How far apart the rows of [crowd] are, relative to the space between discs in a row. */
private const val ROW_SPACING = 0.9

/** One little button for each of [people], as large as they can be and still all fit. */
internal fun crowd(people: Int): String {
    // The space each disc gets across, shrinking until there's room for everyone
    var space = 200.0
    var perRow: Int
    var rows: Int
    do {
        space *= 0.98
        // Half a space is left over, so that rows can be staggered
        perRow = maxOf(1, (CROWD_WIDTH / space - 0.5).toInt())
        rows = (people + perRow - 1) / perRow
    } while (rows * space * ROW_SPACING > CROWD_HEIGHT)

    val radius = space * 0.41
    val depth = radius * 0.2
    val top = (CROWD_HEIGHT - rows * space * ROW_SPACING) / 2 + space * ROW_SPACING / 2
    // Everyone is spread evenly over the rows, so the last one isn't left nearly empty
    var placed = 0
    val discs = (0 until rows).joinToString("") { row ->
        val count = (people - placed + rows - row - 1) / (rows - row)
        placed += count
        val stagger = if (rows == 1 || people <= rows) {
            0.0
        } else if (row % 2 == 0) {
            -0.22
        } else {
            0.22
        }
        val y = top + row * space * ROW_SPACING
        val inRow = (0 until count).joinToString("") { column ->
            val x = (CROWD_WIDTH / 2 + (column - (count - 1) / 2.0 + stagger) * space).svg()
            """<circle class="edge" cx="$x" cy="${(y + depth).svg()}" r="${radius.svg()}"/>""" +
                """<circle class="top" cx="$x" cy="${y.svg()}" r="${radius.svg()}"/>"""
        }
        """<g style="--i: $row; --rows: $rows">$inRow</g>"""
    }
    return svg(CROWD_WIDTH.toInt(), CROWD_HEIGHT.toInt(), "A button for each person you pressed with", discs)
}

/** Two buttons side by side, one a little lower, both being pressed. */
internal fun twoButtons(): String {
    fun button(side: String, x: Int, y: Int) = """<g class="$side">""" +
        """<circle class="gap" cx="$x" cy="${y + 4}" r="113"/>""" +
        """<circle class="edge-pressed" cx="$x" cy="${y + 8}" r="104"/>""" +
        """<circle class="pressed" cx="$x" cy="$y" r="104"/></g>"""
    val halos = """<circle class="halo" cx="115" cy="120" r="132"/><circle class="halo" cx="223" cy="252" r="132"/>"""
    return svg(338, 370, "Two buttons being pressed together", halos + button("first", 115, 120) + button("second", 223, 252))
}

/** A stopwatch with a button for a face. Its dial is an hour, and the hand points at the minutes of [millis]. */
internal fun stopwatch(millis: Long): String {
    val ticks = (0 until 60).joinToString("") { minute ->
        val angle = minute * 2 * PI / 60
        val start = if (minute % 5 == 0) 110 else 122
        val x1 = (start * sin(angle)).svg()
        val y1 = (-start * cos(angle)).svg()
        val x2 = (130 * sin(angle)).svg()
        val y2 = (-130 * cos(angle)).svg()
        val style = if (minute % 5 == 0) "tick five" else "tick"
        """<line class="$style" x1="$x1" y1="$y1" x2="$x2" y2="$y2"/>"""
    }
    // Between two minutes, it points partway
    val degrees = (millis / 60_000.0 % 60 * 6).svg()
    // The knobs, then the case, then the face, each with its edge below it
    val knobs = """<rect class="case" x="-17" y="-190" width="34" height="42"/>""" +
        """<rect class="case" x="-40" y="-204" width="80" height="28" rx="12"/>""" +
        """<g transform="rotate(45)"><rect class="case" x="-15" y="-180" width="30" height="36" rx="8"/></g>"""
    val face = """<circle class="case-edge" cy="11" r="158"/><circle class="case" r="158"/>""" +
        """<circle class="edge" cy="7" r="142"/><circle class="top" r="140"/>"""
    val hand = """<g class="hand" style="transform: rotate(${degrees}deg)">""" +
        """<line x1="0" y1="26" x2="0" y2="-112"/></g><circle class="pin" r="17"/>"""
    return svg(338, 382, "A stopwatch", """<g transform="translate(169 207)">$knobs$face$ticks$hand</g>""")
}

/** An hourglass with little buttons for sand, most of them already at the bottom. */
internal fun hourglass(): String {
    fun disc(x: Int, y: Int) =
        """<circle class="edge" cx="$x" cy="${y + 3}" r="14"/><circle class="top" cx="$x" cy="$y" r="14"/>"""

    /** [count] buttons side by side in the middle. */
    fun row(count: Int, y: Int) = (0 until count).joinToString("") { disc(169 + it * 32 - (count - 1) * 16, y) }

    val glass = """<path class="glass" d="M64 26H274V90C274 150 192 162 192 200S274 250 274 310V374H64V310""" +
        """C64 250 146 238 146 200S64 150 64 90z"/>"""
    val top = row(1, 160) + row(2, 131) + row(3, 102)
    val bottom = (0 until 4).joinToString("") { """<g class="sand" style="--i: $it">${row(6 - it, 349 - it * 28)}</g>""" }
    val ends = listOf(4, 366).joinToString("") { y ->
        """<rect class="end-edge" x="40" y="${y + 9}" width="258" height="30" rx="15"/>""" +
            """<rect class="end" x="40" y="$y" width="258" height="30" rx="15"/>"""
    }
    return svg(338, 408, "An hourglass", glass + top + disc(169, 205) + bottom + ends)
}
