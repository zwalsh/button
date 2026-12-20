package sh.zachwal.button.presshistory

import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.runBlocking
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.db.jdbi.Press
import sh.zachwal.button.presser.Presser
import java.time.Instant
import java.time.temporal.ChronoUnit.MICROS
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS

/**
 * Runs [PressHistoryObserver] against a real database to check that the press row ends up with the right
 * released_at.
 */
@ExtendWith(DatabaseExtension::class)
class PressHistoryObserverIntegrationTest(private val jdbi: Jdbi) {
    private lateinit var pressDAO: PressDAO
    private lateinit var contactDAO: ContactDAO

    @BeforeEach
    fun setup() {
        pressDAO = jdbi.onDemand(PressDAO::class.java)
        contactDAO = jdbi.onDemand(ContactDAO::class.java)
    }

    private fun presser(contact: Contact): Presser {
        val presser = mockk<Presser>()
        every { presser.remoteHost } returns "127.0.0.1"
        every { presser.contact } returns contact
        var openPress: Deferred<Int>? = null
        every { presser.openPress } answers { openPress }
        every { presser.openPress = any() } answers { openPress = firstArg() }
        return presser
    }

    private fun awaitReleased(contact: Contact): Press {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val press = pressDAO.allPressesForContact(contact.id).toList().singleOrNull()
            if (press?.releasedAt != null) return press
            Thread.sleep(10)
        }
        throw AssertionError("Press for contact ${contact.id} was never released")
    }

    // Postgres stores microseconds, so the window's lower bound has to be truncated to match
    private fun window(before: Instant, after: Instant) = Range.closed(before.truncatedTo(MICROS), after)

    @Test
    fun `press then release records the release time`() {
        val contact = contactDAO.createContact("Erin", "+15550000101")
        val presser = presser(contact)
        val observer = PressHistoryObserver(pressDAO)

        runBlocking { observer.pressed(presser) }
        runBlocking { presser.openPress!!.await() }
        val before = Instant.now()
        runBlocking { observer.released(presser) }
        val after = Instant.now()
        // a disconnect after the release must not move released_at
        Thread.sleep(50)
        runBlocking { observer.disconnected(presser) }

        val press = awaitReleased(contact)
        assertThat(press.releasedAt).isIn(window(before, after))
        assertThat(press.releasedAt).isAtLeast(press.time)
    }

    @Test
    fun `release before the insert returns still records the release time`() {
        val contact = contactDAO.createContact("Frank", "+15550000102")
        val presser = presser(contact)
        val insertStarted = CountDownLatch(1)
        val finishInsert = CountDownLatch(1)
        val slowInsertDAO = object : PressDAO by pressDAO {
            override fun createPressAtTime(remote: String, contactId: Int?, time: Instant): Press {
                insertStarted.countDown()
                finishInsert.await(5, SECONDS)
                return pressDAO.createPressAtTime(remote, contactId, time)
            }
        }
        val observer = PressHistoryObserver(slowInsertDAO)

        val beforePress = Instant.now()
        runBlocking { observer.pressed(presser) }
        val afterPress = Instant.now()
        assertThat(insertStarted.await(5, SECONDS)).isTrue()
        val before = Instant.now()
        runBlocking { observer.released(presser) }
        val after = Instant.now()
        assertThat(pressDAO.allPressesForContact(contact.id).toList()).isEmpty()

        finishInsert.countDown()

        val press = awaitReleased(contact)
        assertThat(press.releasedAt).isIn(window(before, after))
        // the press time is when it was pressed, not when the slow insert ran
        assertThat(press.time).isIn(window(beforePress, afterPress))
        assertThat(press.releasedAt).isAtLeast(press.time)
    }
}
