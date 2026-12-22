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
import sh.zachwal.button.presser.PresserOpenPressesTest.Event.Pressed
import sh.zachwal.button.presser.PresserOpenPressesTest.Event.Released
import sh.zachwal.button.presser.protocol.client.PressState.PRESSING
import sh.zachwal.button.presser.protocol.client.PressState.RELEASED
import sh.zachwal.button.presser.protocol.client.PressStateChanged

private const val LEFT_THUMB = 7L
private const val RIGHT_THUMB = 8L

/** Covers how [Presser] matches releases to presses: which messages arrive, and what the observer is told. */
class PresserOpenPressesTest {

    /** What the observer is told. Presses are numbered in the order they started. */
    private sealed interface Event {
        data class Pressed(val press: Int) : Event
        data class Released(val press: Int, val stillPressing: Boolean) : Event
    }

    private val mapper = JacksonModule().objectMapper()
    private val incoming = Channel<Frame>(Channel.UNLIMITED)
    private val session = mockk<WebSocketServerSession>(relaxed = true) {
        every { incoming } returns this@PresserOpenPressesTest.incoming
    }
    private val observer = RecordingObserver()
    private val presser = Presser(session, observer, "host", null, "🐱", mapper, Dispatchers.IO)

    @Test
    fun `first thumb down is first up`() {
        receive(
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(PRESSING, RIGHT_THUMB),
            PressStateChanged(RELEASED, LEFT_THUMB),
            PressStateChanged(RELEASED, RIGHT_THUMB),
        )

        assertThat(observer.events).containsExactly(
            Pressed(1),
            Pressed(2),
            Released(1, stillPressing = true),
            Released(2, stillPressing = false),
        ).inOrder()
    }

    @Test
    fun `first thumb down is last up`() {
        receive(
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(PRESSING, RIGHT_THUMB),
            PressStateChanged(RELEASED, RIGHT_THUMB),
            PressStateChanged(RELEASED, LEFT_THUMB),
        )

        assertThat(observer.events).containsExactly(
            Pressed(1),
            Pressed(2),
            Released(2, stillPressing = true),
            Released(1, stillPressing = false),
        ).inOrder()
    }

    @Test
    fun `without a pointerId, a release ends the newest press`() {
        receive(
            PressStateChanged(PRESSING),
            PressStateChanged(PRESSING),
            PressStateChanged(RELEASED),
            PressStateChanged(RELEASED),
        )

        assertThat(observer.events).containsExactly(
            Pressed(1),
            Pressed(2),
            Released(2, stillPressing = true),
            Released(1, stillPressing = false),
        ).inOrder()
    }

    @Test
    fun `a release without a pointerId doesn't end a press that has one`() {
        receive(
            PressStateChanged(PRESSING),
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(RELEASED),
            PressStateChanged(RELEASED, LEFT_THUMB),
        )

        assertThat(observer.events).containsExactly(
            Pressed(1),
            Pressed(2),
            Released(1, stillPressing = true),
            Released(2, stillPressing = false),
        ).inOrder()
    }

    @Test
    fun `a release with no matching press is ignored`() {
        receive(
            PressStateChanged(RELEASED),
            PressStateChanged(RELEASED, LEFT_THUMB),
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(RELEASED, RIGHT_THUMB),
        )

        assertThat(observer.events).containsExactly(Pressed(1))
    }

    @Test
    fun `a pointerId pressed twice ends its old press, and the person never stops pressing`() {
        receive(
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(RELEASED, LEFT_THUMB),
        )

        assertThat(observer.events).containsExactly(
            Pressed(1),
            Released(1, stillPressing = true),
            Pressed(2),
            Released(2, stillPressing = false),
        ).inOrder()
    }

    @Test
    fun `one press over the limit ends the oldest`() {
        val presses = List(MAX_OPEN_PRESSES + 1) { PressStateChanged(PRESSING, pointerId = it.toLong()) }

        receive(*presses.toTypedArray())

        assertThat(observer.events.filterIsInstance<Released>()).containsExactly(Released(1, stillPressing = true))
    }

    @Test
    fun `disconnecting mid-press ends every press`() {
        receive(
            PressStateChanged(PRESSING, LEFT_THUMB),
            PressStateChanged(PRESSING, RIGHT_THUMB),
        )

        assertThat(presser.isPressing()).isFalse()
    }

    /** Delivers [messages] from the client, which then disconnects. */
    private fun receive(vararg messages: PressStateChanged) {
        messages.forEach { incoming.trySend(Frame.Text(mapper.writeValueAsString(it))) }
        incoming.close()
        runBlocking { presser.watchChannels() }
    }

    private class RecordingObserver : PresserObserver {
        val events = mutableListOf<Event>()
        private val presses = mutableListOf<PressKey>()

        override suspend fun pressed(presser: Presser, press: PressKey) {
            presses += press
            events += Pressed(presses.size)
        }

        override suspend fun released(presser: Presser, press: PressKey) {
            events += Released(presses.indexOf(press) + 1, presser.isPressing())
        }

        override suspend fun disconnected(presser: Presser) {}
    }
}
