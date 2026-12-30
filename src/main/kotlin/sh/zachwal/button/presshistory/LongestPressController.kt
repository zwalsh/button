package sh.zachwal.button.presshistory

import com.google.inject.Inject
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import kotlinx.html.HTML
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.link
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import sh.zachwal.button.controller.Controller
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.jdbi.LongestPress
import sh.zachwal.button.sharedhtml.headSetup
import sh.zachwal.button.sharedhtml.responsiveTable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** About when the fix for stuck touch presses (#151) went live. Durations recorded before it are unreliable. */
private val RELIABLE_SINCE = Instant.parse("2026-12-23T21:16:00Z")
private const val MAX_ROWS = 50
private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneId.of("America/New_York"))

@Controller
class LongestPressController @Inject constructor(
    private val pressDAO: PressDAO,
) {

    internal fun Routing.longestPresses() {
        get("/longest-presses") {
            val presses = pressDAO.longestPressByContact(RELIABLE_SINCE, MAX_ROWS)
            call.respondHtml { longestPressesPage(presses) }
        }
    }

    private fun HTML.longestPressesPage(presses: List<LongestPress>) {
        head {
            title { +"Longest Presses" }
            headSetup()
            link(rel = "stylesheet", href = "/static/src/css/leaderboard.css", type = "text/css")
        }
        body {
            div(classes = "container") {
                h1(classes = "mt-4 text-center") { +"Longest Presses" }
                responsiveTable(classes = "mt-3") {
                    thead {
                        tr {
                            th { +"Name" }
                            th { +"Duration" }
                            th { +"Date" }
                        }
                    }
                    tbody {
                        presses.forEach { press ->
                            tr {
                                td(classes = "text-break") { +press.name }
                                td { +formatPressDuration(press.duration) }
                                td(classes = "text-nowrap") { +DATE_FORMAT.format(press.time) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Rounds to the nearest second: `m:ss`, or `h:mm:ss` from an hour up. */
internal fun formatPressDuration(duration: Duration): String {
    val rounded = Duration.ofSeconds(duration.plusMillis(500).toSeconds())
    val minutes = rounded.toMinutesPart()
    val seconds = rounded.toSecondsPart()
    return if (rounded.toHours() > 0) {
        "%d:%02d:%02d".format(rounded.toHours(), minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
