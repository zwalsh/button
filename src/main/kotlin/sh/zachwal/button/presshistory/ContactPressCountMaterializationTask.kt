package sh.zachwal.button.presshistory

import com.google.inject.Inject
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.ContactPressCountDAO
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.jdbi.ContactPressCount
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.concurrent.timer

class ContactPressCountMaterializationTask @Inject constructor(
    private val contactDAO: ContactDAO,
    private val pressDAO: PressDAO,
    private val contactPressCountDAO: ContactPressCountDAO,
    private val clock: Clock,
) {
    private val logger = LoggerFactory.getLogger(ContactPressCountMaterializationTask::class.java)

    fun runMaterialization() {
        val today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
        val yesterday = today.minusDays(1)
        val contacts = contactDAO.selectActiveContacts()
        for (contact in contacts) {
            logger.info("Materializing press counts for contact id={}, name={}", contact.id, contact.name)
            val contactId = contact.id
            val firstPressTimestamp = pressDAO.firstPressTimestampForContact(contactId) ?: continue
            val firstPressDate = firstPressTimestamp.toInstant().atZone(ZoneOffset.UTC).toLocalDate()
            logger.info("Contact's first press date is {}", firstPressDate)
            val lastMaterialized = contactPressCountDAO.findAllForContact(contactId).maxByOrNull { it.date }?.date
            logger.info("Contact's last materialized date is {}", lastMaterialized)
            val startDate = lastMaterialized?.plusDays(1) ?: firstPressDate
            if (startDate > yesterday) continue
            val pressCounts = pressDAO.aggregatePressCountsByDate(contactId, startDate, yesterday)
            // Oldest first: readers treat the latest materialized date as proof that all earlier days are done
            for ((date, count) in pressCounts.toSortedMap()) {
                logger.info("Contact pressed {} times on {}", count, date)
                contactPressCountDAO.upsert(ContactPressCount(contactId, date, count))
            }
        }
    }

    fun repeatDaily() {
        timer(name = "contact-press-materialization", daemon = true, period = Duration.ofDays(1).toMillis()) {
            try {
                runMaterialization()
            } catch (e: Exception) {
                logger.error("Error running ContactPressCountMaterializationTask", e)
            }
        }
    }
}
