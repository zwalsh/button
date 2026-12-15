package sh.zachwal.button.admin

import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.ContactPressCountDAO
import sh.zachwal.button.db.jdbi.Contact
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class TimeRange(val label: String, val queryParam: String) {
    TODAY("Today", "today"),
    LAST_7_DAYS("Last 7 Days", "7d"),
    LAST_30_DAYS("Last 30 Days", "30d"),
    LAST_90_DAYS("Last 90 Days", "90d"),
    YEAR_TO_DATE("Year to Date", "ytd"),
    ALL_TIME("All Time", "all");

    /**
     * When this range starts for someone in [zone]: always a local midnight, except for [ALL_TIME].
     * "Last N Days" is N calendar days, counting today.
     */
    fun startInstant(now: Instant, zone: ZoneId): Instant {
        val today = LocalDate.ofInstant(now, zone)
        val startDate = when (this) {
            TODAY -> today
            LAST_7_DAYS -> today.minusDays(6)
            LAST_30_DAYS -> today.minusDays(29)
            LAST_90_DAYS -> today.minusDays(89)
            YEAR_TO_DATE -> today.withDayOfYear(1)
            ALL_TIME -> return Instant.EPOCH
        }
        return startDate.atStartOfDay(zone).toInstant()
    }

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
    private val clock: Clock,
) {
    private val logger = LoggerFactory.getLogger(ContactPressStatsService::class.java)

    /** The time zone whose midnights should bound the ranges shown to this contact. */
    fun zoneForContact(contactId: Int): ZoneId {
        val timezone = contactDAO.findContact(contactId)?.notificationPreferences?.timezone
            ?: return DEFAULT_ZONE
        return try {
            ZoneId.of(timezone)
        } catch (e: DateTimeException) {
            logger.warn("Contact id={} has invalid timezone {}", contactId, timezone, e)
            DEFAULT_ZONE
        }
    }

    fun allContactStats(range: TimeRange, zone: ZoneId = DEFAULT_ZONE): List<ContactPressStat> {
        val statsById = pressStats(range, zone).associateBy { it.contact.id }
        return contactDAO.selectContacts()
            .map { c -> statsById[c.id] ?: ContactPressStat(c, 0L) }
            .sortedByDescending { it.count }
    }

    /**
     * Press counts per contact, highest first. Every contact is counted over the same period, which
     * starts at midnight in [zone], the time zone of whoever is looking.
     */
    fun pressStats(range: TimeRange, zone: ZoneId): List<ContactPressStat> {
        val counts = contactPressCountDAO.countByContactSince(range.startInstant(clock.instant(), zone))
        val contactsById = contactDAO.selectContacts().associateBy { it.id }

        return counts.mapNotNull { (id, count) ->
            contactsById[id]?.let { ContactPressStat(it, count) }
        }.sortedByDescending { it.count }
    }

    companion object {
        /** For viewers without a time zone of their own, such as admins. */
        val DEFAULT_ZONE: ZoneId = ZoneId.of("America/New_York")
    }
}
