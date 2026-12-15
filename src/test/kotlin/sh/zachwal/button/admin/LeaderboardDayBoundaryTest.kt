package sh.zachwal.button.admin

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.jdbi.v3.sqlobject.kotlin.onDemand
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.ContactPressCountDAO
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.db.jdbi.ContactPressCount
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

@ExtendWith(DatabaseExtension::class)
class LeaderboardDayBoundaryTest(jdbi: Jdbi) {

    private val newYork = ZoneId.of("America/New_York")
    private val contactDAO = jdbi.onDemand<ContactDAO>()
    private val pressDAO = jdbi.onDemand<PressDAO>()
    private val contactPressCountDAO = jdbi.onDemand<ContactPressCountDAO>()

    private lateinit var alice: Contact

    @BeforeEach
    fun setup() {
        alice = contactDAO.createContact("Alice", "+15550000001")
    }

    @Test
    fun `TODAY covers midnight to midnight in New York`() {
        press("2026-12-13T23:59", times = 3)
        press("2026-12-14T12:00", times = 10)

        assertThat(countAt("2026-12-14T18:59", TimeRange.TODAY)).isEqualTo(10)
        assertThat(countAt("2026-12-14T19:01", TimeRange.TODAY)).isEqualTo(10)
        assertThat(countAt("2026-12-15T00:00", TimeRange.TODAY)).isEqualTo(0)
    }

    @Test
    fun `longer ranges include yesterday before it is materialized, and count it once after`() {
        press("2026-12-07T23:59", times = 50) // just before the range: 7 days including today
        press("2026-12-08T00:00", times = 1)
        press("2026-12-13T12:00", times = 100)
        press("2026-12-14T12:00", times = 10)
        materialize("2026-12-08", 51)
        materialize("2026-12-13", 100)

        assertThat(countAt("2026-12-14T18:59", TimeRange.LAST_7_DAYS)).isEqualTo(111)
        assertThat(countAt("2026-12-14T19:01", TimeRange.LAST_7_DAYS)).isEqualTo(111)

        materialize("2026-12-14", 10)
        assertThat(countAt("2026-12-14T19:01", TimeRange.LAST_7_DAYS)).isEqualTo(111)
    }

    private fun newYorkInstant(localTime: String): Instant =
        LocalDateTime.parse(localTime).atZone(newYork).toInstant()

    private fun press(localTime: String, times: Int) =
        repeat(times) { pressDAO.createPressAtTime("remote", alice.id, newYorkInstant(localTime)) }

    private fun materialize(utcDate: String, count: Int) =
        contactPressCountDAO.upsert(ContactPressCount(alice.id, LocalDate.parse(utcDate), count))

    private fun countAt(localTime: String, range: TimeRange): Long {
        val clock = Clock.fixed(newYorkInstant(localTime), ZoneOffset.UTC)
        return ContactPressStatsService(contactDAO, contactPressCountDAO, pressDAO, clock)
            .pressStats(range, newYork).singleOrNull()?.count ?: 0L
    }
}
