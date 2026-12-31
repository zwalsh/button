package sh.zachwal.button.wrapped

import kotlinx.html.ButtonType
import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.p
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.title
import kotlinx.html.unsafe
import sh.zachwal.button.sharedhtml.headSetup
import java.time.format.TextStyle
import java.util.Locale

/** Shorter streaks aren't worth mentioning. */
private const val MIN_STREAK_SHOWN = 3

/**
 * One full-screen card. Cards with a [question] start as a button that reveals the answer.
 *
 * [name] sets the CSS class, such as "card-days", and its stylesheet, css/wrapped/card-days.css.
 */
private class Card(
    val name: String,
    val question: String? = null,
    val answer: DIV.() -> Unit,
)

private fun cards(wrapped: Wrapped): List<Card> = listOfNotNull(
    welcomeCard(wrapped),
    pressesCard(wrapped),
    daysCard(wrapped),
    weekdayCard(wrapped),
    timeCard(wrapped),
    peakCard(wrapped),
    biggestDayCard(wrapped),
    sessionCard(wrapped),
    totalTimeCard(wrapped),
    textsCard(wrapped),
    answeredCard(wrapped),
    peopleCard(wrapped),
    partyCard(wrapped),
    buddyCard(wrapped),
    everyoneCard(wrapped),
    summaryCard(wrapped),
)

fun HTML.wrappedPage(wrapped: Wrapped) {
    val cards = cards(wrapped)
    attributes["lang"] = "en"
    head {
        title {
            +"${wrapped.name}'s ${wrapped.year} Wrapped"
        }
        headSetup()
        link(href = "/static/src/css/wrapped/base.css", rel = "stylesheet")
        cards.forEach {
            link(href = "/static/src/css/wrapped/card-${it.name}.css", rel = "stylesheet")
        }
        script {
            type = "module"
            src = "/static/src/js/wrapped.js"
        }
    }
    body {
        main {
            cards.forEachIndexed { i, card ->
                section(classes = "wrapped-card card-${card.name}") {
                    card.question?.let { question ->
                        div(classes = "face question") {
                            h2 { +question }
                            div(classes = "middle") {
                                button(classes = "disc press", type = ButtonType.button) { +"Press" }
                            }
                            cardEdges(i, cards.size)
                        }
                    }
                    div(classes = "face answer") {
                        if (card.question != null) {
                            attributes["hidden"] = "hidden"
                            attributes["tabindex"] = "-1"
                        }
                        card.answer(this)
                        cardEdges(i, cards.size)
                    }
                }
            }
        }
    }
}

private fun welcomeCard(wrapped: Wrapped) = Card("welcome") {
    h1 { +"Hi, ${wrapped.name}." }
    div(classes = "disc") {
        bigText("${wrapped.year}", maxSize = 126, maxWidth = 330)
    }
}

/** "Top 90%" isn't something to celebrate. */
private const val MOST_PERCENT_SHOWN = 50

private fun pressesCard(wrapped: Wrapped) = Card("presses", "You pressed the Button…") {
    h2 { +"You pressed the Button…" }
    div(classes = "middle") {
        div(classes = "disc pressed") {
            bigText(formatCount(wrapped.stats.count), maxSize = 92, maxWidth = 270, countUp = true)
        }
        p(classes = "unit") { +if (wrapped.stats.count == 1) "time" else "times" }
        div(classes = "pills") {
            span(classes = "pill") { +"${ordinal(wrapped.stats.rank)} overall" }
            if (wrapped.stats.percentile <= MOST_PERCENT_SHOWN) {
                span(classes = "pill") { +"top ${wrapped.stats.percentile}%" }
            }
        }
    }
}

