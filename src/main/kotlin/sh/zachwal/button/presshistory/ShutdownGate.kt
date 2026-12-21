package sh.zachwal.button.presshistory

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Lets callers submit work until [close] is called, and nothing after.
 *
 * Blocks passed to [runIfOpen] run concurrently under the read lock of a [ReentrantReadWriteLock]. That lock is
 * owned by a thread, so a block must never suspend: a coroutine that resumed on another thread would fail to
 * unlock. The block parameter is deliberately non-inline and non-suspend so the compiler rejects suspend calls in
 * it. Launching a coroutine from the block is fine, since the coroutine runs outside the lock. Keep blocks short
 * and non-blocking too, because [close] waits for them.
 */
internal class ShutdownGate {
    private val lock = ReentrantReadWriteLock()
    private var closed = false

    /** Runs [block] and returns true, or returns false without running it if the gate is closed. */
    fun runIfOpen(block: () -> Unit): Boolean = lock.read {
        if (closed) {
            return false
        }
        block()
        true
    }

    /** Waits for running blocks to finish and closes the gate: later calls to [runIfOpen] return false. */
    fun close() {
        lock.write { closed = true }
    }
}
