package sh.zachwal.button.presshistory

import com.google.common.util.concurrent.ThreadFactoryBuilder
import com.google.inject.Inject
import com.google.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.presser.Presser
import sh.zachwal.button.presser.PresserObserver
import java.time.Instant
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

    override suspend fun pressed(presser: Presser) {
        // captured here, not by the insert, so a slow insert can't put the press after its release
        val pressedAt = Instant.now()
        // Create the press in the background - don't block the caller
        presser.openPress = scope.async {
            try {
                pressDAO.createPressAtTime(presser.remoteHost, presser.contact?.id, pressedAt).id
            } catch (e: Exception) {
                logger.error("Failed to create press for ${presser.remoteHost}", e)
                throw e
            }
        }
    }

    override suspend fun released(presser: Presser) {
        closeOpenPress(presser)
    }

    override suspend fun disconnected(presser: Presser) {
        closeOpenPress(presser)
    }

    private fun closeOpenPress(presser: Presser) {
        val releasedAt = Instant.now()
        val insert = presser.openPress ?: return
        // so release + disconnect only closes it once
        presser.openPress = null
        scope.launch {
            val id = try {
                insert.await()
            } catch (e: Exception) {
                return@launch // already logged
            }
            if (!pressDAO.markReleased(id, releasedAt)) {
                logger.warn("Press $id was already released or doesn't exist")
            }
        }
    }
}
