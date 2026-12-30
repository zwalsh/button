package sh.zachwal.button.wrapped

import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

internal fun formatCount(count: Int): String = String.format(Locale.US, "%,d", count)

/** Such as "4PM" for 16. */
internal fun formatHour(hour: Int): String {
    val hour12 = if (hour % 12 == 0) 12 else hour % 12
    return "$hour12${if (hour < 12) "AM" else "PM"}"
}

/** Such as "Sundays". */
internal fun formatWeekdays(day: DayOfWeek): String = "${day.getDisplayName(TextStyle.FULL, Locale.US)}s"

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
