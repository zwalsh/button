package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.routing.routing
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import sh.zachwal.button.features.configureStatusPages
import sh.zachwal.button.testing.withContactTestApp
import java.time.LocalDate

class WrappedControllerTest {

    private val service: WrappedService = mockk()
    private val controller = WrappedController(service)

    @Test
    fun `a link that isn't found gets the 404 page`() {
        every { service.wrapped(2026, "nope") } throws NotFoundException("internal details")

        withContactTestApp {
            install(StatusPages) { configureStatusPages() }
            routing { with(controller) { wrappedRoute() } }

            val response = client.get("/wrapped/2026/nope")

            assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(response.bodyAsText()).contains("Resource not found")
            assertThat(response.bodyAsText()).doesNotContain("internal details")
        }
    }

    @Test
    fun `the page shows the stats and escapes the name`() {
        every { service.wrapped(2023, "id") } returns Wrapped(2023, "<b>Al</b>", wrappedStats())

        withContactTestApp {
            routing { with(controller) { wrappedRoute() } }

            val response = client.get("/wrapped/2023/id")

            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val page = response.bodyAsText()
            assertThat(page).contains("Hi, &lt;b&gt;Al&lt;/b&gt;.")
            assertThat(page).doesNotContain("<b>Al</b>")
            assertThat(page).contains("3,131")
            assertThat(page).contains("2nd overall")
            assertThat(page).contains("3rd overall")
            assertThat(page).contains("You pressed most often on…")
            assertThat(page).contains("Sundays")
            assertThat(page).contains("You pressed most often at…")
            assertThat(page).contains("12PM")
            assertThat(page).contains(">1 Sunday<")
            assertThat(page).contains(">1 day<")
        }
    }

    @Test
    fun `the weekday and time cards say how many different days they're about`() {
        val monday = LocalDate.of(2025, 6, 2)
        val stats = wrappedStats().copy(
            pressesByDate = mapOf(monday to 5, monday.plusWeeks(1) to 1, monday.plusDays(1) to 1),
            daysByHour = hours(9 to 3, 16 to 1),
        )
        every { service.wrapped(2025, "id") } returns Wrapped(2025, "Al", stats)

        withContactTestApp {
            routing { with(controller) { wrappedRoute() } }

            val page = client.get("/wrapped/2025/id").bodyAsText()

            assertThat(page).contains(">2 different Mondays<")
            assertThat(page).contains(">3 different days<")
        }
    }

    private fun page(stats: WrappedStats): String {
        every { service.wrapped(2023, "id") } returns Wrapped(2023, "Al", stats)
        var page = ""
        withContactTestApp {
            routing { with(controller) { wrappedRoute() } }

            page = client.get("/wrapped/2023/id").bodyAsText()
        }
        return page
    }

    @Test
    fun `the page shows the biggest day, longest session, streak and everyone's total`() {
        val page = page(wrappedStats().copy(longestStreak = 12))

        assertThat(page).contains("Your biggest day was…")
        assertThat(page).contains("December 10")
        assertThat(page).contains("3,000 presses")
        assertThat(page).contains("Your longest session was…")
        assertThat(page).contains("3m 11s")
        assertThat(page).contains("🔥 12 days in a row")
        assertThat(page).contains("Together, we pressed…")
        assertThat(page).contains("4,499,389")
        assertThat(page).contains("times.")
    }

    @Test
    fun `short streaks and sessions under a second are left out`() {
        val stats = wrappedStats()
        val page = page(
            stats.copy(longestStreak = 2, longestSession = stats.longestSession.copy(millis = 999))
        )

        assertThat(page).doesNotContain("in a row")
        assertThat(page).doesNotContain("Your longest session was…")
    }

    @Test
    fun `a streak of 3 days and a session of a second are shown`() {
        val stats = wrappedStats()
        val page = page(
            stats.copy(longestStreak = 3, longestSession = stats.longestSession.copy(millis = 1000))
        )

        assertThat(page).contains("3 days in a row")
        assertThat(page).contains("Your longest session was…")
    }

    @Test
    fun `single presses are singular`() {
        val page = page(
            wrappedStats().copy(
                pressesByDate = mapOf(LocalDate.of(2023, 9, 30) to 1),
                everyone = EveryoneStats(presses = 1),
            )
        )

        assertThat(page).contains("September 30")
        assertThat(page).contains(">1 press<")
        assertThat(page).contains(">time.<")
    }

    @Test
    fun `the top percent is only shown for the top half`() {
        assertThat(page(wrappedStats().copy(percentile = 50))).contains("top 50%")

        val rest = page(wrappedStats().copy(percentile = 51))
        assertThat(rest).doesNotContain("top 51%")
        assertThat(rest).contains("2nd overall")
    }
}
