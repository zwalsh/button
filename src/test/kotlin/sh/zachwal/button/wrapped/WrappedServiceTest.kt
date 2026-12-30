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
import java.time.LocalDate

@ExtendWith(DatabaseExtension::class)
class WrappedServiceTest(private val jdbi: Jdbi) {

    private val wrappedDao = jdbi.onDemand(WrappedDAO::class.java)
    private val contact = contact(name = "Zach", phoneNumber = "+18001234567")
    private val contactDao: ContactDAO = mockk {
        every { findContact(any()) } returns contact
    }
    private val stats = WrappedStats(
        count = 7,
        rank = 2,
        percentile = 50,
        uniqueDaysCount = 2,
        uniqueDaysRank = 3,
        uniqueDaysPercentile = 60,
        pressesByDate = mapOf(LocalDate.of(2023, 12, 10) to 5, LocalDate.of(2023, 12, 11) to 2),
        pressesByWeekdayHour = weekdayHours(mondays = 2, sundays = 5, hour = 12),
    )
    private val calculator: WrappedStatsCalculator = mockk {
        every { calculate(any(), any()) } returns mapOf(contact.id to stats)
    }

    private fun weekdayHours(mondays: Int = 0, sundays: Int, hour: Int) =
        listOf(mondays, 0, 0, 0, 0, 0, sundays).map { presses -> List(24) { if (it == hour) presses else 0 } }

    private fun service() = WrappedService(contactDao, wrappedDao, mockk(), "localhost", calculator)

    private fun link(year: Int, id: String = "id") = wrappedDao.insertWrappedLink(WrappedLink(id, year, contact.id))

    private fun wrappedWith(stats: WrappedStats): Wrapped {
        every { calculator.calculate(any(), any()) } returns mapOf(contact.id to stats)
        link(2023)
        return service().wrapped(2023, "id")
    }

    @Test
    fun `includes the contact's name and stats`() {
        val wrapped = wrappedWith(stats)

        assertThat(wrapped.name).isEqualTo("Zach")
        assertThat(wrapped.count).isEqualTo(7)
        assertThat(wrapped.percentile).isEqualTo(50)
        assertThat(wrapped.favoriteDay).isEqualTo("Sunday")
        assertThat(wrapped.favoriteDayCount).isEqualTo(5)
        assertThat(wrapped.favoriteHourString).isEqualTo("12PM")
        assertThat(wrapped.favoriteHourCount).isEqualTo(7)
    }

    @Test
    fun `formats favorite hour when 12AM`() {
        val wrapped = wrappedWith(stats.copy(pressesByWeekdayHour = weekdayHours(sundays = 1, hour = 0)))

        assertThat(wrapped.favoriteHourString).isEqualTo("12AM")
    }

    @Test
    fun `formats favorite hour when 11PM`() {
        val wrapped = wrappedWith(stats.copy(pressesByWeekdayHour = weekdayHours(sundays = 1, hour = 23)))

        assertThat(wrapped.favoriteHourString).isEqualTo("11PM")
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
}
