package sh.zachwal.button.admin

import org.junit.jupiter.api.Test
import sh.zachwal.button.db.jdbi.Notification
import sh.zachwal.button.db.jdbi.NotificationDetails
import sh.zachwal.button.db.jdbi.notification
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

internal class AdminNotificationsControllerTest {

    private val sentDate = Instant.parse("2026-12-28T09:42:21Z")
    private val muchLater = sentDate.plus(Duration.ofHours(1))

    private val notification = notification(
        sentDate = sentDate,
        eligibleCount = 36,
        quietHoursCount = 2,
        snoozedCount = 0,
        notificationsOffCount = 1,
        inactiveCount = 39,
    )
    private val beforeSkipsWereRecorded = notification(sentDate = sentDate)

    private fun details(sentCount: Int, notification: Notification = this.notification) =
        NotificationDetails(notification, triggeredByName = "Jenna", sentCount = sentCount)

    @Test
    fun `times are Eastern, in winter and summer`() {
        assertEquals("4:42am ET", formatTime(sentDate))
        assertEquals("2:37pm ET", formatTime(Instant.parse("2026-07-31T18:37:27Z")))
    }

    @Test
    fun `dates have a year only when it isn't this year, in Eastern time`() {
        assertEquals("Mon, Dec 28", formatDate(sentDate, muchLater))
        assertEquals("Mon, Dec 28, 2026", formatDate(sentDate, Instant.parse("2027-01-01T12:00:00Z")))
        // Still December 31 in New York
        assertEquals("Thu, Dec 31", formatDate(Instant.parse("2027-01-01T04:00:00Z"), sentDate))
    }

    @Test
    fun `skipReasons leaves out inactive contacts and reasons that skipped nobody`() {
        assertEquals(listOf("2 in quiet hours", "1 turned off"), skipReasons(notification))
    }

    @Test
    fun `skipReasons is empty when skips weren't recorded`() {
        assertEquals(emptyList(), skipReasons(beforeSkipsWereRecorded))
    }

    @Test
    fun `failedCount is the eligible contacts who weren't texted`() {
        assertEquals(0, failedCount(details(sentCount = 36), muchLater))
        assertEquals(6, failedCount(details(sentCount = 30), muchLater))
    }

    @Test
    fun `failedCount is zero while texts may still be sending`() {
        assertEquals(0, failedCount(details(sentCount = 30), sentDate.plusSeconds(5)))
    }

    @Test
    fun `failedCount is zero when the eligible count wasn't recorded`() {
        assertEquals(0, failedCount(details(sentCount = 30, beforeSkipsWereRecorded), muchLater))
    }
}
