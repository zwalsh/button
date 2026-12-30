package sh.zachwal.button.admin

import com.google.inject.Inject
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import kotlinx.html.HTML
import kotlinx.html.TBODY
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.span
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import sh.zachwal.button.controller.Controller
import sh.zachwal.button.db.dao.NotificationDAO
import sh.zachwal.button.db.jdbi.Notification
import sh.zachwal.button.db.jdbi.NotificationDetails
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
private const val SEPARATOR = " · "
private val EASTERN = ZoneId.of("America/New_York")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val DATE_WITH_YEAR_FORMAT = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)
private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mma", Locale.US)

// How long to wait after a notification before counting its unsent texts as failed
private val FAILED_AFTER = Duration.ofMinutes(10)

internal fun formatDate(instant: Instant, now: Instant): String {
    val date = instant.atZone(EASTERN)
    val format = if (date.year == now.atZone(EASTERN).year) DATE_FORMAT else DATE_WITH_YEAR_FORMAT
    return format.format(date)
}

internal fun formatTime(instant: Instant): String =
    TIME_FORMAT.format(instant.atZone(EASTERN)).lowercase() + " ET"

/** Why active contacts weren't texted, such as "2 in quiet hours". Empty if that wasn't recorded. */
internal fun skipReasons(notification: Notification): List<String> =
    listOf(
        notification.quietHoursCount to "in quiet hours",
        notification.snoozedCount to "snoozed",
        notification.notificationsOffCount to "turned off",
    ).filter { (count, _) -> count != null && count > 0 }
        .map { (count, reason) -> "$count $reason" }

/**
 * How many contacts should have been texted but weren't, such as after hitting the monthly limit.
 *
 * Sending every text can take a few minutes. Until [FAILED_AFTER] has passed, the rest may still be on
 * their way, so this returns 0.
 */
internal fun failedCount(details: NotificationDetails, now: Instant): Int {
    val notification = details.notification
    val eligible = notification.eligibleCount ?: return 0
    if (notification.sentDate.plus(FAILED_AFTER).isAfter(now)) {
        return 0
    }
    return (eligible - details.sentCount).coerceAtLeast(0)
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

    private fun HTML.notificationsPage(notifications: List<NotificationDetails>, now: Instant) {
        head {
            title { +"Notifications" }
            headSetup()
        }
        body {
            div(classes = "container px-2") {
                h1(classes = "mt-4 text-center") { +"Notifications" }
                responsiveTable {
                    thead {
                        tr {
                            th { +"When" }
                            th { +"Who" }
                            th(classes = "text-right") { +"Sent" }
                        }
                    }
                    tbody {
                        notifications.forEach { notificationRow(it, now) }
                    }
                }
            }
        }
    }

    private fun TBODY.notificationRow(details: NotificationDetails, now: Instant) {
        val notification = details.notification
        tr {
            td(classes = "text-nowrap") {
                +formatDate(notification.sentDate, now)
                div(classes = "text-muted small") { +formatTime(notification.sentDate) }
            }
            td {
                val name = details.triggeredByName
                if (name == null) {
                    span(classes = "text-muted") { +"Anonymous" }
                } else {
                    +name
                }
            }
            td(classes = "text-right") { +"${details.sentCount}" }
        }

        val failed = failedCount(details, now)
        val skipReasons = skipReasons(notification)
        if (failed > 0 || skipReasons.isNotEmpty()) {
            tr {
                td(classes = "border-0 pt-0 text-muted small") {
                    colSpan = "3"
                    if (failed > 0) {
                        span(classes = "text-danger") { +"$failed failed" }
                        if (skipReasons.isNotEmpty()) {
                            +SEPARATOR
                        }
                    }
                    +skipReasons.joinToString(SEPARATOR)
                }
            }
        }
    }
}