private fun daysCard(wrapped: Wrapped) = Card("days", "You pressed on…") {
    h2 { +"You pressed on…" }
    bigText("${wrapped.stats.uniqueDaysCount}", maxSize = 122, maxWidth = 330)
    h2 { +if (wrapped.stats.uniqueDaysCount == 1) "day." else "different days." }
    div(classes = "middle") {
        graphic(yearGrid(wrapped.year, wrapped.stats.pressesByDate.keys))
        div(classes = "pills") {
            span(classes = "pill") { +"${ordinal(wrapped.stats.uniqueDaysRank)} overall" }
            if (wrapped.stats.longestStreak >= MIN_STREAK_SHOWN) {
                span(classes = "pill") { +"🔥 ${wrapped.stats.longestStreak} days in a row" }
            }
        }
    }
}

private fun weekdayCard(wrapped: Wrapped) = Card("weekday", "You pressed most often on…") {
    h2 { +"You pressed most often on…" }
    bigText(formatWeekdays(wrapped.favoriteDay), maxSize = 80, maxWidth = 330)
    div(classes = "middle") {
        graphic(weekdayStacks(wrapped.daysByWeekday, wrapped.favoriteDay))
        val days = wrapped.daysByWeekday.getValue(wrapped.favoriteDay)
        val weekday = wrapped.favoriteDay.getDisplayName(TextStyle.FULL, Locale.US)
        span(classes = "pill") { +if (days == 1) "1 $weekday" else "$days different ${weekday}s" }
    }
}

private fun timeCard(wrapped: Wrapped) = Card("time", "You pressed most often at…") {
    h2 { +"You pressed most often at…" }
    div(classes = "middle") {
        div(classes = "clock") {
            graphic(hourRing(wrapped.stats.daysByHour, wrapped.favoriteHour))
            div(classes = "disc") {
                bigText(formatHour(wrapped.favoriteHour), maxSize = 46, maxWidth = 112)
            }
        }
        val days = wrapped.stats.daysByHour[wrapped.favoriteHour]
        span(classes = "pill") { +if (days == 1) "1 day" else "$days different days" }
    }
}

private fun peakCard(wrapped: Wrapped) = Card("peak", "Your peak press speed was…") {
    val minute = wrapped.stats.busiestMinute
    h2 { +"Your peak press speed was…" }
    div(classes = "middle") {
        div(classes = "rings") {
            repeat(PEAK_RINGS) {
                span(classes = "ring") {
                    attributes["aria-hidden"] = "true"
                    attributes["style"] = "--i: ${it + 1}"
                }
            }
            div(classes = "disc") {
                if (minute.presses >= PRESSES_FOR_PER_SECOND) {
                    bigText(formatPerSecond(minute.presses), maxSize = 112, maxWidth = 230)
                    p(classes = "unit") { +"per second" }
                } else {
                    bigText("${minute.presses}", maxSize = 112, maxWidth = 230)
                    p(classes = "unit") { +"${pressOrPresses(minute.presses)} in one minute" }
                }
            }
        }
    }
    p(classes = "when") { +formatDate(minute.startedAt) }
}

private const val PEAK_RINGS = 4

/** Enough to fill the card. */
private const val TEXT_BUBBLES = 10

private fun textsCard(wrapped: Wrapped): Card? {
    val texts = wrapped.textsTriggered ?: return null
    return Card("texts", "You triggered…") {
        h2 { +"You triggered…" }
        div(classes = "middle") {
            div(classes = "bubbles") {
                attributes["aria-hidden"] = "true"
                repeat(TEXT_BUBBLES) {
                    span(classes = "bubble") {
                        attributes["style"] = "--i: $it"
                        +"Someone's pressing The Button!"
                    }
                }
            }
            div(classes = "total") {
                bigText(formatCount(texts), maxSize = 104, maxWidth = 260)
                p(classes = "unit") { +if (texts == 1) "text!" else "texts!" }
            }
        }
    }
}

