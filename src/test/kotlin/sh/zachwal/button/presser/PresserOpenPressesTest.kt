package sh.zachwal.button.presser

import com.google.common.truth.Truth.assertThat
import io.ktor.server.websocket.WebSocketServerSession
import io.ktor.websocket.Frame
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import sh.zachwal.button.guice.JacksonModule
import sh.zachwal.button.presser.Presser.Companion.MAX_OPEN_PRESSES

/**
 * Covers how [Presser] matches releases to presses. Each test sends messages from one client and checks what the
 * observer is told. Presses are numbered in the order they started, so "#1 released" is the end of the first press.
 */
class PresserOpenPressesTest {

    @Test
    fun `first finger down is first up`() {
        assertThat(eventsFor(down(id = 7), down(id = 8), up(id = 7), up(id = 8))).containsExactly(
            "#1 pressed",
            "#2 pressed",
            "#1 released, still pressing",
            "#2 released",
            "disconnected",
        ).inOrder()
    }

    @Test
    fun `first finger down is last up`() {
        assertThat(eventsFor(down(id = 7), down(id = 8), up(id = 8), up(id = 7))).containsExactly(
            "#1 pressed",
            "#2 pressed",
            "#2 released, still pressing",
            "#1 released",
            "disconnected",
        ).inOrder()
    }

    @Test
    fun `without a pointerId, a release ends the newest press`() {
        assertThat(eventsFor(down(), down(), up(), up())).containsExactly(
            "#1 pressed",
            "#2 pressed",
            "#2 released, still pressing",
            "#1 released",
            "disconnected",
        ).inOrder()
    }

    @Test
    fun `a release without a pointerId doesn't end a press that has one`() {
        assertThat(eventsFor(down(), down(id = 7), up(), up(id = 7))).containsExactly(
            "#1 pressed",
            "#2 pressed",
            "#1 released, still pressing",
            "#2 released",
            "disconnected",
        ).inOrder()
    }

    @Test
    fun `a release with no matching press is ignored`() {
        assertThat(eventsFor(up(), up(id = 7), down(id = 7), up(id = 8))).containsExactly(
            "#1 pressed",
            "disconnected",
        ).inOrder()
    }

    @Test
    fun `a pointerId pressed twice ends its old press, and the person never stops pressing`() {
        assertThat(eventsFor(down(id = 7), down(id = 7), up(id = 7))).containsExactly(
            "#1 pressed",
            "#1 released, still pressing",
            "#2 pressed",
            "#2 released",
            "disconnected",
        ).inOrder()
    }

    @Test
    fun `one press over the limit ends the oldest`() {
        val downs = List(MAX_OPEN_PRESSES + 1) { down(id = it) }

        val events = eventsFor(*downs.toTypedArray())

        assertThat(events.filter { "released" in it }).containsExactly("#1 released, still pressing")
    }

    private fun down(id: Int? = null) = message("PRESSING", id)

    private fun up(id: Int? = null) = message("RELEASED", id)

    private fun message(state: String, id: Int?): String {
        val pointerId = if (id == null) "" else ""","pointerId":$id"""
        return """{"type":"PressStateChanged","state":"$state"$pointerId}"""
    }

    /** Sends [messages] on one connection, then disconnects. */
    private fun eventsFor(vararg messages: String): List<String> {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        messages.forEach { incoming.trySend(Frame.Text(it)) }
        incoming.close()
        val session = mockk<WebSocketServerSession>(relaxed = true)
        every { session.incoming } returns incoming

        val observer = RecordingObserver()
        val presser = Presser(session, observer, "host", null, "🐱", JacksonModule().objectMapper(), Dispatchers.IO)
        runBlocking { presser.watchChannels() }
        return observer.events
    }

    private class RecordingObserver : PresserObserver {
        val events = mutableListOf<String>()
        private val presses = mutableListOf<PressKey>()

        override suspend fun pressed(presser: Presser, press: PressKey) {
            presses += press
            events += "#${presses.size} pressed"
        }

        override suspend fun released(presser: Presser, press: PressKey) {
            val number = presses.indexOf(press) + 1
            events += "#$number released" + if (presser.isPressing()) ", still pressing" else ""
        }

        override suspend fun disconnected(presser: Presser) {
            events += "disconnected" + if (presser.isPressing()) ", still pressing" else ""
        }
    }
}
