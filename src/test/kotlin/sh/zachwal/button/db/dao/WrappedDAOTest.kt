package sh.zachwal.button.db.dao

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.HourlyPresses
import java.time.Instant
import java.time.LocalDate

@ExtendWith(DatabaseExtension::class)
class WrappedDAOTest(private val jdbi: Jdbi) {

    private val startOf2025 = Instant.parse("2025-01-01T05:00:00Z")
    private val startOf2026 = Instant.parse("2026-01-01T05:00:00Z")
    private val june2 = LocalDate.of(2025, 6, 2)

    private lateinit var wrappedDAO: WrappedDAO
    private lateinit var pressDAO: PressDAO
    private var ann = 0
    private var bob = 0

    @BeforeEach
    fun setUp() {
        wrappedDAO = jdbi.onDemand(WrappedDAO::class.java)
        pressDAO = jdbi.onDemand(PressDAO::class.java)
        val contactDAO = jdbi.onDemand(ContactDAO::class.java)
        ann = contactDAO.createContact("Ann", "+15550001").id
        bob = contactDAO.createContact("Bob", "+15550002").id
    }

    private fun press(contactId: Int?, vararg times: String) =
        times.forEach { pressDAO.createPressAtTime("", contactId, Instant.parse(it)) }

    private fun hourlyPressesIn2025() = wrappedDAO.hourlyPresses(startOf2025, startOf2026)

    @Test
    fun `hourlyPresses counts each contact's presses in each hour`() {
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:59:59.999Z", "2025-06-02T17:00:00Z")
        press(bob, "2025-06-02T16:30:00Z")

        assertThat(hourlyPressesIn2025()).containsExactly(
            HourlyPresses(ann, june2, hour = 12, presses = 2),
            HourlyPresses(ann, june2, hour = 13, presses = 1),
            HourlyPresses(bob, june2, hour = 12, presses = 1),
        )
    }

    @Test
    fun `hourlyPresses uses Eastern dates and hours, in summer and winter`() {
        press(ann, "2025-01-15T04:30:00Z", "2025-07-15T04:30:00Z")

        assertThat(hourlyPressesIn2025()).containsExactly(
            HourlyPresses(ann, LocalDate.of(2025, 1, 14), hour = 23, presses = 1),
            HourlyPresses(ann, LocalDate.of(2025, 7, 15), hour = 0, presses = 1),
        )
    }

    @Test
    fun `hourlyPresses includes the start time but not the end time`() {
        press(ann, "2025-01-01T04:59:59.999Z", "2025-01-01T05:00:00Z")
        press(ann, "2026-01-01T04:59:59.999Z", "2026-01-01T05:00:00Z")

        assertThat(hourlyPressesIn2025()).containsExactly(
            HourlyPresses(ann, LocalDate.of(2025, 1, 1), hour = 0, presses = 1),
            HourlyPresses(ann, LocalDate.of(2025, 12, 31), hour = 23, presses = 1),
        )
    }

    @Test
    fun `hourlyPresses leaves out signed-out presses`() {
        press(null, "2025-06-02T16:00:00Z")

        assertThat(hourlyPressesIn2025()).isEmpty()
    }
}