private fun partyCard(wrapped: Wrapped): Card? {
    val party = wrapped.stats.biggestParty ?: return null
    val names = party.otherContactIds.mapNotNull { wrapped.namesByContactId[it] }
    val seats = seatNames(names)
    return Card("party", "Your biggest Button Party…") {
        h2 { +"Your biggest Button Party…" }
        div(classes = "middle") {
            div(classes = "guests") {
                graphic(partyLines(seats.map { (_, slot) -> slot }))
                div(classes = "disc") {
                    bigText("${party.otherContactIds.size + 1}", maxSize = 74, maxWidth = 118)
                    p(classes = "unit") { +"at once" }
                }
                seats.forEachIndexed { i, (name, slot) ->
                    span(classes = "guest") {
                        attributes["style"] =
                            "--x: ${slot.x}; --y: ${slot.y}; --width: ${slot.maxWidth}; --i: $i"
                        +name
                    }
                }
            }
        }
        p(classes = "when") { +formatDateTime(party.minute) }
    }
}

private fun pressOrPresses(count: Int) = if (count == 1) "press" else "presses"

private fun answeredCard(wrapped: Wrapped): Card? {
    val answered = wrapped.stats.textsAnswered
    val fastest = wrapped.stats.fastestAnswerMillis
    if (answered == 0 || fastest == null) return null
    val question = "You answered the Button’s texts…"
    return Card("answered", question) {
        h2 { +question }
        bigText(formatCount(answered), maxSize = 122, maxWidth = 330)
        h2 { +if (answered == 1) "time." else "times." }
        div(classes = "middle") {
            graphic(answeredText())
            span(classes = "pill") { +"Fastest: ${formatAnswerTime(fastest)}" }
        }
    }
}

private fun peopleCard(wrapped: Wrapped): Card? {
    val people = wrapped.stats.peoplePressedWith
    if (people == 0) return null
    return Card("people", "You pressed with…") {
        h2 { +"You pressed with…" }
        bigText(formatCount(people), maxSize = 122, maxWidth = 330)
        h2 { +if (people == 1) "different person." else "different people." }
        div(classes = "middle") {
            graphic(crowd(people))
        }
    }
}

/** A long name shrinks, but no smaller than this. Past that it wraps, then ends in an ellipsis after two lines. */
private const val SMALLEST_NAME = 36

private fun buddyCard(wrapped: Wrapped): Card? {
    val buddy = wrapped.stats.buddy ?: return null
    val name = wrapped.namesByContactId[buddy.contactId] ?: return null
    return Card("buddy", "You pressed most often with…") {
        h2 { +"You pressed most often with…" }
        p(classes = "big name") {
            attributes["style"] = "--size: ${maxOf(SMALLEST_NAME, fitSize(name, maxSize = 88, maxWidth = 320))}"
            +name
        }
        div(classes = "middle") {
            graphic(twoButtons())
            val minutes = if (buddy.sharedMinutes == 1) "minute" else "minutes"
            span(classes = "pill") { +"${formatCount(buddy.sharedMinutes)} $minutes pressing together" }
        }
    }
}

private fun biggestDayCard(wrapped: Wrapped) = Card("biggest-day", "Your biggest day was…") {
    val presses = wrapped.stats.pressesByDate.getValue(wrapped.biggestDay)
    h2 { +"Your biggest day was…" }
    bigText(formatMonthAndDay(wrapped.biggestDay), maxSize = 76, maxWidth = 330)
    p(classes = "unit") { +"${formatCount(presses)} ${pressOrPresses(presses)}" }
    div(classes = "middle") {
        // The date is already written above
        div(classes = "calendar") {
            attributes["aria-hidden"] = "true"
            bigText("${wrapped.biggestDay.dayOfMonth}", maxSize = 188, maxWidth = 260)
        }
    }
}

/** Null if there was never a second press within 3 minutes of the first, or all were within a second. */
private fun sessionCard(wrapped: Wrapped): Card? {
    val millis = wrapped.stats.longestSession.millis
    if (millis < 1000) return null
    return Card("session", "Your longest session was…") {
        h2 { +"Your longest session was…" }
        bigText(formatDuration(millis), maxSize = 104, maxWidth = 330)
        div(classes = "middle") {
            graphic(stopwatch(millis))
        }
    }
}

