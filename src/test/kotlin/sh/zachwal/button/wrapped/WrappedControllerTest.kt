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
        }
    }
}
