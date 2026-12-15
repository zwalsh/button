package sh.zachwal.button.admin

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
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
import sh.zachwal.button.presshistory.ContactPressCountMaterializationTask
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * Walks the leaderboard across day boundaries with the real service, materialization task, and
 * database.
 *
 * Production runs the task once at boot and then every 24 hours, so it fires at the time of day of
 * the last deploy, not at midnight. These tests deploy at 15:00 ET.
 */
@ExtendWith(DatabaseExtension::class)
class LeaderboardDayBoundaryTest(jdbi: Jdbi) {

    private val newYork = ZoneId.of("America/New_York")

    private var now: Instant = Instant.EPOCH
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
        override fun instant(): Instant = now
    }

    private val contactDAO = jdbi.onDemand<ContactDAO>()
    private val pressDAO = jdbi.onDemand<PressDAO>()
    private val contactPressCountDAO = jdbi.onDemand<ContactPressCountDAO>()
    private val service = ContactPressStatsService(contactDAO, contactPressCountDAO, clock)
    private val task = ContactPressCountMaterializationTask(contactDAO, pressDAO, contactPressCountDAO, clock)

    private lateinit var alice: Contact

    @BeforeEach
    fun setup() {
        alice = contactDAO.createContact("Alice", "+15550000001")
    }

    @Test
    fun `TODAY covers the New York day from midnight to midnight`() {
        press("2026-12-13T23:59", times = 3)
        press("2026-12-14T12:00", times = 10)

        val totals = listOf("2026-12-14T18:59", "2026-12-14T19:01", "2026-12-14T23:59", "2026-12-15T00:00")
            .map { countAt(it, TimeRange.TODAY) }

        assertThat(totals).containsExactly(10L, 10L, 10L, 0L).inOrder()
    }

    @Test
    fun `YEAR_TO_DATE resets at midnight on New Year's Eve in New York`() {
        press("2026-07-01T12:00", times = 10)
        materializeAt("2026-12-31T15:00")

        val totals = listOf("2026-12-31T18:59", "2026-12-31T19:01", "2027-01-01T00:00")
            .map { countAt(it, TimeRange.YEAR_TO_DATE) }

        assertThat(totals).containsExactly(10L, 10L, 0L).inOrder()
    }

    @Test
    fun `ALL_TIME never loses presses while waiting for the next materialization`() {
        press("2026-12-13T12:00", times = 100)
        press("2026-12-14T12:00", times = 10)
        materializeAt("2026-12-14T15:00")

        val before = listOf("2026-12-14T18:59", "2026-12-14T19:01", "2026-12-15T14:59")
            .map { countAt(it, TimeRange.ALL_TIME) }
        materializeAt("2026-12-15T15:00")
        val after = countAt("2026-12-15T15:00", TimeRange.ALL_TIME)

        assertThat(before + after).containsExactly(110L, 110L, 110L, 110L).inOrder()
    }

    @Test
    fun `LAST_7_DAYS drops its oldest day at midnight in New York`() {
        press("2026-12-08T00:00", times = 5)
        press("2026-12-14T12:00", times = 10)
        materializeAt("2026-12-14T15:00")

        assertThat(countAt("2026-12-14T23:59", TimeRange.LAST_7_DAYS)).isEqualTo(15)
        assertThat(countAt("2026-12-15T00:00", TimeRange.LAST_7_DAYS)).isEqualTo(10)
    }

    @Test
    fun `presses by a deactivated contact still count after the day ends`() {
        press("2026-12-13T12:00", times = 100)
        materializeAt("2026-12-14T11:00")
        contactDAO.updateContactStatus(alice.id, false)
        press("2026-12-14T12:00", times = 10)
        materializeAt("2026-12-15T15:00")

        assertThat(countAt("2026-12-15T15:00", TimeRange.ALL_TIME)).isEqualTo(110)
    }

    @Test
    fun `every range matches the raw presses in every zone, however stale the materialization is`() {
        val end = Instant.parse("2026-12-15T00:30:00Z")
        val random = Random(42)
        val presses = List(600) { end.minusSeconds(random.nextLong(100L * 24 * 60 * 60)) } +
            // Exactly on a UTC midnight and a New York midnight
            listOf("2026-12-14T00:00:00Z", "2026-12-14T05:00:00Z").map { Instant.parse(it) }
        presses.forEach { pressDAO.createPressAtTime("remote", alice.id, it) }

        val zones = listOf(
            "UTC", "America/New_York", "America/Los_Angeles", "Asia/Kolkata", "Asia/Tokyo", "Pacific/Auckland"
        ).map { ZoneId.of(it) }

        // Never materialized, then three days behind, then up to date
        for (daysBehind in listOf(null, 3L, 0L)) {
            if (daysBehind != null) {
                now = end.minus(daysBehind, ChronoUnit.DAYS)
                task.runMaterialization()
            }
            now = end
            for (zone in zones) {
                for (range in TimeRange.entries) {
                    val start = range.startInstant(now, zone)
                    assertWithMessage("$range in $zone, $daysBehind days behind")
                        .that(count(range, zone))
                        .isEqualTo(presses.count { it >= start }.toLong())
                }
            }
        }
    }

    private fun newYorkInstant(localTime: String): Instant =
        LocalDateTime.parse(localTime).atZone(newYork).toInstant()

    private fun press(localTime: String, times: Int) =
        repeat(times) { pressDAO.createPressAtTime("remote", alice.id, newYorkInstant(localTime)) }

    private fun materializeAt(localTime: String) {
        now = newYorkInstant(localTime)
        task.runMaterialization()
    }

    private fun countAt(localTime: String, range: TimeRange): Long {
        now = newYorkInstant(localTime)
        return count(range, newYork)
    }

    private fun count(range: TimeRange, zone: ZoneId): Long =
        service.pressStats(range, zone).singleOrNull()?.count ?: 0L
}
