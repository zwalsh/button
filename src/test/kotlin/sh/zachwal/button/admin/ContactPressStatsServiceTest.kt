package sh.zachwal.button.admin

import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.ContactPressCountDAO
import sh.zachwal.button.db.jdbi.contact
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class ContactPressStatsServiceTest {

    private val contactDAO = mockk<ContactDAO>()
    private val contactPressCountDAO = mockk<ContactPressCountDAO>()

    private val newYork = ZoneId.of("America/New_York")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    // 19:30 on Dec 14 in New York, 09:30 on Dec 15 in Tokyo
    private val now = Instant.parse("2026-12-15T00:30:00Z")
    private val service =
        ContactPressStatsService(contactDAO, contactPressCountDAO, Clock.fixed(now, ZoneOffset.UTC))

    private val alice = contact(id = 1, name = "Alice")
    private val bob = contact(id = 2, name = "Bob")
    private val carol = contact(id = 3, name = "Carol")

    // --- Range starts ---

    @Test
    fun `ranges start at midnight in the given zone and count today as one of the days`() {
        val starts = TimeRange.entries.associateWith { it.startInstant(now, newYork).toString() }

        assertThat(starts).containsExactly(
            TimeRange.TODAY, "2026-12-14T05:00:00Z",
            TimeRange.LAST_7_DAYS, "2026-12-08T05:00:00Z",
            TimeRange.LAST_30_DAYS, "2026-11-15T05:00:00Z",
            TimeRange.LAST_90_DAYS, "2026-09-16T04:00:00Z", // daylight saving time
            TimeRange.YEAR_TO_DATE, "2026-01-01T05:00:00Z",
            TimeRange.ALL_TIME, "1970-01-01T00:00:00Z",
        )
    }

    @Test
    fun `viewers in different zones can be on different dates at the same moment`() {
        assertThat(TimeRange.TODAY.startInstant(now, tokyo)).isEqualTo(Instant.parse("2026-12-14T15:00:00Z"))
    }

    @Test
    fun `TODAY follows daylight saving changes`() {
        // Clocks went back at 06:00Z, so Nov 1 is 25 hours long
        val lastMinute = Instant.parse("2026-11-02T04:59:00Z")
        val nextDay = Instant.parse("2026-11-02T05:00:00Z")

        assertThat(TimeRange.TODAY.startInstant(lastMinute, newYork)).isEqualTo(Instant.parse("2026-11-01T04:00:00Z"))
        assertThat(TimeRange.TODAY.startInstant(nextDay, newYork)).isEqualTo(nextDay)
    }

    @Test
    fun `pressStats counts from the start of the range in the given zone`() {
        every { contactDAO.selectContacts() } returns emptyList()
        every { contactPressCountDAO.countByContactSince(any()) } returns emptyMap()

        service.pressStats(TimeRange.TODAY, tokyo)

        verify { contactPressCountDAO.countByContactSince(Instant.parse("2026-12-14T15:00:00Z")) }
    }

    // --- Viewer zone ---

    @Test
    fun `zoneForContact uses the contact's saved time zone`() {
        every { contactDAO.findContact(1) } returns contact(id = 1, timezone = "Asia/Tokyo")
        assertThat(service.zoneForContact(1)).isEqualTo(tokyo)
    }

    @Test
    fun `zoneForContact falls back to Eastern for missing contacts and missing or invalid zones`() {
        every { contactDAO.findContact(1) } returns null
        every { contactDAO.findContact(2) } returns contact(id = 2, timezone = null)
        every { contactDAO.findContact(3) } returns contact(id = 3, timezone = "Not/AZone")

        assertThat(listOf(1, 2, 3).map { service.zoneForContact(it) }.distinct()).containsExactly(newYork)
    }

    // --- Results ---

    @Test
    fun `pressStats sorts by count descending and drops contacts without presses`() {
        every { contactDAO.selectContacts() } returns listOf(alice, bob, carol)
        every { contactPressCountDAO.countByContactSince(any()) } returns mapOf(1 to 2L, 2 to 10L)

        val result = service.pressStats(TimeRange.LAST_30_DAYS, newYork)

        assertThat(result)
            .containsExactly(ContactPressStat(bob, 10L), ContactPressStat(alice, 2L)).inOrder()
    }

    @Test
    fun `pressStats excludes contact IDs that are absent from contactDAO`() {
        every { contactDAO.selectContacts() } returns listOf(alice)
        every { contactPressCountDAO.countByContactSince(any()) } returns mapOf(1 to 3L, 99 to 10L)

        val result = service.pressStats(TimeRange.LAST_30_DAYS, newYork)

        assertThat(result).containsExactly(ContactPressStat(alice, 3L))
    }

    @Test
    fun `allContactStats sorts descending with zero-press contacts at the end`() {
        every { contactDAO.selectContacts() } returns listOf(alice, bob, carol)
        every { contactPressCountDAO.countByContactSince(any()) } returns mapOf(3 to 10L, 1 to 3L)

        val result = service.allContactStats(TimeRange.LAST_90_DAYS)

        assertThat(result).containsExactly(
            ContactPressStat(carol, 10L),
            ContactPressStat(alice, 3L),
            ContactPressStat(bob, 0L),
        ).inOrder()
    }

    // --- TimeRange.fromParam ---

    @Test
    fun `TimeRange fromParam falls back to LAST_30_DAYS for null, empty, and unknown params`() {
        assertThat(TimeRange.fromParam(null)).isEqualTo(TimeRange.LAST_30_DAYS)
        assertThat(TimeRange.fromParam("")).isEqualTo(TimeRange.LAST_30_DAYS)
        assertThat(TimeRange.fromParam("bogus")).isEqualTo(TimeRange.LAST_30_DAYS)
    }

    @Test
    fun `TimeRange fromParam resolves all known query params`() {
        assertThat(TimeRange.fromParam("today")).isEqualTo(TimeRange.TODAY)
        assertThat(TimeRange.fromParam("7d")).isEqualTo(TimeRange.LAST_7_DAYS)
        assertThat(TimeRange.fromParam("30d")).isEqualTo(TimeRange.LAST_30_DAYS)
        assertThat(TimeRange.fromParam("90d")).isEqualTo(TimeRange.LAST_90_DAYS)
        assertThat(TimeRange.fromParam("ytd")).isEqualTo(TimeRange.YEAR_TO_DATE)
        assertThat(TimeRange.fromParam("all")).isEqualTo(TimeRange.ALL_TIME)
    }
}
