package sh.zachwal.button.presser

import com.fasterxml.jackson.core.JsonParseException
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
import kotlinx.coroutines.Deferred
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

    // Id of the press this presser is holding; completes when the press's background insert returns
    @Volatile
    private var openPressId: Deferred<Int>? = null

    // uses two coroutines, one to accept incoming & one to send outgoing
    private val scope = CoroutineScope(dispatcher)

    // high-volume messages where we drop new arrivals if the buffer fills
    private val dropLatestChannel = Channel<ServerMessage>(10, onBufferOverflow = BufferOverflow.DROP_LATEST)

    // state snapshot messages where we only need the latest; capacity 2 so Snapshot and DailyStats can coexist
    private val dropOldestChannel = Channel<ServerMessage>(2, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    suspend fun watchChannels() {
        val incoming = scope.launch {
            // handle incoming
            for (frame in socketSession.incoming) {
                handleIncomingFrame(frame)
            }
        }
        val outgoingDropLatest = scope.launch {
            for (message in dropLatestChannel) {
                sendServerMessage(message)
            }
        }
        val outgoingDropOldest = scope.launch {
            for (message in dropOldestChannel) {
                sendServerMessage(message)
            }
        }
        incoming.join()
        outgoingDropLatest.join()
        outgoingDropOldest.join()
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
                observer.disconnected(this@Presser)
                socketSession.close(CloseReason(Codes.PROTOCOL_ERROR, "Invalid frame type"))
            }
        }
    }

    private suspend fun handleIncomingText(frame: Text) {
        val text = frame.readText()
        val message = try {
            objectMapper.readValue<ClientMessage>(text)
        } catch (e: JsonParseException) {
            logger.error("Client sent unparseable message, disconnecting.", e)
            observer.disconnected(this)
            socketSession.close(CloseReason(PROTOCOL_ERROR, "Invalid text $text"))
            scope.cancel("Client sent unparseable message, disconnecting.", e)
            return
        }

        when (message) {
            is PressStateChanged -> handlePressStateChanged(message)
        }
    }

    private suspend fun handlePressStateChanged(pressStateChanged: PressStateChanged) {
        when (pressStateChanged.state) {
            PressState.PRESSING -> observer.pressed(this)
            PressState.RELEASED -> observer.released(this)
        }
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

    /**
     * Records the press this presser just started. [id] completes with the press id when its insert returns.
     */
    fun trackOpenPress(id: Deferred<Int>) {
        openPressId = id
    }

    /**
     * Takes the open press, clearing it so it is only closed once. Returns null if there is no open press.
     */
    fun takeOpenPressId(): Deferred<Int>? {
        val id = openPressId
        openPressId = null
        return id
    }

    fun name(): String = name

    fun remote(): String = socketSession.call.request.remote()
}
