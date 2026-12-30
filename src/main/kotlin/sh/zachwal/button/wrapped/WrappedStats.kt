package sh.zachwal.button.wrapped

import java.time.LocalDate

/** One contact's numbers for a year. */
data class WrappedStats(
    val count: Int,
    val rank: Int,
    /** 1-100 */
    val percentile: Int,
    val uniqueDaysCount: Int,
    val uniqueDaysRank: Int,
    /** 1-100 */
    val uniqueDaysPercentile: Int,
    /** Only days with presses. */
    val pressesByDate: Map<LocalDate, Int>,
    /** Seven days, Monday first, each with 24 hours, midnight first. */
    val pressesByWeekdayHour: List<List<Int>>,
)
