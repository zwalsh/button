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
import sh.zachwal.button.db.jdbi.contact
import java.time.Instant

@ExtendWith(DatabaseExtension::class)
class WrappedServiceTest(private val jdbi: Jdbi) {

    private val wrappedDao = jdbi.onDemand(WrappedDAO::class.java)
    private val contact = contact(name = "Zach", phoneNumber = "+18001234567")
    private val contactDao: ContactDAO = mockk {
        every { findContact(any()) } returns contact
        every { selectContacts() } returns listOf(contact)
    }
    private val stats = wrappedStats()
    private val calculator: WrappedStatsCalculator = mockk {
        every { calculate(any(), any()) } returns mapOf(contact.id to stats)
    }

    private fun service() = WrappedService(contactDao, wrappedDao, mockk(), "localhost", calculator)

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
