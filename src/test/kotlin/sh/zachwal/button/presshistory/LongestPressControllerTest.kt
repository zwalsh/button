package sh.zachwal.button.presshistory

import com.google.common.truth.Truth.assertThat
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.routing
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import sh.zachwal.button.config.UmamiConfig
import sh.zachwal.button.config.initUmami
import sh.zachwal.button.config.jsDsn
import sh.zachwal.button.config.jsEnv
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.jdbi.LongestPress
import sh.zachwal.button.testing.withContactTestApp
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

internal class LongestPressControllerTest {

    private val pressDAO = mockk<PressDAO>()
    private val controller = LongestPressController(pressDAO)

    @Test
    fun `page loads without a session and shows Eastern dates`() = withContactTestApp {
        // Globals that the shared page head reads
        jsDsn = ""
        jsEnv = "TEST"
        initUmami(UmamiConfig(umamiUrl = "", websiteId = ""))
        routing { with(controller) { longestPresses() } }
        val time = Instant.parse("2026-12-24T03:00:00Z")
        every { pressDAO.longestPressByContact(Instant.parse("2026-12-23T21:16:00Z"), 50) } returns
            listOf(LongestPress("Alice", time, time.plusSeconds(125)))

        val response = client.get("/longest-presses")

        assertEquals(HttpStatusCode.OK, response.status)
        val row = response.bodyAsText().substringAfter("<tbody>").replace(Regex("\\s*<[^>]+>\\s*"), "|")
        assertThat(row).contains("|Alice||2:05||Dec 23, 2026|")
    }

    @Test
    fun `durations are rounded to the nearest second`() {
        val expected = mapOf(
            1_000L to "0:01",
            1_499L to "0:01",
            1_500L to "0:02",
            59_499L to "0:59",
            59_500L to "1:00",
            2_753_000L to "45:53",
            3_599_499L to "59:59",
            3_599_500L to "1:00:00",
            3_723_000L to "1:02:03",
            90_000_000L to "25:00:00",
        )

        val actual = expected.mapValues { (millis, _) -> formatPressDuration(Duration.ofMillis(millis)) }

        assertEquals(expected, actual)
    }
}
