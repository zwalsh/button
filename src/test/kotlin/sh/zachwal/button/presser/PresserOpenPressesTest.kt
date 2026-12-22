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

/** Covers how [Presser] matches releases to presses. */
class PresserOpenPressesTest {

    private data class Event(val kind: String, val press: PressKey?, val stillPressing: Boolean)

    /** Sends the messages on one connection, then disconnects. Returns everything the observer was told. */
    private fun run(vararg messages: Pair<String, Long?>): List<Event> {
        val events = mutableListOf<Event>()
        val observer = object : PresserObserver {
            override suspend fun pressed(presser: Presser, press: PressKey) {
                events += Event("pressed", press, presser.isPressing())
            }

            override suspend fun released(presser: Presser, press: PressKey) {
                events += Event("released", press, presser.isPressing())
            }

            override suspend fun disconnected(presser: Presser) {
                events += Event("disconnected", null, presser.isPressing())
            }
        }
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        messages.forEach { (state, pointerId) ->
            val pointer = pointerId?.let { ""","pointerId":$it""" }.orEmpty()
            incoming.trySend(Frame.Text("""{"type":"PressStateChanged","state":"$state"$pointer}"""))
        }
        incoming.close()
        val session = mockk<WebSocketServerSession>(relaxed = true)
        every { session.incoming } returns incoming
        val presser = Presser(session, observer, "host", null, "🐱", JacksonModule().objectMapper(), Dispatchers.IO)
        runBlocking { presser.watchChannels() }

        assertThat(events.last()).isEqualTo(Event("disconnected", null, false))
        return events.dropLast(1)
    }

    private fun down(pointerId: Long? = null) = "PRESSING" to pointerId
    private fun up(pointerId: Long? = null) = "RELEASED" to pointerId

    @Test
    fun `a release ends the press with the same pointerId, in either order`() {
        listOf(listOf(1L, 2L), listOf(2L, 1L)).forEach { (firstUp, secondUp) ->
            val events = run(down(1), down(2), up(firstUp), up(secondUp))
            val pressed = events.take(2).associate { it.press!!.pointerId to it.press }

            assertThat(events.drop(2)).containsExactly(
                Event("released", pressed[firstUp], true),
                Event("released", pressed[secondUp], false),
            ).inOrder()
        }
    }

    @Test
    fun `without a pointerId a release ends the newest press`() {
        val events = run(down(), down(), up(), up())
        val (first, second) = events.map { it.press }

        assertThat(events.drop(2)).containsExactly(
            Event("released", second, true),
            Event("released", first, false),
        ).inOrder()
    }

    @Test
    fun `releases with and without a pointerId don't end each other's presses`() {
        val events = run(down(), down(1), up(), up(1))
        val (without, with) = events.map { it.press }

        assertThat(events.drop(2)).containsExactly(
            Event("released", without, true),
            Event("released", with, false),
        ).inOrder()
    }

    @Test
    fun `a release with no matching press is ignored`() {
        assertThat(run(up(), up(1), down(1), up(2), up(1), up(1)).map { it.kind })
            .containsExactly("pressed", "released").inOrder()
    }

    @Test
    fun `a pointerId pressed twice ends its old press without the person stopping`() {
        val events = run(down(1), down(1), up(1))
        val (first, oldEnded, second, ended) = events

        assertThat(oldEnded).isEqualTo(Event("released", first.press, true))
        assertThat(second.kind).isEqualTo("pressed")
        assertThat(second.press).isNotSameInstanceAs(first.press)
        assertThat(ended).isEqualTo(Event("released", second.press, false))
    }

    @Test
    fun `presses over the limit end the oldest`() {
        val pointers = (1L..MAX_OPEN_PRESSES + 1)
        val events = run(*pointers.map { down(it) }.toTypedArray())

        assertThat(events.filter { it.kind == "released" }).containsExactly(Event("released", events.first().press, true))
        assertThat(events.filter { it.kind == "pressed" }).hasSize(MAX_OPEN_PRESSES + 1)
    }
}
