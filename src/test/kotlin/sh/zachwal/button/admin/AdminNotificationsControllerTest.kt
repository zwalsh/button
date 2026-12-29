package sh.zachwal.button.admin

import org.junit.jupiter.api.Test
import sh.zachwal.button.db.jdbi.NotificationSummary
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class AdminNotificationsControllerTest {

    private val sentDate = Instant.parse("2026-12-28T09:42:21Z")
    private val muchLater = sentDate.plus(Duration.ofHours(1))

    private val notification = NotificationSummary(
        id = 1,
        sentDate = sentDate,
        triggeredByName = "Jenna",
        sentCount = 36,
        eligibleCount = 36,
        quietHoursCount = 2,
        snoozedCount = 0,
        notificationsOffCount = 1,
        inactiveCount = 39,
    )

    private val beforeSkipsWereRecorded = notification.copy(
        eligibleCount = null,
        quietHoursCount = null,
        snoozedCount = null,
        notificationsOffCount = null,
        inactiveCount = null,
    )

    @Test
    fun `times are Eastern, in winter and summer`() {
        assertEquals("4:42am ET", formatTime(sentDate))
        assertEquals("2:37pm ET", formatTime(Instant.parse("2026-07-31T18:37:27Z")))
    }

    @Test
    fun `skipLines leaves out reasons that skipped nobody`() {
        assertEquals(listOf("2 quiet hours", "1 turned off", "39 inactive"), skipLines(notification))
    }

    @Test
    fun `skipLines is null when skips weren't recorded`() {
        assertNull(skipLines(beforeSkipsWereRecorded))
    }

    @Test
    fun `failedCount is the eligible contacts who weren't texted`() {
        assertEquals(0, failedCount(notification, muchLater))
        assertEquals(6, failedCount(notification.copy(sentCount = 30), muchLater))
    }

    @Test
    fun `failedCount is zero while texts may still be sending`() {
        assertEquals(0, failedCount(notification.copy(sentCount = 30), sentDate.plusSeconds(5)))
    }

    @Test
    fun `failedCount is zero when the eligible count wasn't recorded`() {
        assertEquals(0, failedCount(beforeSkipsWereRecorded, muchLater))
    }
}
