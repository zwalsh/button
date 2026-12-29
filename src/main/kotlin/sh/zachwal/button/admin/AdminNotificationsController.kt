package sh.zachwal.button.admin

import com.google.inject.Inject
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import kotlinx.html.HTML
import kotlinx.html.TBODY
import kotlinx.html.body
import kotlinx.html.classes
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.p
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import sh.zachwal.button.controller.Controller
import sh.zachwal.button.db.dao.NotificationDAO
import sh.zachwal.button.db.jdbi.NotificationSummary
import sh.zachwal.button.roles.adminRoute
import sh.zachwal.button.sharedhtml.headSetup
import sh.zachwal.button.sharedhtml.responsiveTable
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_NOTIFICATIONS = 100
private val EASTERN = ZoneId.of("America/New_York")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mma", Locale.US)

// Texts go out over a few minutes, so a new notification isn't missing any yet
private val SENDING_TIME = Duration.ofMinutes(10)

internal fun formatTime(instant: Instant): String =
    TIME_FORMAT.format(instant.atZone(EASTERN)).lowercase() + " ET"

/** Why contacts weren't texted, such as "2 quiet hours". Null if it wasn't recorded. */
internal fun skipLines(notification: NotificationSummary): List<String>? {
    if (notification.eligibleCount == null) {
        return null
    }
    return listOf(
        notification.quietHoursCount to "quiet hours",
        notification.snoozedCount to "snoozed",
        notification.notificationsOffCount to "turned off",
        notification.inactiveCount to "inactive",
    ).filter { (count, _) -> count != null && count > 0 }
        .map { (count, reason) -> "$count $reason" }
}

/** How many eligible contacts never got a text, such as after hitting the monthly limit. */
internal fun failedCount(notification: NotificationSummary, now: Instant): Int {
    val eligible = notification.eligibleCount ?: return 0
    if (notification.sentDate.plus(SENDING_TIME).isAfter(now)) {
        return 0
    }
    return (eligible - notification.sentCount).coerceAtLeast(0)
}

@Controller
class AdminNotificationsController @Inject constructor(
    private val notificationDAO: NotificationDAO,
    private val clock: Clock,
) {

    internal fun Routing.notifications() {
        adminRoute("/admin/notifications") {
            get {
                val notifications = notificationDAO.recentNotifications(MAX_NOTIFICATIONS)
                val now = clock.instant()
                call.respondHtml { notificationsPage(notifications, now) }
            }
        }
    }

    private fun HTML.notificationsPage(notifications: List<NotificationSummary>, now: Instant) {
        head {
            title { +"Notifications" }
            headSetup()
        }
        body {
            div(classes = "container px-2") {
                h1(classes = "mt-4 text-center") { +"Notifications" }
                p(classes = "text-center text-muted small") {
                    +"Last $MAX_NOTIFICATIONS. “–” means skips weren't recorded yet."
                }
                responsiveTable {
                    // Tight padding, so it fits a phone without scrolling sideways
                    classes += "table-sm"
                    thead {
                        tr {
                            th { +"When" }
                            th { +"Who" }
                            th(classes = "text-right") { +"Sent" }
                            th { +"Skipped" }
                        }
                    }
                    tbody {
                        notifications.forEach { notificationRow(it, now) }
                    }
                }
            }
        }
    }

    private fun TBODY.notificationRow(notification: NotificationSummary, now: Instant) {
        tr {
            td(classes = "text-nowrap") {
                +DATE_FORMAT.format(notification.sentDate.atZone(EASTERN))
                div(classes = "text-muted small") { +formatTime(notification.sentDate) }
            }
            td {
                val name = notification.triggeredByName
                if (name == null) {
                    div(classes = "text-muted") { +"Anonymous" }
                } else {
                    +name
                }
            }
            td(classes = "text-right") { +"${notification.sentCount}" }
            td(classes = "small") {
                val failed = failedCount(notification, now)
                if (failed > 0) {
                    div(classes = "text-danger") { +"$failed failed" }
                }
                val skips = skipLines(notification)
                when {
                    skips == null -> +"–"
                    skips.isEmpty() && failed == 0 -> +"None"
                    else -> skips.forEach { div { +it } }
                }
            }
        }
    }
}
