package sh.zachwal.button.presshistory

import com.fasterxml.jackson.databind.ObjectMapper
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.db.jdbi.Press
import sh.zachwal.button.db.jdbi.contact
import sh.zachwal.button.presser.Presser
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class PressHistoryObserverTest {

    private val pressDAO = mockk<PressDAO>()
    private val observer = PressHistoryObserver(pressDAO)

    private fun presser(remoteHost: String = "127.0.0.1", contact: Contact? = null) = Presser(
        socketSession = mockk(relaxed = true),
        observer = observer,
        remoteHost = remoteHost,
        contact = contact,
        name = "presser",
        objectMapper = ObjectMapper(),
        dispatcher = Dispatchers.IO,
    )

    @Test
    @Disabled // flaky
    fun `creates press with service in background`() {
        val presser = presser(remoteHost = "127.0.0.1")
        val latch = CountDownLatch(1)
        var succeeded = false
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            // createPressAtTime blocks until the latch counts down, or for 100ms
            succeeded = latch.await(1000, MILLISECONDS)
            Press(1, Instant.now(), firstArg(), secondArg())
        }

        runBlocking {
            observer.pressed(presser)
        }
        latch.countDown()

        verify(timeout = 1000) {
            pressDAO.createPressAtTime(any(), any(), any())
        }
        assertTrue(succeeded)
    }

    @Test
    fun `uses the remote host of the presser as the ip`() {
        val remoteHost = "192.168.0.1"
        val presser = presser(remoteHost = remoteHost)
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(1, Instant.now(), "", 1)

        runBlocking {
            observer.pressed(presser)
        }

        verify(timeout = 100) {
            pressDAO.createPressAtTime(remoteHost, null, any())
        }
    }

    @Test
    fun `uses the contact id of the presser on the press`() {
        val remoteHost = "192.168.0.1"
        val presser = presser(remoteHost = remoteHost, contact = contact(id = 10))
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(1, Instant.now(), "", 1)

        runBlocking {
            observer.pressed(presser)
        }

        verify(timeout = 100) {
            pressDAO.createPressAtTime(remoteHost, 10, any())
        }
    }

    @Test
    fun `one failed create will not prevent others`() {
        val remoteHost = "192.168.0.1"
        val presser = presser(remoteHost = remoteHost)
        every { pressDAO.createPressAtTime(any(), any(), any()) } throws
            Exception("Oops!") andThen
            Press(1, Instant.now(), "", 1)

        runBlocking {
            // first will fail
            observer.pressed(presser)
            // second should succeed
            observer.pressed(presser)
            // third should succeed
            observer.pressed(presser)
        }

        verify(timeout = 100, exactly = 3) {
            pressDAO.createPressAtTime(remoteHost, null, any())
        }
    }

    @Test
    fun `release marks the press released`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(42, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        val before = Instant.now()
        runBlocking { observer.released(presser) }
        val after = Instant.now()

        verify(timeout = 1000) {
            pressDAO.markReleased(42, match { !it.isBefore(before) && !it.isAfter(after) })
        }
    }

    @Test
    fun `disconnect marks the press released`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(42, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        runBlocking { observer.disconnected(presser) }

        verify(timeout = 1000) { pressDAO.markReleased(42, any()) }
    }

    @Test
    fun `release followed by disconnect closes the press once`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(42, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        runBlocking {
            observer.released(presser)
            observer.disconnected(presser)
        }

        verify(timeout = 1000, exactly = 1) { pressDAO.markReleased(42, any()) }
        Thread.sleep(100)
        verify(exactly = 1) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `each press is closed with its own id`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns
            Press(1, Instant.now(), "", null) andThen
            Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        runBlocking { observer.released(presser) }
        runBlocking { observer.pressed(presser) }
        runBlocking { observer.released(presser) }

        verify(timeout = 1000) {
            pressDAO.markReleased(1, any())
            pressDAO.markReleased(2, any())
        }
    }

    @Test
    fun `disconnect without a press does nothing`() {
        val presser = presser()

        runBlocking { observer.disconnected(presser) }

        Thread.sleep(100)
        verify(exactly = 0) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `release before the insert returns is applied once the insert returns`() {
        val presser = presser()
        val insertStarted = CountDownLatch(1)
        val finishInsert = CountDownLatch(1)
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            insertStarted.countDown()
            finishInsert.await(1000, MILLISECONDS)
            Press(42, Instant.now(), "", null)
        }
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        assertTrue(insertStarted.await(1000, MILLISECONDS))
        val before = Instant.now()
        runBlocking { observer.released(presser) }
        val after = Instant.now()
        Thread.sleep(100)
        verify(exactly = 0) { pressDAO.markReleased(any(), any()) }

        finishInsert.countDown()

        // uses the time of the release, not the time the insert returned
        verify(timeout = 1000) {
            pressDAO.markReleased(42, match { !it.isBefore(before) && !it.isAfter(after) })
        }
    }

    @Test
    fun `a late insert is not closed by a later disconnect`() {
        val presser = presser()
        val finishFirstInsert = CountDownLatch(1)
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            finishFirstInsert.await(1000, MILLISECONDS)
            Press(1, Instant.now(), "", null)
        } andThen Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking {
            observer.pressed(presser)
            observer.released(presser)
        }
        finishFirstInsert.countDown()
        verify(timeout = 1000) { pressDAO.markReleased(1, any()) }

        runBlocking { observer.disconnected(presser) }

        Thread.sleep(100)
        verify(exactly = 1) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `a failed insert is not closed and does not block later presses`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } throws
            Exception("Oops!") andThen
            Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking {
            observer.pressed(presser)
            observer.released(presser)
            observer.pressed(presser)
        }
        runBlocking { observer.released(presser) }

        verify(timeout = 1000) { pressDAO.markReleased(2, any()) }
        Thread.sleep(100)
        verify(exactly = 1) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `a second press is recorded and closed when the press it replaces failed to insert`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } throws
            Exception("Oops!") andThen
            Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        // let the first insert fail before the second press replaces it
        verify(timeout = 1000, exactly = 1) { pressDAO.createPressAtTime(any(), any(), any()) }
        runBlocking {
            observer.pressed(presser)
            observer.released(presser)
        }

        verify(timeout = 1000) { pressDAO.markReleased(2, any()) }
        Thread.sleep(100)
        verify(exactly = 1) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `a press right after a release does not get the release`() {
        val presser = presser()
        val firstInsertStarted = CountDownLatch(1)
        val finishFirstInsert = CountDownLatch(1)
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            firstInsertStarted.countDown()
            finishFirstInsert.await(1000, MILLISECONDS)
            Press(1, Instant.now(), "", null)
        } andThen Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        // inserts run on two threads, so without this the second press could get the first press's id
        assertTrue(firstInsertStarted.await(1000, MILLISECONDS))
        runBlocking {
            observer.released(presser)
            observer.pressed(presser)
        }
        finishFirstInsert.countDown()

        verify(timeout = 1000) { pressDAO.markReleased(1, any()) }
        Thread.sleep(100)
        verify(exactly = 0) { pressDAO.markReleased(2, any()) }
    }

    @Test
    fun `shutdown closes an open press at the shutdown time`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(42, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        val before = Instant.now()
        observer.shutDown(1.seconds)
        val after = Instant.now()

        verify(exactly = 1) {
            pressDAO.markReleased(42, match { !it.isBefore(before) && !it.isAfter(after) })
        }
    }

    @Test
    fun `shutdown does not close a press that was already released`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(42, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking {
            observer.pressed(presser)
            observer.released(presser)
        }
        observer.shutDown(1.seconds)

        verify(exactly = 1) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `shutdown finishes a release that is still waiting on its insert`() {
        val presser = presser()
        val finishInsert = CountDownLatch(1)
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            finishInsert.await(1000, MILLISECONDS)
            Press(42, Instant.now(), "", null)
        }
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        val before = Instant.now()
        runBlocking { observer.released(presser) }
        val after = Instant.now()
        Thread {
            Thread.sleep(50)
            finishInsert.countDown()
        }.start()
        observer.shutDown(1.seconds)

        verify(exactly = 1) {
            pressDAO.markReleased(42, match { !it.isBefore(before) && !it.isAfter(after) })
        }
    }

    @Test
    fun `shutdown finishes closing a replaced press that is still waiting on its insert`() {
        val presser = presser()
        val firstInsertStarted = CountDownLatch(1)
        val finishFirstInsert = CountDownLatch(1)
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            firstInsertStarted.countDown()
            finishFirstInsert.await(1000, MILLISECONDS)
            Press(1, Instant.now(), "", null)
        } andThen Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        assertTrue(firstInsertStarted.await(1000, MILLISECONDS))
        val before = Instant.now()
        runBlocking { observer.pressed(presser) }
        val after = Instant.now()
        Thread {
            Thread.sleep(50)
            finishFirstInsert.countDown()
        }.start()
        observer.shutDown(1.seconds)

        verify(exactly = 1) {
            pressDAO.markReleased(1, match { !it.isBefore(before) && !it.isAfter(after) })
            pressDAO.markReleased(2, match { !it.isBefore(after) })
        }
    }

    @Test
    fun `a release after shutdown does not close the press again`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns Press(42, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } returns true

        runBlocking { observer.pressed(presser) }
        observer.shutDown(1.seconds)
        runBlocking { observer.released(presser) }

        verify(exactly = 1) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `a press after shutdown is not recorded`() {
        observer.shutDown(1.seconds)

        runBlocking { observer.pressed(presser()) }

        verify(exactly = 0) { pressDAO.createPressAtTime(any(), any(), any()) }
    }

    @Test
    fun `shutdown does not close a press whose insert has not returned`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } answers {
            Thread.sleep(1000)
            Press(42, Instant.now(), "", null)
        }

        runBlocking { observer.pressed(presser) }
        observer.shutDown(50.milliseconds)

        verify(exactly = 0) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `shutdown skips a press whose insert failed`() {
        val presser = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } throws Exception("Oops!")

        runBlocking { observer.pressed(presser) }
        observer.shutDown(1.seconds)

        verify(exactly = 0) { pressDAO.markReleased(any(), any()) }
    }

    @Test
    fun `a failed close at shutdown does not stop the others`() {
        val first = presser()
        val second = presser()
        every { pressDAO.createPressAtTime(any(), any(), any()) } returns
            Press(1, Instant.now(), "", null) andThen
            Press(2, Instant.now(), "", null)
        every { pressDAO.markReleased(any(), any()) } throws Exception("Oops!")

        runBlocking {
            observer.pressed(first)
            observer.pressed(second)
        }
        observer.shutDown(1.seconds)

        verify(exactly = 1) {
            pressDAO.markReleased(1, any())
            pressDAO.markReleased(2, any())
        }
    }
}
