package sh.zachwal.button.wrapped

import java.time.DayOfWeek

/** Everything the Wrapped page shows. */
data class Wrapped(
    val year: Int,
    val name: String,
    val stats: WrappedStats,
) {
    /** On how many dates they pressed on each day of the week. */
    val daysByWeekday: Map<DayOfWeek, Int> =
        DayOfWeek.entries.associateWith { day -> stats.pressesByDate.keys.count { it.dayOfWeek == day } }

    private val pressesByWeekday: Map<DayOfWeek, Int> = DayOfWeek.entries.associateWith { day ->
        stats.pressesByDate.filterKeys { it.dayOfWeek == day }.values.sum()
    }

    /** The weekday pressed on the most dates. Ties go to more presses, then the earlier day, Monday first. */
    val favoriteDay: DayOfWeek = DayOfWeek.entries.maxWith(
        compareBy<DayOfWeek> { daysByWeekday.getValue(it) }.thenBy { pressesByWeekday.getValue(it) }
    )

    /**
     * The hour, 0-23, pressed on the most dates, whatever their weekday. Ties go to more presses, then
     * the earlier hour.
     */
    val favoriteHour: Int = (0..23).maxWith(
        compareBy<Int> { stats.daysByHour[it] }.thenBy { stats.pressesByHour[it] }
    )
}
