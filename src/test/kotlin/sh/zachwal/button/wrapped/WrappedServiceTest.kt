package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import io.ktor.server.plugins.NotFoundException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.WrappedLink
import sh.zachwal.button.db.jdbi.WrappedStatsRow
import sh.zachwal.button.db.jdbi.contact
import java.time.Clock
import java.time.Instant

@ExtendWith(DatabaseExtension::class)
class WrappedServiceTest(private val jdbi: Jdbi) {

    private val wrappedDao = jdbi.onDemand(WrappedDAO::class.java)

    // Stored stats need a real contact to refer to
    private val contact = jdbi.onDemand(ContactDAO::class.java).createContact("Zach", "+18001234567")
    private val contactDao: ContactDAO = mockk {
        every { findContact(any()) } returns contact
        every { selectContacts() } returns listOf(contact)
    }
    private val stats = wrappedStats()
    private val calculator: WrappedStatsCalculator = mockk {
        every { calculate(any(), any()) } returns mapOf(contact.id to stats)
    }

    /** Midnight in Eastern time at the end of 2023. */
    private val endOf2023 = Instant.parse("2024-01-01T05:00:00Z")
    private var now = Instant.parse("2024-03-01T12:00:00Z")
    private val clock: Clock = mockk {
        every { instant() } answers { now }
    }

    private fun service(dao: WrappedDAO = wrappedDao) =
        WrappedService(contactDao, dao, mockk(), "localhost", calculator, clock)

    private fun link(year: Int, id: String = "id") = wrappedDao.insertWrappedLink(WrappedLink(id, year, contact.id))

    @Test
    fun `includes the contact's name and stats`() {
        link(2023)

        assertThat(service().wrapped(2023, "id")).isEqualTo(Wrapped(2023, "Zach", stats))
    }

    @Test
    fun `leaves out spaces around names`() {
        link(2023)
        val party = BiggestPartyStats(Instant.EPOCH, listOf(7))
        every { calculator.calculate(any(), any()) } returns mapOf(contact.id to stats.copy(biggestParty = party))
        every { contactDao.findContact(any()) } returns contact.copy(name = "Zach ")
        every { contactDao.selectContacts() } returns listOf(contact(id = 7, name = " Otis ", phoneNumber = "+18000000007"))

        val wrapped = service().wrapped(2023, "id")

        assertThat(wrapped.name).isEqualTo("Zach")
        assertThat(wrapped.namesByContactId).containsExactly(7, "Otis")
    }

    @Test
    fun `only calculates a year once while it's cached`() {
        link(2023)
        val service = service()

        service.wrapped(2023, "id")
        service.wrapped(2023, "id")

        verify(exactly = 1) { calculator.calculate(any(), any()) }
    }

    private fun stored(year: Int = 2023) = wrappedDao.storedStats(year).map { it.toStats() }

    @Test
    fun `stores the year once it's been over for 10 minutes`() {
        link(2023)
        now = endOf2023.plusSeconds(600)

        service().wrapped(2023, "id")

        assertThat(stored()).containsExactly(stats)
    }

    @Test
    fun `doesn't store a year that isn't over, or has only just ended`() {
        link(2023)

        for (time in listOf(endOf2023.minusSeconds(1), endOf2023, endOf2023.plusMillis(599_999))) {
            now = time
            service().wrapped(2023, "id")

            assertThat(stored()).isEmpty()
        }
    }

    @Test
    fun `reads a stored year instead of calculating it`() {
        link(2023)
        wrappedDao.storeStats(listOf(WrappedStatsRow.of(2023, contact.id, stats.copy(count = 7))))

        assertThat(service().wrapped(2023, "id").stats).isEqualTo(stats.copy(count = 7))
        verify(exactly = 0) { calculator.calculate(any(), any()) }
    }

    @Test
    fun `calculates and stores a year when only another year is stored`() {
        link(2023)
        wrappedDao.storeStats(listOf(WrappedStatsRow.of(2022, contact.id, stats.copy(count = 7))))

        assertThat(service().wrapped(2023, "id").stats).isEqualTo(stats)
        assertThat(stored()).containsExactly(stats)
    }

    @Test
    fun `still shows the page if storing fails`() {
        link(2023)
        var triedToStore = false
        // MockK can't spy on a JDBI proxy
        val failingDao = object : WrappedDAO by wrappedDao {
            override fun storeStats(rows: List<WrappedStatsRow>) {
                triedToStore = true
                throw RuntimeException("No")
            }
        }

        assertThat(service(failingDao).wrapped(2023, "id").stats).isEqualTo(stats)
        assertThat(triedToStore).isTrue()
    }

    @Test
    fun `numbers cached before the year was over are calculated again, then stored`() {
        link(2023)
        val service = service()
        now = endOf2023.minusSeconds(1)
        service.wrapped(2023, "id")
        now = endOf2023.plusSeconds(600)
        every { calculator.calculate(any(), any()) } returns mapOf(contact.id to stats.copy(count = 4000))

        assertThat(service.wrapped(2023, "id").stats.count).isEqualTo(4000)
        assertThat(stored()).containsExactly(stats.copy(count = 4000))
    }

    @Test
    fun `doesn't store numbers if the year ended while they were being calculated`() {
        link(2023)
        now = endOf2023.plusSeconds(599)
        every { calculator.calculate(any(), any()) } answers {
            now = endOf2023.plusSeconds(601)
            mapOf(contact.id to stats)
        }

        service().wrapped(2023, "id")

        assertThat(stored()).isEmpty()
    }

    @Test
    fun `a link only works for its own year`() {
        link(2023)

        assertThrows<NotFoundException> { service().wrapped(2022, "id") }
    }

    @Test
    fun `not found when the contact has no presses that year`() {
        every { calculator.calculate(any(), any()) } returns emptyMap()
        link(2023)

        assertThrows<NotFoundException> { service().wrapped(2023, "id") }
    }

    @Test
    fun `includes the current names of only the other people in the stats who still exist`() {
        link(2023)
        val party = BiggestPartyStats(Instant.EPOCH, listOf(7, 8))
        every { calculator.calculate(any(), any()) } returns mapOf(contact.id to stats.copy(biggestParty = party))
        every { contactDao.selectContacts() } returns listOf(
            contact(id = 7, name = "Otis", phoneNumber = "+18000000007"),
            contact(id = 9, name = "Bea", phoneNumber = "+18000000009"),
        )

        assertThat(service().wrapped(2023, "id").namesByContactId).containsExactly(7, "Otis")
    }

    @Test
    fun `looks up the current name of the buddy, and no one else's`() {
        every { contactDao.selectContacts() } returns listOf(contact(id = 2, name = "Otis"), contact(id = 3))
        link(2023)

        assertThat(service().wrapped(2023, "id").namesByContactId).containsExactly(2, "Otis")
    }

    @Test
    fun `leaves out a buddy who no longer exists`() {
        link(2023)

        assertThat(service().wrapped(2023, "id").namesByContactId).isEmpty()
    }
}
