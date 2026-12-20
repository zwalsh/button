package sh.zachwal.button.presshistory

import com.google.common.util.concurrent.ThreadFactoryBuilder
import com.google.inject.Inject
import com.google.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.presser.Presser
import sh.zachwal.button.presser.PresserObserver
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread

@Singleton
class PressHistoryObserver @Inject constructor(
    private val pressDAO: PressDAO
) : PresserObserver {

    private val logger = LoggerFactory.getLogger(PressHistoryObserver::class.java)

    private val threadPool = Executors.newFixedThreadPool(
        2,
        ThreadFactoryBuilder()
            .setNameFormat("press-history-thread-%d")
            .build()
    )

    init {
        Runtime.getRuntime().addShutdownHook(
            thread(start = false) {
                threadPool.shutdownNow()
            }
        )
    }

    // run with supervisor to prevent one failure from blocking future attempts
    private val scope = CoroutineScope(threadPool.asCoroutineDispatcher() + SupervisorJob())

    // Id of the press each presser is holding; completes when the press's background insert returns
    private val openPressIds = ConcurrentHashMap<Presser, Deferred<Int>>()

    override suspend fun pressed(presser: Presser) {
        // Press & release times are server-controlled rather than db-controlled because the writes happen async
        // via a queue in order to not block the caller.
        // This time is as close as possible to when the user actually pressed.
        val pressedAt = Instant.now()
        val id = scope.async {
            try {
                pressDAO.createPressAtTime(presser.remoteHost, presser.contact?.id, pressedAt).id
            } catch (e: Exception) {
                logger.error("Failed to create press for ${presser.remoteHost}", e)
                throw e
            }
        }
        openPressIds[presser] = id
    }

    override suspend fun released(presser: Presser) {
        closeOpenPress(presser)
    }

    override suspend fun disconnected(presser: Presser) {
        closeOpenPress(presser)
    }

    private fun closeOpenPress(presser: Presser) {
        val releasedAt = Instant.now()
        val pendingId = openPressIds.remove(presser) ?: return
        scope.launch {
            val id = try {
                pendingId.await()
            } catch (_: Exception) {
                return@launch
            }
            if (!pressDAO.markReleased(id, releasedAt)) {
                logger.warn("Press $id was already released or doesn't exist")
            }
        }
    }
}
