package sh.zachwal.button.home

import com.google.common.truth.Truth.assertThat
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.zachwal.button.guice.JacksonModule
import sh.zachwal.button.presser.PressKey
import sh.zachwal.button.presser.Presser
import sh.zachwal.button.presser.PresserFactory
import sh.zachwal.button.presser.PresserManager
import sh.zachwal.button.presser.PresserObserver
import sh.zachwal.button.session.CONTACT_SESSION
import sh.zachwal.button.session.principals.ContactSessionPrincipal
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the /socket route on a real Netty server, because Ktor's in-memory test engine never touches Netty. Covers the
 * Netty and Jackson versions pinned in build.gradle.kts against hostile input as well as normal use.
 */
class WebSocketControllerNettyTest {

    private val events = Channel<String>(Channel.UNLIMITED)
    private val observer = object : PresserObserver {
        override suspend fun pressed(presser: Presser, press: PressKey) = events.send("pressed" + label(press))
        override suspend fun released(presser: Presser, press: PressKey) =
            events.send("released" + label(press) + if (presser.isPressing()) ", still pressing" else "")
        override suspend fun disconnected(presser: Presser) = events.send("disconnected")
        private fun label(press: PressKey) = press.pointerId?.let { " $it" }.orEmpty()
    }
    private val mapper = JacksonModule().objectMapper()
    private val presserFactory = mockk<PresserFactory> {
        every { createPresser(any(), any(), any()) } answers {
            Presser(firstArg(), observer, secondArg(), thirdArg(), "🐱", mapper, Dispatchers.IO)
        }
    }
    private val controller = WebSocketController(
        PresserManager(mockk { every { currentStats() } returns mockk(relaxed = true) }),
        presserFactory,
        mockk()
    )
    private val smuggledRequestHandled = AtomicBoolean(false)

