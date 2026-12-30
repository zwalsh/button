package sh.zachwal.button.wrapped

import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.util.getOrFail
import sh.zachwal.button.controller.Controller
import javax.inject.Inject

@Controller
class WrappedController @Inject constructor(
    private val wrappedService: WrappedService
) {

    internal fun Routing.wrappedRoute() {
        get("/wrapped/{year}/{wrappedId}") {
            val year = call.parameters.getOrFail("year").toInt()
            val wrapped = wrappedService.wrapped(year, call.parameters.getOrFail("wrappedId"))

            call.respondHtml { wrappedPage(wrapped) }
        }
    }
}
