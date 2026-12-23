package sh.zachwal.button.presser

import com.fasterxml.jackson.databind.ObjectMapper
import com.google.inject.Inject
import com.google.inject.Singleton
import com.google.inject.name.Named
import io.ktor.server.websocket.WebSocketServerSession
import kotlinx.coroutines.CoroutineDispatcher
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.notify.ContactNotifier
import sh.zachwal.button.presshistory.DailyPressTimeService
import sh.zachwal.button.presshistory.DailyStatsService
import sh.zachwal.button.presshistory.PressHistoryObserver
import sh.zachwal.button.presshistory.PressLogger

/**
 * Factory for creating Presser instances, wiring them with the appropriate observers and dependencies.
 *
 * Ensures each Presser is connected to the global data flow (via PresserManager, PressHistoryObserver, etc).
 */
@Singleton
class PresserFactory @Inject constructor(
    private val presserManager: PresserManager,
    private val dailyStatsService: DailyStatsService,
    private val dailyPressTimeService: DailyPressTimeService,
    private val presserHistoryObserver: PressHistoryObserver,
    private val contactNotifier: ContactNotifier,
    private val pressLogger: PressLogger,
    @Named("presserDispatcher")
    private val presserDispatcher: CoroutineDispatcher,
    private val mapper: ObjectMapper,
    private val animalEmojiAssigner: AnimalEmojiAssigner,
) {

    fun createPresser(
        socketSession: WebSocketServerSession,
        remoteHost: String,
        contact: Contact?
    ): Presser {
        val observer = MultiPresserObserver(
            listOf(
                dailyStatsService,
                dailyPressTimeService,
                presserManager,
                presserHistoryObserver,
                contactNotifier,
                pressLogger,
            )
        )
        return Presser(
            socketSession = socketSession,
            observer = observer,
            remoteHost = remoteHost,
            contact = contact,
            name = contact?.name ?: animalEmojiAssigner.next(),
            objectMapper = mapper,
            dispatcher = presserDispatcher,
        )
    }
}