    private val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
        install(io.ktor.server.websocket.WebSockets)
        install(Sessions) { cookie<ContactSessionPrincipal>(CONTACT_SESSION) }
        routing {
            with(controller) { webSocketRoute() }
            post("/echo") { call.respondText(call.receiveText()) }
            get("/smuggled") {
                smuggledRequestHandled.set(true)
                call.respondText("smuggled")
            }
        }
    }
    private val client = HttpClient(CIO) { install(WebSockets) }
    private var port = 0

    @BeforeEach
    fun start() {
        server.start(wait = false)
        port = runBlocking { server.resolvedConnectors().first().port }
    }

    @AfterEach
    fun stop() {
        client.close()
        server.stop(0, 1000)
    }

    private fun onSocket(block: suspend DefaultClientWebSocketSession.() -> Unit) = runBlocking {
        withTimeout(10_000) { client.webSocket(host = "127.0.0.1", port = port, path = "/socket", block = block) }
    }

    private suspend fun DefaultClientWebSocketSession.awaitClose(): CloseReason? {
        while (incoming.receiveCatching().isSuccess) { /* drain messages sent before the close */ }
        return closeReason.await()
    }

    @Test
    fun `press and release reach the observer and the client gets the initial messages`() = onSocket {
        val received = List(3) { (incoming.receive() as Frame.Text).readText() }
        assertThat(received.map { mapper.readTree(it)["type"].asText() })
            .containsExactly("CurrentCount", "Snapshot", "DailyStats")

        send("""{"type":"PressStateChanged","state":"PRESSING"}""")
        assertThat(events.receive()).isEqualTo("pressed")
        send("""{"type":"PressStateChanged","state":"RELEASED"}""")
        assertThat(events.receive()).isEqualTo("released")
    }

    @Test
    fun `two fingers from one client are two presses`() = onSocket {
        suspend fun sendAndAwait(state: String, pointerId: Int): String {
            send("""{"type":"PressStateChanged","state":"$state","pointerId":$pointerId}""")
            return events.receive()
        }
        assertThat(sendAndAwait("PRESSING", 1)).isEqualTo("pressed 1")
        assertThat(sendAndAwait("PRESSING", 2)).isEqualTo("pressed 2")
        assertThat(sendAndAwait("RELEASED", 1)).isEqualTo("released 1, still pressing")
        assertThat(sendAndAwait("RELEASED", 2)).isEqualTo("released 2")
    }

    @Test
    fun `client closing while pressing is reported once and the close is acknowledged`() = onSocket {
        send("""{"type":"PressStateChanged","state":"PRESSING"}""")
        assertThat(events.receive()).isEqualTo("pressed")

        close(CloseReason(CloseReason.Codes.NORMAL, "bye"))

        assertThat(events.receive()).isEqualTo("disconnected")
        assertThat(awaitClose()?.knownReason).isEqualTo(CloseReason.Codes.NORMAL)
        assertThat(withTimeoutOrNull(500) { events.receive() }).isNull()
    }

    @Test
    fun `client dropping the connection without a close frame is reported`() {
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().write(
                (
                    "GET /socket HTTP/1.1\r\nHost: localhost\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n"
                ).toByteArray()
            )
            assertThat(socket.getInputStream().read()).isEqualTo('H'.code)
        }
        runBlocking { withTimeout(10_000) { assertThat(events.receive()).isEqualTo("disconnected") } }
    }

    @Test
    fun `invalid JSON disconnects the client`() = onSocket {
        send("not json")
        assertThat(awaitClose()?.knownReason).isEqualTo(CloseReason.Codes.PROTOCOL_ERROR)
        assertThat(events.receive()).isEqualTo("disconnected")
    }

    @Test
    fun `valid JSON that is not a client message disconnects the client`() = onSocket {
        send("""{"type":"Unknown","padding":"${"x".repeat(500)}"}""")
        assertThat(awaitClose()?.knownReason).isEqualTo(CloseReason.Codes.PROTOCOL_ERROR)
        assertThat(events.receive()).isEqualTo("disconnected")
    }

    @Test
    fun `deeply nested JSON disconnects only the client that sent it`() {
        val depth = 100_000
        onSocket {
            send("""{"nested":${"[".repeat(depth)}${"]".repeat(depth)},"type":"PressStateChanged","state":"PRESSING"}""")
            assertThat(awaitClose()?.knownReason).isEqualTo(CloseReason.Codes.PROTOCOL_ERROR)
            assertThat(events.receive()).isEqualTo("disconnected")
        }
        onSocket {
            send("""{"type":"PressStateChanged","state":"PRESSING"}""")
            // the first client's disconnect is reported twice, so the second report can arrive late
            var event = events.receive()
            while (event == "disconnected") event = events.receive()
            assertThat(event).isEqualTo("pressed")
        }
    }

    private fun rawRequest(request: String): String = Socket("127.0.0.1", port).use { socket ->
        socket.soTimeout = 1500
        socket.getOutputStream().write(request.toByteArray())
        val response = ByteArrayOutputStream()
        try {
            socket.getInputStream().copyTo(response)
        } catch (_: SocketTimeoutException) {
            // keep-alive connection: the server has nothing more to send
        }
        response.toString()
    }

    @Test
    fun `valid chunked request with an extension is accepted`() {
        val response = rawRequest(
            "POST /echo HTTP/1.1\r\nHost: localhost\r\nTransfer-Encoding: chunked\r\n\r\n" +
                "5;name=\"value\"\r\nhello\r\n0\r\n\r\n"
        )
        assertThat(response).startsWith("HTTP/1.1 200")
        assertThat(response).contains("hello")
    }

    @Test
    fun `line break in a quoted chunk extension cannot smuggle a request (CVE-2026-33870)`() {
        rawRequest(
            "POST /echo HTTP/1.1\r\nHost: localhost\r\nTransfer-Encoding: chunked\r\n\r\n" +
                "1;a=\"\r\nX\r\n0\r\n\r\nGET /smuggled HTTP/1.1\r\nHost: localhost\r\n\r\n"
        )
        assertThat(smuggledRequestHandled.get()).isFalse()
    }
}
