package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import java.time.Instant
import java.time.LocalDate

@ExtendWith(DatabaseExtension::class)
class WrappedStatsCalculatorTest(private val jdbi: Jdbi) {

    private val from = Instant.parse("2025-01-01T05:00:00Z")
    private val to = Instant.parse("2026-01-01T05:00:00Z")
    private val noon = Instant.parse("2025-06-02T16:00:00Z") // a Monday

    private lateinit var calculator: WrappedStatsCalculator
    private var ann = 0
    private var bob = 0
    private var cat = 0

    @BeforeEach
    fun setUp() {
        calculator = WrappedStatsCalculator(jdbi.onDemand(WrappedDAO::class.java))
        val contactDAO = jdbi.onDemand(ContactDAO::class.java)
        ann = contactDAO.createContact("Ann", "+15550001").id
        bob = contactDAO.createContact("Bob", "+15550002").id
        cat = contactDAO.createContact("Cat", "+15550003").id
    }

    private fun press(contactId: Int?, vararg times: Instant) = jdbi.useHandle<Exception> { handle ->
        times.forEach {
            handle.execute("insert into press (time, remote, contact_id) values (?, '', ?)", it, contactId)
        }
    }

    private fun stats() = calculator.calculate(from, to)

    @Test
    fun `percentiles only compare people who pressed that year`() {
        press(ann, noon, noon.plusSeconds(1))
        press(bob, noon)
        press(null, noon)
        // Cat never pressed

        val stats = stats()

        assertThat(stats.keys).containsExactly(ann, bob)
        assertThat(stats.getValue(ann).percentile).isEqualTo(1)
        assertThat(stats.getValue(bob).percentile).isEqualTo(100)
        assertThat(stats.getValue(bob).rank).isEqualTo(2)
    }

    @Test
    fun `days and hours are Eastern, and the year includes its first instant but not its last`() {
        press(ann, from, to.minusMillis(1), from.minusMillis(1), to)

        val stats = stats().getValue(ann)

        assertThat(stats.pressesByDate)
            .containsExactly(LocalDate.of(2025, 1, 1), 1, LocalDate.of(2025, 12, 31), 1)
        // Both are Wednesdays
        assertThat(stats.pressesByWeekdayHour[2][0]).isEqualTo(1)
        assertThat(stats.pressesByWeekdayHour[2][23]).isEqualTo(1)
        assertThat(stats.pressesByWeekdayHour.flatten().sum()).isEqualTo(2)
    }
}
