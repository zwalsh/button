package sh.zachwal.button.wrapped

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val easternTime = ZoneId.of("America/New_York")
private val dateFormat = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US).withZone(easternTime)
private val dateTimeFormat = DateTimeFormatter.ofPattern("EEE, MMM d · h:mma", Locale.US).withZone(easternTime)

/** The Eastern date, such as "Wed, Mar 18". */
internal fun formatDate(instant: Instant): String = dateFormat.format(instant)

/** The Eastern date and time, such as "Sat, Jul 4 · 9:41PM". */
internal fun formatDateTime(instant: Instant): String = dateTimeFormat.format(instant)

/** From this many presses in a minute, the speed is given per second. */
internal const val PRESSES_FOR_PER_SECOND = 60

/** Such as "6.4" for 384 presses in a minute. */
internal fun formatPerSecond(pressesInOneMinute: Int): String =
    String.format(Locale.US, "%.1f", pressesInOneMinute / 60.0)

internal fun formatCount(count: Int): String = String.format(Locale.US, "%,d", count)

/** Such as "4PM" for 16. */
internal fun formatHour(hour: Int): String {
    val hour12 = if (hour % 12 == 0) 12 else hour % 12
    return "$hour12${if (hour < 12) "AM" else "PM"}"
}

/** Such as "Sundays". */
internal fun formatWeekdays(day: DayOfWeek): String = "${day.getDisplayName(TextStyle.FULL, Locale.US)}s"

/** Such as "15 seconds" or "2m 5s". Rounds down, but never to no time at all. */
internal fun formatAnswerTime(millis: Long): String {
    val seconds = maxOf(1, millis / 1000)
    return when {
        seconds == 1L -> "1 second"
        seconds < 60 -> "$seconds seconds"
        else -> "${seconds / 60}m ${seconds % 60}s"
    }
}

private val monthAndDay = DateTimeFormatter.ofPattern("MMMM d", Locale.US)

/** Such as "August 9". */
internal fun formatMonthAndDay(date: LocalDate): String = date.format(monthAndDay)

/** Such as "45s", "3m 11s" or "1h 2m". Partial seconds are dropped. */
internal fun formatDuration(millis: Long): String {
    val seconds = millis / 1000
    return when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${seconds / 60 % 60}m"
    }
}

internal fun ordinal(n: Int): String {
    val suffix = when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }
    return "$n$suffix"
}

/** The largest font size up to [maxSize] at which [text] is at most about [maxWidth] wide. */
internal fun fitSize(text: String, maxSize: Int, maxWidth: Int): Int {
    // Widths in Arial Black, the widest of the page's fonts, relative to the font size
    val width = text.sumOf {
        when (it) {
            ',', '.', ' ', ':', '\'', '’' -> 0.34
            'M', 'W', 'm', 'w' -> 1.0
            in 'A'..'Z' -> 0.8
            else -> 0.67
        }
    }
    return minOf(maxSize, (maxWidth / width).toInt())
}
