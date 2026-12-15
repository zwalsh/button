package sh.zachwal.button.admin

import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.ContactPressCountDAO
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.jdbi.Contact
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset.UTC
import javax.inject.Inject
import javax.inject.Singleton

enum class TimeRange(val label: String, val queryParam: String) {
    TODAY("Today", "today"),
    LAST_7_DAYS("Last 7 Days", "7d"),
    LAST_30_DAYS("Last 30 Days", "30d"),
    LAST_90_DAYS("Last 90 Days", "90d"),
    YEAR_TO_DATE("Year to Date", "ytd"),
    ALL_TIME("All Time", "all");

    companion object {
        fun fromParam(param: String?): TimeRange =
            entries.find { it.queryParam == param } ?: LAST_30_DAYS
    }
}

data class ContactPressStat(val contact: Contact, val count: Long)

@Singleton
class ContactPressStatsService @Inject constructor(
    private val contactDAO: ContactDAO,
    private val contactPressCountDAO: ContactPressCountDAO,
    private val pressDAO: PressDAO,
    private val clock: Clock,
) {
    fun allContactStats(range: TimeRange): List<ContactPressStat> {
        val statsById = pressStats(range).associateBy { it.contact.id }
        return contactDAO.selectContacts()
            .map { c -> statsById[c.id] ?: ContactPressStat(c, 0L) }
            .sortedByDescending { it.count }
    }

    fun zoneForContact(contactId: Int): ZoneId =
        contactDAO.findContact(contactId)?.notificationPreferences?.timezone?.let { ZoneId.of(it) } ?: EASTERN

    fun pressStats(range: TimeRange, zone: ZoneId = EASTERN): List<ContactPressStat> {
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        val startDate: LocalDate = when (range) {
            TimeRange.TODAY -> today
            TimeRange.LAST_7_DAYS -> today.minusDays(6)
            TimeRange.LAST_30_DAYS -> today.minusDays(29)
            TimeRange.LAST_90_DAYS -> today.minusDays(89)
            TimeRange.YEAR_TO_DATE -> LocalDate.of(today.year, 1, 1)
            TimeRange.ALL_TIME -> LocalDate.ofEpochDay(0)
        }
        val counts = countByContact(startDate.atStartOfDay(zone).toInstant(), now)
        val contactsById = contactDAO.selectContacts().associateBy { it.id }

        return counts.mapNotNull { (id, count) -> contactsById[id]?.let { ContactPressStat(it, count) } }
            .filter { it.count > 0 }
            .sortedByDescending { it.count }
    }

    /**
     * Materialized counts are per UTC day, so the partial UTC day at the start comes from raw presses.
     * So do yesterday and today, because yesterday may not be materialized yet (the task runs every 24h).
     */
    private fun countByContact(start: Instant, now: Instant): Map<Int, Long> {
        val yesterday = LocalDate.ofInstant(now, UTC).minusDays(1)
        val yesterdayStart = yesterday.atStartOfDay(UTC).toInstant()
        if (start >= yesterdayStart) {
            return pressDAO.countByContactSince(start)
        }

        val firstMaterializedDay = LocalDate.ofInstant(start, UTC).plusDays(1)
        val beginning = pressDAO.countByContactBetween(start, firstMaterializedDay.atStartOfDay(UTC).toInstant())
        val middle = contactPressCountDAO.aggregateCountsByContact(firstMaterializedDay, yesterday.minusDays(1))
        val end = pressDAO.countByContactSince(yesterdayStart)

        return listOf<Map<Int, Number>>(beginning, middle, end)
            .flatMap { it.entries }
            .groupBy({ it.key }, { it.value.toLong() })
            .mapValues { (_, counts) -> counts.sum() }
    }

    companion object {
        private val EASTERN = ZoneId.of("America/New_York")
    }
}
