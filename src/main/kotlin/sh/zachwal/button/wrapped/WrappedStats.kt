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
    /** On how many dates they pressed in each of the 24 hours, midnight first. */
    val daysByHour: List<Int>,
    /** Presses in each of the 24 hours over the whole year, midnight first. */
    val pressesByHour: List<Int>,
)
