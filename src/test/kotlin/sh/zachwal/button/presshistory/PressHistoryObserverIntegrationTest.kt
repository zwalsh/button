package sh.zachwal.button.presshistory

import com.fasterxml.jackson.databind.ObjectMapper
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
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
import kotlin.time.Duration.Companion.seconds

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

    // Only the WebSocket session is mocked; the observer is called directly, as Presser would on each message
    private fun presser(contact: Contact, observer: PressHistoryObserver) = Presser(
        socketSession = mockk(relaxed = true),
        observer = observer,
        remoteHost = "127.0.0.1",
        contact = contact,
        name = contact.name,
        objectMapper = ObjectMapper(),
        dispatcher = Dispatchers.IO,
    )

    private fun waitForPress(contact: Contact) {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            if (pressDAO.allPressesForContact(contact.id).toList().isNotEmpty()) return
            Thread.sleep(10)
        }
        throw AssertionError("Press for contact ${contact.id} was never inserted")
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

    /** Waits until the contact has [count] presses that are all released, and returns them oldest first. */
    private fun awaitAllReleased(contact: Contact, count: Int): List<Press> {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val presses = pressDAO.allPressesForContact(contact.id).toList()
            if (presses.size == count && presses.all { it.releasedAt != null }) return presses
            Thread.sleep(10)
        }
        val presses = pressDAO.allPressesForContact(contact.id).toList()
        throw AssertionError("Expected $count released presses for contact ${contact.id}, got $presses")
    }

    // Postgres stores microseconds, so the window's lower bound has to be truncated to match
    private fun window(before: Instant, after: Instant) = Range.closed(before.truncatedTo(MICROS), after)

    @Test
    fun `press then release records the release time`() {
        val contact = contactDAO.createContact("Erin", "+15550000101")
        val observer = PressHistoryObserver(pressDAO)
        val presser = presser(contact, observer)

        runBlocking { observer.pressed(presser) }
        // let the insert finish first
        waitForPress(contact)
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
        val presser = presser(contact, observer)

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

    @Test
    fun `shutdown records the shutdown time for an open press`() {
        val contact = contactDAO.createContact("Grace", "+15550000103")
        val observer = PressHistoryObserver(pressDAO)
        val presser = presser(contact, observer)

        runBlocking { observer.pressed(presser) }
        val before = Instant.now()
        observer.shutDown(5.seconds)
        val after = Instant.now()
        // the socket closing afterwards must not move released_at
        runBlocking { observer.disconnected(presser) }

        val press = pressDAO.allPressesForContact(contact.id).toList().single()
        assertThat(press.releasedAt).isIn(window(before, after))
    }

    @Test
    fun `a second press before a release closes the first press at the second press's time`() {
        val contact = contactDAO.createContact("Heidi", "+15550000104")
        val observer = PressHistoryObserver(pressDAO)
        val presser = presser(contact, observer)

        // two fingers: A down, B down, A up, B up
        runBlocking { observer.pressed(presser) }
        Thread.sleep(5)
        runBlocking { observer.pressed(presser) }
        Thread.sleep(5)
        val before = Instant.now()
        runBlocking { observer.released(presser) }
        val after = Instant.now()
        runBlocking { observer.released(presser) }

        val (first, second) = awaitAllReleased(contact, 2)
        assertThat(first.releasedAt).isEqualTo(second.time)
        assertThat(second.releasedAt).isIn(window(before, after))
    }

    @Test
    fun `a second press is recorded while the first press's insert is still running`() {
        val contact = contactDAO.createContact("Ivan", "+15550000105")
        val firstInsertStarted = CountDownLatch(1)
        val finishFirstInsert = CountDownLatch(1)
        val slowFirstInsertDAO = object : PressDAO by pressDAO {
            override fun createPressAtTime(remote: String, contactId: Int?, time: Instant): Press {
                if (firstInsertStarted.count > 0) {
                    firstInsertStarted.countDown()
                    finishFirstInsert.await(5, SECONDS)
                }
                return pressDAO.createPressAtTime(remote, contactId, time)
            }
        }
        val observer = PressHistoryObserver(slowFirstInsertDAO)
        val presser = presser(contact, observer)

        runBlocking { observer.pressed(presser) }
        assertThat(firstInsertStarted.await(5, SECONDS)).isTrue()
        runBlocking { observer.pressed(presser) }

        // the second press is inserted without waiting for the first
        waitForPress(contact)
        val second = pressDAO.allPressesForContact(contact.id).toList().single()
        assertThat(second.releasedAt).isNull()

        finishFirstInsert.countDown()
        val first = run {
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline) {
                val released = pressDAO.allPressesForContact(contact.id).toList().firstOrNull { it.releasedAt != null }
                if (released != null) return@run released
                Thread.sleep(10)
            }
            throw AssertionError("First press was never released")
        }
        assertThat(first.id).isNotEqualTo(second.id)
        assertThat(first.releasedAt).isEqualTo(second.time)

        runBlocking { observer.released(presser) }
        val presses = awaitAllReleased(contact, 2)
        assertThat(presses.map { it.id }).containsExactly(first.id, second.id).inOrder()
    }

    @Test
    fun `disconnect after a second press closes both presses`() {
        val contact = contactDAO.createContact("Judy", "+15550000106")
        val observer = PressHistoryObserver(pressDAO)
        val presser = presser(contact, observer)

        runBlocking { observer.pressed(presser) }
        Thread.sleep(5)
        runBlocking { observer.pressed(presser) }
        Thread.sleep(5)
        val before = Instant.now()
        runBlocking { observer.disconnected(presser) }
        val after = Instant.now()

        val (first, second) = awaitAllReleased(contact, 2)
        assertThat(first.releasedAt).isEqualTo(second.time)
        assertThat(second.releasedAt).isIn(window(before, after))
    }

    @Test
    fun `shutdown after a second press closes both presses`() {
        val contact = contactDAO.createContact("Karl", "+15550000107")
        val observer = PressHistoryObserver(pressDAO)
        val presser = presser(contact, observer)

        runBlocking { observer.pressed(presser) }
        Thread.sleep(5)
        runBlocking { observer.pressed(presser) }
        Thread.sleep(5)
        val before = Instant.now()
        observer.shutDown(5.seconds)
        val after = Instant.now()

        // shutDown waits for in-flight work, so no polling is needed
        val (first, second) = pressDAO.allPressesForContact(contact.id).toList()
        assertThat(first.releasedAt).isEqualTo(second.time)
        assertThat(second.releasedAt).isIn(window(before, after))
    }
}
