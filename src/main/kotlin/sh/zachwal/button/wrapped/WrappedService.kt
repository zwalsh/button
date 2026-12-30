package sh.zachwal.button.wrapped

import com.google.common.cache.CacheBuilder
import com.google.common.util.concurrent.ThreadFactoryBuilder
import com.google.inject.name.Named
import io.ktor.server.plugins.NotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.jdbi.WrappedLink
import sh.zachwal.button.db.jdbi.WrappedStatsRow
import sh.zachwal.button.random.RandomStringGenerator
import sh.zachwal.button.sms.ControlledContactMessagingService
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread

/** How long after a year ends to wait for its last presses and answers to texts. */
private val LATE_WRITES: Duration = Duration.ofMinutes(10)

@Singleton
class WrappedService @Inject constructor(
    private val contactDAO: ContactDAO,
    private val wrappedDAO: WrappedDAO,
    private val controlledContactMessagingService: ControlledContactMessagingService,
    @Named("host")
    private val host: String,
    private val statsCalculator: WrappedStatsCalculator,
    private val clock: Clock,
) {
    private val threadPool = Executors.newFixedThreadPool(
        1,
        ThreadFactoryBuilder()
            .setNameFormat("wrapped-notifier-thread-%d")
            .build()
    )
    private val scope = CoroutineScope(threadPool.asCoroutineDispatcher() + SupervisorJob())
    private val link = "https://$host"

    private val easternTime = ZoneId.of("America/New_York")
    private val randomStringGenerator = RandomStringGenerator()
    private val logger = LoggerFactory.getLogger(WrappedService::class.java)

    /** Keyed by [yearIsOver] too, so numbers from before a year was over aren't used after it is. */
    private data class StatsKey(val year: Int, val yearIsOver: Boolean)

    /** Everyone's stats for a year, by contact id. */
    private val statsCache = CacheBuilder.newBuilder()
        .maximumSize(5)
        .expireAfterWrite(1, TimeUnit.HOURS)
        .build<StatsKey, Map<Int, WrappedStats>>()

    init {
        Runtime.getRuntime().addShutdownHook(
            thread(start = false) {
                threadPool.shutdownNow()
            }
        )
    }

    private fun startOfYearInstant(year: Int): Instant =
        LocalDate.of(year, Month.JANUARY, 1)
            .atStartOfDay(easternTime)
            .toInstant()

    private fun endOfYearInstant(year: Int): Instant =
        LocalDate.of(year + 1, Month.JANUARY, 1)
            .atStartOfDay(easternTime)
            .toInstant()

    /** Whether a year's numbers are done changing. */
    private fun yearIsOver(year: Int): Boolean =
        !clock.instant().isBefore(endOfYearInstant(year).plus(LATE_WRITES))

    fun createWrappedLinks(year: Int) {
        val links = wrappedDAO.wrappedLinks()

        if (links.any { it.year == year }) {
            throw RuntimeException("Links have already been generated for $year!")
        }

        val contactIds = wrappedDAO.contactsWithPresses(
            fromInstant = startOfYearInstant(year),
            toInstant = endOfYearInstant(year)
        )

        contactIds.forEach { contactId ->
            logger.info("Generating link for {}", contactId)
            val wrappedId = randomStringGenerator.newToken(20)
            val wrappedLink = WrappedLink(
                wrappedId,
                year,
                contactId
            )
            logger.info("Generated link with id {} for year {}.", wrappedId, year)
            wrappedDAO.insertWrappedLink(wrappedLink)
        }
    }

    fun listWrappedLinks(): List<WrappedLink> {
        return wrappedDAO.wrappedLinks()
    }

    fun sendWrappedNotification(year: Int) {
        val links = wrappedDAO.wrappedLinks().filter { it.year == year }
        logger.info("Sending {} wrapped notifications for year {}.", links.size, year)

        scope.launch {
            links.forEach { l ->
                val contact = contactDAO.findContact(l.contactId)!!
                val linkForContact = "$link/wrapped/$year/${l.wrappedId}"
                val message = "What a year, ${contact.name.trim()}!" +
                    " Check out your Button Wrapped, $year: $linkForContact"
                logger.info("Sending message to {}: {}", contact.id, message)
                controlledContactMessagingService.sendMessage(
                    contact = contact,
                    body = message
                )
                // Don't get our number blocked
                delay(1000)
            }
        }
    }

    /**
     * Finds the Wrapped for a link. Throws [NotFoundException] if there's no such link for that year.
     */
    fun wrapped(year: Int, id: String): Wrapped {
        val wrappedLink = wrappedDAO.wrappedLinks()
            .find { it.wrappedId == id && it.year == year }
            ?: throw NotFoundException("Could not find Wrapped with id $id for $year")

        val contact = contactDAO.findContact(wrappedLink.contactId)
            ?: throw NotFoundException("Could not find contact with id $id.")

        val key = StatsKey(year, yearIsOver(year))
        val stats = statsCache.get(key) { statsForYear(key) }[contact.id]
            ?: throw NotFoundException("No presses in $year for contact ${contact.id}")

        return Wrapped(year, contact.name.trim(), stats, namesByContactId(stats))
    }

    /**
     * Reads the year's stats from the database, or calculates them if they aren't there. They're only
     * stored once the year is over, since they keep changing until then. [key] says whether it was
     * over before calculating started.
     */
    private fun statsForYear(key: StatsKey): Map<Int, WrappedStats> {
        val stored = wrappedDAO.storedStats(key.year)
        if (stored.isNotEmpty()) {
            return stored.associate { it.contactId to it.toStats() }
        }

        logger.info("Calculating Wrapped stats for {}", key.year)
        val stats = statsCalculator.calculate(
            startOfYearInstant(key.year),
            endOfYearInstant(key.year)
        )
        if (key.yearIsOver) {
            store(key.year, stats)
        }
        return stats
    }

    /** A failure is only logged, since the page can still be shown. */
    private fun store(year: Int, statsByContactId: Map<Int, WrappedStats>) {
        if (statsByContactId.isEmpty()) return
        try {
            // In the same order every time, so two servers storing at once can't deadlock
            val rows = statsByContactId.toSortedMap()
                .map { (contactId, stats) -> WrappedStatsRow.of(year, contactId, stats) }
            wrappedDAO.storeStats(rows)
            logger.info("Stored Wrapped stats for {} contacts for {}", rows.size, year)
        } catch (e: Exception) {
            logger.error("Failed to store Wrapped stats for {}", year, e)
        }
    }

    /** Looked up for each page, since names can change. */
    private fun namesByContactId(stats: WrappedStats): Map<Int, String> {
        val contactIds = stats.biggestParty?.otherContactIds.orEmpty().toSet() + setOfNotNull(stats.buddy?.contactId)
        return contactDAO.selectContacts()
            .filter { it.id in contactIds }
            .associate { it.id to it.name.trim() }
    }
}
