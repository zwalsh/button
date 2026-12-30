package sh.zachwal.button.wrapped

import java.time.DayOfWeek

/** Everything the Wrapped page shows. */
data class Wrapped(
    val year: Int,
    val name: String,
    val stats: WrappedStats,
) {
    val pressesByWeekday: Map<DayOfWeek, Int> =
        DayOfWeek.entries.associateWith { stats.pressesByWeekdayHour[it.ordinal].sum() }

    val favoriteDay: DayOfWeek = pressesByWeekday.maxBy { it.value }.key

    /** Presses on [favoriteDay] for each hour, midnight first. */
    val favoriteDayHours: List<Int> = stats.pressesByWeekdayHour[favoriteDay.ordinal]

    /** The busiest hour of [favoriteDay], 0-23. */
    val favoriteHour: Int = favoriteDayHours.indexOf(favoriteDayHours.max())
}
