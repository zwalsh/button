package sh.zachwal.button.presshistory

import com.google.common.util.concurrent.ThreadFactoryBuilder
import com.google.inject.Inject
import com.google.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.jdbi.Press
import sh.zachwal.button.presser.Presser
import sh.zachwal.button.presser.PresserObserver
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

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

    // run with supervisor to prevent one failure from blocking future attempts
    private val job = SupervisorJob()
    private val scope = CoroutineScope(threadPool.asCoroutineDispatcher() + job)

    private val openPresses = ConcurrentHashMap<Presser, Deferred<Press>>()

    // Work is submitted to the pool only through the gate, so nothing is submitted after shutDown closes it
    private val gate = ShutdownGate()

    init {
        Runtime.getRuntime().addShutdownHook(
            thread(start = false) {
                shutDown(SHUTDOWN_TIMEOUT)
            }
        )
    }

    override suspend fun pressed(presser: Presser) {
        // Press & release times are server-controlled rather than db-controlled because the writes happen async
        // via a queue in order to not block the caller.
        // This time is as close as possible to when the user actually pressed.
        val pressedAt = Instant.now()
        val recorded = gate.runIfOpen {
            val newPress = scope.async {
                try {
                    pressDAO.createPressAtTime(presser.remoteHost, presser.contact?.id, pressedAt)
                } catch (e: Exception) {
                    logger.error("Failed to create press for ${presser.remoteHost}", e)
                    throw e
                }
            }
            // A presser holds one open press, so a second finger replaces the first finger's press. Close the old
            // press now, or it would never get a release time.
            openPresses.put(presser, newPress)?.let { replaced -> closeOnceInserted(replaced, pressedAt) }
        }
        if (!recorded) {
            logger.info("Shutting down, not recording press from ${presser.remoteHost} at $pressedAt")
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
        gate.runIfOpen {
            val pendingPress = openPresses.remove(presser) ?: return@runIfOpen
            closeOnceInserted(pendingPress, releasedAt)
        }
    }

    /** Waits for the insert off the caller's thread, then closes the press. Call only inside [gate]. */
    private fun closeOnceInserted(pendingPress: Deferred<Press>, releasedAt: Instant) {
        scope.launch {
            val press = try {
                pendingPress.await()
            } catch (_: Exception) {
                return@launch
            }
            if (!pressDAO.markReleased(press.id, releasedAt)) {
                logger.warn("Press ${press.id} was already released or doesn't exist")
            }
        }
    }

    /**
     * Closes every open press at the shutdown time, then stops the thread pool. Waits at most [timeout] for
     * in-flight inserts and releases.
     */
    internal fun shutDown(timeout: Duration) {
        val startNanos = System.nanoTime()
        logger.info("Shutdown started: closing open presses")
        gate.close()
        val shutdownAt = Instant.now()
        val presses = openPresses.toMap()
        openPresses.clear()
        logger.info("Closing ${presses.size} open presses at $shutdownAt")

        val finished = runBlocking {
            withTimeoutOrNull(timeout) { job.children.toList().joinAll() } != null
        }
        if (!finished) {
            logger.warn("Timed out after $timeout waiting for in-flight inserts and releases")
        }
        presses.forEach { (presser, pendingPress) -> closeAtShutdown(presser, pendingPress, shutdownAt) }

        threadPool.shutdownNow()
        logger.info("Shutdown finished in ${(System.nanoTime() - startNanos) / 1_000_000}ms")
    }

    private fun closeAtShutdown(presser: Presser, pendingPress: Deferred<Press>, shutdownAt: Instant) {
        val who = "contact id ${presser.contact?.id}, remote ${presser.remoteHost}"
        if (!pendingPress.isCompleted) {
            logger.warn("Can't close press: insert hasn't returned an id ($who)")
            return
        }
        val press = try {
            runBlocking { pendingPress.await() }
        } catch (_: Exception) {
            logger.warn("Can't close press: insert failed ($who)")
            return
        }
        val details = "press ${press.id} ($who, pressed at ${press.time})"
        try {
            val closed = pressDAO.markReleased(press.id, shutdownAt)
            logger.info("Shutdown closed $details: closed=$closed")
        } catch (e: Exception) {
            logger.error("Shutdown failed to close $details", e)
        }
    }

    companion object {
        private val SHUTDOWN_TIMEOUT = 5.seconds
    }
}
