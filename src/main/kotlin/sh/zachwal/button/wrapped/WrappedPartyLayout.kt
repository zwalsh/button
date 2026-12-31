package sh.zachwal.button.wrapped

// Where the biggest party card puts names, in the page's --u units. Pills can't overlap whatever the
// names are, since each is cut off at its slot's width.

internal const val PARTY_WIDTH = 338
internal const val PARTY_HEIGHT = 488
internal const val PARTY_CENTER_X = 169
internal const val PARTY_CENTER_Y = 244
internal const val PARTY_DISC_SIZE = 140

/** The most names that fit. */
internal const val MOST_NAMES = 14

/** A name pill centered on ([x], [y]). */
internal data class NameSlot(val x: Int, val y: Int, val maxWidth: Int)

/** Beside the disc, where only short names fit. */
private val sideSlots = listOf(
    NameSlot(42, PARTY_CENTER_Y - 8, 102),
    NameSlot(PARTY_WIDTH - 42, PARTY_CENTER_Y + 8, 102),
)

/** With fewer names than this, they all go above and below the disc. */
private const val FEWEST_WITH_SIDES = 5

/** How far the rows above the disc are from its middle, farthest first. Rows below mirror them. */
private fun rowDistances(rows: Int): List<Int> = when (rows) {
    1 -> listOf(136)
    2 -> listOf(216, 136)
    else -> listOf(222, 168, 114)
}

/** Slots for [names] pills on one side of the disc, farthest from it first: -1 is above and 1 is below. */
private fun slotsOnSide(names: Int, side: Int): List<NameSlot> {
    if (names == 0) return emptyList()
    val distances = rowDistances((names + 1) / 2)
    return distances.flatMapIndexed { row, distance ->
        val y = PARTY_CENTER_Y + side * distance
        if (row == 0 && names % 2 == 1) {
            listOf(NameSlot(PARTY_CENTER_X, y, 200))
        } else {
            // Not quite level, so it doesn't look like a table
            listOf(
                NameSlot(PARTY_CENTER_X - 88, y - 4, 160),
                NameSlot(PARTY_CENTER_X + 88, y + 4, 160),
            )
        }
    }
}

/** Slots for [names] pills, or for [MOST_NAMES] if there are more, from top to bottom. */
internal fun nameSlots(names: Int): List<NameSlot> {
    val shown = names.coerceIn(0, MOST_NAMES)
    val beside = if (shown >= FEWEST_WITH_SIDES) sideSlots else emptyList()
    val below = (shown - beside.size) / 2
    val above = shown - beside.size - below
    return slotsOnSide(above, side = -1) + beside + slotsOnSide(below, side = 1).sortedBy { it.y }
}

/** Each name with its slot, leaving out any that don't fit. The shortest go beside the disc. */
internal fun seatNames(names: List<String>): List<Pair<String, NameSlot>> {
    val slots = nameSlots(names.size)
    val fitting = names.take(slots.size)
    val besideCount = slots.count { it in sideSlots }
    val besideIndexes = fitting.indices.sortedBy { fitting[it].length }.take(besideCount).toSet()
    val beside = fitting.filterIndexed { i, _ -> i in besideIndexes }.iterator()
    val others = fitting.filterIndexed { i, _ -> i !in besideIndexes }.iterator()
    return slots.map { slot -> (if (slot in sideSlots) beside else others).next() to slot }
}
