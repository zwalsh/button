package sh.zachwal.button.admin

import com.google.common.truth.Truth.assertThat
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.zachwal.button.config.UmamiConfig
import sh.zachwal.button.config.jsDsn
import sh.zachwal.button.config.jsEnv
import sh.zachwal.button.config.umamiConfig
import sh.zachwal.button.db.jdbi.contact
import sh.zachwal.button.testing.withContactTestApp
import java.time.ZoneId

class ContactPressStatsControllerTest {

    @BeforeEach
    fun setup() {
        // Globals that the shared page head reads
        jsDsn = ""
        jsEnv = "test"
        umamiConfig = UmamiConfig(umamiUrl = "", websiteId = "")
    }

    @Test
    fun `leaderboard uses and shows the viewer's time zone`() = withContactTestApp(contactId = 7) {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val service = mockk<ContactPressStatsService>()
        every { service.zoneForContact(7) } returns tokyo
        every { service.pressStats(any(), any()) } returns listOf(ContactPressStat(contact(name = "Alice"), 12L))
        val controller = ContactPressStatsController(service)
        routing { with(controller) { leaderboard() } }
        val client = createClient { install(HttpCookies) }
        client.get("/test/set-session")

        val body = client.get("/leaderboard?range=today").bodyAsText()

        verify { service.pressStats(TimeRange.TODAY, tokyo) }
        assertThat(body).contains("Days start at midnight, Tokyo")
        assertThat(body).contains("Alice")
    }
}
