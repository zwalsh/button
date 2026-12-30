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

    @Test
    fun `the top percent is only shown for the top half`() {
        val stats = wrappedStats()
        every { service.wrapped(2023, "half") } returns Wrapped(2023, "Al", stats.copy(percentile = 50))
        every { service.wrapped(2023, "rest") } returns Wrapped(2023, "Bo", stats.copy(percentile = 51))

        withContactTestApp {
            routing { with(controller) { wrappedRoute() } }

            assertThat(client.get("/wrapped/2023/half").bodyAsText()).contains("top 50%")
            val rest = client.get("/wrapped/2023/rest").bodyAsText()
            assertThat(rest).doesNotContain("top 51%")
            assertThat(rest).contains("2nd overall")
        }
    }
}