/** Null if every session was a single press, or they add up to less than a second. */
private fun totalTimeCard(wrapped: Wrapped): Card? {
    val millis = wrapped.stats.totalTimeMillis
    if (millis < 1000) return null
    return Card("total-time", "You spent…") {
        h2 { +"You spent…" }
        bigText(formatDuration(millis), maxSize = 104, maxWidth = 330)
        h2 { +"pressing the Button." }
        div(classes = "middle") {
            graphic(hourglass())
        }
    }
}

private fun everyoneCard(wrapped: Wrapped) = Card("everyone", "Together, we pressed…") {
    val presses = wrapped.stats.everyone.presses
    h2 { +"Together, we pressed…" }
    bigText(formatCount(presses), maxSize = 96, maxWidth = 330)
    h2 { +if (presses == 1) "time." else "times." }
    // A field of little buttons, drawn by card-everyone.css
    div(classes = "crowd") {
        attributes["aria-hidden"] = "true"
    }
}

/** An arrow coming out of a box. */
private const val SHARE_ICON =
    """<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 15V3M7 8l5-5 5 5M8 11H5v10h14V11h-3"/></svg>"""

private fun summaryCard(wrapped: Wrapped) = Card("summary") {
    h2 { +"${wrapped.name}’s ${wrapped.year}" }
    div(classes = "tiles") {
        val presses = pressOrPresses(wrapped.stats.count)
        tile("presses", formatCount(wrapped.stats.count), "$presses · ${ordinal(wrapped.stats.rank)} overall")
        tile("days", "${wrapped.stats.uniqueDaysCount}", if (wrapped.stats.uniqueDaysCount == 1) "day" else "days")
        if (wrapped.stats.totalTimeMillis >= 1000) {
            tile("total-time", formatDuration(wrapped.stats.totalTimeMillis), "total time")
        }
        val peak = wrapped.stats.busiestMinute.presses
        val speed = if (peak >= PRESSES_FOR_PER_SECOND) "${formatPerSecond(peak)}/sec" else "$peak/min"
        tile("peak", speed, "peak speed")
        wrapped.textsTriggered?.let { tile("texts", formatCount(it), if (it == 1) "text triggered" else "texts triggered") }
        wrapped.stats.biggestParty?.let {
            tile("party", "${it.otherContactIds.size + 1} at once", "biggest party")
        }
    }
    div(classes = "ending") {
        a(href = "/", classes = "disc press") { +"Press" }
        button(classes = "share", type = ButtonType.button) {
            unsafe { +SHARE_ICON }
            +"Share"
        }
    }
}

private fun DIV.tile(name: String, value: String, label: String) {
    val wide = name == "presses"
    div(classes = "tile tile-$name") {
        bigText(value, maxSize = if (wide) 64 else 38, maxWidth = if (wide) 300 else 128)
        p { +label }
    }
}

/** A swipe arrow, except on the last card, and dots showing how far along you are. */
private fun DIV.cardEdges(index: Int, count: Int) {
    if (index < count - 1) {
        div(classes = "swipe") {
            attributes["aria-hidden"] = "true"
            unsafe { +"""<svg viewBox="0 0 24 14"><path d="M4 11l8-8 8 8"/></svg>""" }
        }
    }
    div(classes = "progress-dots") {
        attributes["aria-hidden"] = "true"
        repeat(count) { span(classes = if (it == index) "current" else null) {} }
    }
}

/**
 * Text with a solid edge below it, like the Button. Long text shrinks to fit [maxWidth]. Sizes are in
 * the page's own unit: a phone is about 390 wide.
 */
private fun FlowContent.bigText(text: String, maxSize: Int, maxWidth: Int, countUp: Boolean = false) {
    p(classes = if (countUp) "big count-up" else "big") {
        attributes["style"] = "--size: ${fitSize(text, maxSize, maxWidth)}"
        +text
    }
}

private fun FlowContent.graphic(svg: String) {
    div(classes = "graphic") {
        unsafe { +svg }
    }
}
