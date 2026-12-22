package sh.zachwal.button.presser

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.ktor.server.websocket.WebSocketServerSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.CloseReason.Codes
import io.ktor.websocket.CloseReason.Codes.PROTOCOL_ERROR
import io.ktor.websocket.Frame
import io.ktor.websocket.Frame.Text
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.ktorutils.remote
import sh.zachwal.button.presser.protocol.client.ClientMessage
import sh.zachwal.button.presser.protocol.client.PressState
import sh.zachwal.button.presser.protocol.client.PressStateChanged
import sh.zachwal.button.presser.protocol.server.CurrentCount
import sh.zachwal.button.presser.protocol.server.DailyStats
import sh.zachwal.button.presser.protocol.server.PersonPressing
import sh.zachwal.button.presser.protocol.server.PersonReleased
import sh.zachwal.button.presser.protocol.server.ServerMessage
import sh.zachwal.button.presser.protocol.server.Snapshot

/**
 * Handles a single WebSocket client connection, managing incoming and outgoing messages for a button presser.
 *
 * Receives state changes from the client, notifies observers (such as PresserManager), and sends updates (like
 * CurrentCount and PersonPressing) to the client. Each Presser is associated with a contact (if authenticated) and
 * participates in the global pressers data flow via its observer.
 */
class Presser constructor(
    private val socketSession: WebSocketServerSession,
    private val observer: PresserObserver,
    val remoteHost: String,
    val contact: Contact?,
    private val name: String,
    private val objectMapper: ObjectMapper,
    dispatcher: CoroutineDispatcher
) {

    private val logger = LoggerFactory.getLogger(Presser::class.java)

    // uses three coroutines: one to accept incoming & one to send from each outgoing channel
    private val scope = CoroutineScope(dispatcher)

    // high-volume messages where we drop new arrivals if the buffer fills
    private val dropLatestChannel = Channel<ServerMessage>(10, onBufferOverflow = BufferOverflow.DROP_LATEST)

    // state snapshot messages where we only need the latest; capacity 2 so Snapshot and DailyStats can coexist
    private val dropOldestChannel = Channel<ServerMessage>(2, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // Every press that hasn't ended, oldest first. Only the incoming coroutine touches this until it finishes.
    private val openPresses = mutableListOf<PressKey>()

    /** Whether any finger is still down. Observers can call this while they are being notified. */
    fun isPressing(): Boolean = openPresses.isNotEmpty()

    suspend fun watchChannels() {
        val incoming = scope.launch {
            // handle incoming
            for (frame in socketSession.incoming) {
                handleIncomingFrame(frame)
            }
        }
        scope.launch {
            for (message in dropLatestChannel) {
                sendServerMessage(message)
            }
        }
        scope.launch {
            for (message in dropOldestChannel) {
                sendServerMessage(message)
            }
        }
        // The incoming loop ends when the client closes or drops. The outgoing loops never end on their own, so stop them;
        // otherwise the socket never finishes closing and a client that left mid-press still counts as pressing.
        incoming.join()
        scope.cancel()
        disconnected()
    }

    private suspend fun disconnected() {
        openPresses.clear()
        observer.disconnected(this)
    }

    private suspend fun sendServerMessage(message: ServerMessage) {
        val text = objectMapper.writeValueAsString(message)
        socketSession.send(Text(text))
    }

    private suspend fun handleIncomingFrame(frame: Frame) {
        when (frame) {
            is Text -> handleIncomingText(frame)
            else -> {
                logger.info("Got unexpected frame: {}, disconnecting.", frame)
                disconnected()
                socketSession.close(CloseReason(Codes.PROTOCOL_ERROR, "Invalid frame type"))
            }
        }
    }

    private suspend fun handleIncomingText(frame: Text) {
        val text = frame.readText()
        val message = try {
            objectMapper.readValue<ClientMessage>(text)
        } catch (e: JsonProcessingException) {
            logger.error("Client sent unparseable message, disconnecting.", e)
            disconnected()
            // don't echo the client's text: a close reason is limited to 123 bytes
            socketSession.close(CloseReason(PROTOCOL_ERROR, "Invalid message"))
            scope.cancel("Client sent unparseable message, disconnecting.", e)
            return
        }

        when (message) {
            is PressStateChanged -> handlePressStateChanged(message)
        }
    }

    private suspend fun handlePressStateChanged(pressStateChanged: PressStateChanged) {
        when (pressStateChanged.state) {
            PressState.PRESSING -> startPress(PressKey(pressStateChanged.pointerId))
            PressState.RELEASED -> endPress(pressStateChanged.pointerId)
        }
    }

    private suspend fun startPress(press: PressKey) {
        val replaced = when {
            press.pointerId != null && openPresses.any { it.pointerId == press.pointerId } -> {
                logger.warn("Pointer ${press.pointerId} from $remoteHost pressed again without a release, closing its old press")
                openPresses.first { it.pointerId == press.pointerId }
            }
            openPresses.size >= MAX_OPEN_PRESSES -> {
                logger.warn("$remoteHost has ${openPresses.size} open presses, closing the oldest")
                openPresses.first()
            }
            else -> null
        }
        // Add the new press before ending the old one, so the person never stops pressing in between
        openPresses.add(press)
        if (replaced != null) {
            openPresses.remove(replaced)
            observer.released(this, replaced)
        }
        observer.pressed(this, press)
    }

    private suspend fun endPress(pointerId: Long?) {
        // Without a pointerId there is no telling which finger lifted, so end the newest such press
        val press = openPresses.lastOrNull { it.pointerId == pointerId }
        if (press == null) {
            // Normal when a finger was held through a reconnect: its press ended with the old connection
            logger.debug("Ignoring release from $remoteHost with no open press")
            return
        }
        openPresses.remove(press)
        observer.released(this, press)
    }

    suspend fun updatePressingCount(count: Int) {
        dropLatestChannel.send(CurrentCount(count = count))
    }

    suspend fun notifyPersonPressing(name: String) {
        dropLatestChannel.send(PersonPressing(displayName = name))
    }

    suspend fun notifyPersonReleased(name: String) {
        dropLatestChannel.send(PersonReleased(displayName = name))
    }

    suspend fun sendSnapshot(snapshot: Snapshot) {
        dropOldestChannel.send(snapshot)
    }

    suspend fun sendDailyStats(stats: DailyStats) {
        dropOldestChannel.send(stats)
    }

    fun name(): String = name

    fun remote(): String = socketSession.call.request.remote()

    companion object {
        // More than anyone has fingers; stops a misbehaving client from growing memory
        internal const val MAX_OPEN_PRESSES = 20
    }
}
