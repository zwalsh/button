package sh.zachwal.button.wrapped

// Where the biggest party card puts names, in the page's --u units. Pills can't overlap whatever the
// names are, since each is cut off at its slot's width.

internal const val PARTY_WIDTH = 338
internal const val PARTY_HEIGHT = 488
internal const val PARTY_CENTER_X = 169
internal const val PARTY_CENTER_Y = 244
internal const val PARTY_DISC_SIZE = 180

/** A name pill centered on ([x], [y]). */
internal data class NameSlot(val x: Int, val y: Int, val maxWidth: Int)

/** A row of pills above or below the disc, [spread] out from the middle when it has two. */
private class NameRow(val y: Int, val spread: Int)

/** Top to bottom. The first three are above the disc. */
private val rows = listOf(
    NameRow(26, 82),
    NameRow(72, 93),
    NameRow(118, 84),
    NameRow(370, 84),
    NameRow(416, 93),
    NameRow(462, 82),
)

/** How many pills each of the [rows] has, for 1 name, 2 names and so on. */
private val pillsPerRow = listOf(
    "010000",
    "010010",
    "020010",
    "020020",
    "120020",
    "202020",
    "202021",
    "202202",
    "122202",
    "122221",
    "222221",
    "222222",
)

/** Beside the disc, where only short names fit, for the last names of a huge party. */
private val sideSlots = listOf(
    NameSlot(37, PARTY_CENTER_Y, 74),
    NameSlot(PARTY_WIDTH - 37, PARTY_CENTER_Y, 74),
)

/** The most names that fit. */
internal val MOST_NAMES = pillsPerRow.size + sideSlots.size

/** Slots for [names] pills, or for [MOST_NAMES] if there are more. */
internal fun nameSlots(names: Int): List<NameSlot> {
    if (names <= 0) return emptyList()
    val inRows = pillsPerRow[minOf(names, pillsPerRow.size) - 1].toList().zip(rows).flatMap { (pills, row) ->
        when (pills) {
            '1' -> listOf(NameSlot(PARTY_CENTER_X, row.y, 200))
            // Not quite level, so it doesn't look like a table
            '2' -> listOf(
                NameSlot(PARTY_CENTER_X - row.spread, row.y - 5, 150),
                NameSlot(PARTY_CENTER_X + row.spread, row.y + 5, 150),
            )
            else -> emptyList()
        }
    }
    return inRows + sideSlots.take(maxOf(0, names - pillsPerRow.size))
}

/** Each name with its slot, leaving out any that don't fit. The shortest go beside the disc. */
internal fun seatNames(names: List<String>): List<Pair<String, NameSlot>> {
    val fitting = names.take(MOST_NAMES)
    val ordered = if (fitting.size > pillsPerRow.size) fitting.sortedByDescending { it.length } else fitting
    return ordered.zip(nameSlots(ordered.size))
}
