package sh.zachwal.button.presshistory

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.concurrent.thread

internal class ShutdownGateTest {

    private val gate = ShutdownGate()

    @Test
    fun `runs blocks while open`() {
        var ran = false

        val result = gate.runIfOpen { ran = true }

        assertThat(result).isTrue()
        assertThat(ran).isTrue()
    }

    @Test
    fun `does not run blocks after close`() {
        gate.close()
        var ran = false

        val result = gate.runIfOpen { ran = true }

        assertThat(result).isFalse()
        assertThat(ran).isFalse()
    }

    @Test
    fun `close waits for a running block`() {
        val blockStarted = CountDownLatch(1)
        val finishBlock = CountDownLatch(1)
        var blockFinished = false
        val runner = thread {
            gate.runIfOpen {
                blockStarted.countDown()
                finishBlock.await(1, SECONDS)
                blockFinished = true
            }
        }
        blockStarted.await(1, SECONDS)

        val closer = thread { gate.close() }
        Thread.sleep(50)
        assertThat(closer.isAlive).isTrue()
        finishBlock.countDown()
        closer.join(1000)
        runner.join(1000)

        assertThat(closer.isAlive).isFalse()
        assertThat(blockFinished).isTrue()
    }

    @Test
    fun `blocks run concurrently`() {
        val bothInside = CountDownLatch(2)
        var sawOther = false
        val other = thread {
            gate.runIfOpen {
                bothInside.countDown()
                bothInside.await(1, SECONDS)
            }
        }

        gate.runIfOpen {
            bothInside.countDown()
            sawOther = bothInside.await(1, SECONDS)
        }
        other.join(1000)

        assertThat(sawOther).isTrue()
    }
}
