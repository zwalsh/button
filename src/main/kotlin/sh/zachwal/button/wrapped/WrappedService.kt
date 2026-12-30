package sh.zachwal.button.wrapped

import com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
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
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.db.jdbi.StoredWrappedStats
import sh.zachwal.button.db.jdbi.WrappedLink
import sh.zachwal.button.random.RandomStringGenerator
import sh.zachwal.button.sms.ControlledContactMessagingService
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle.FULL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread

/** How long after midnight on New Year's to wait for the last presses to be saved. */
private val LATE_WRITES: Duration = Duration.ofMinutes(10)

@Singleton
class WrappedService @Inject constructor(
    private val contactDAO: ContactDAO,
    private val wrappedDAO: WrappedDAO,
    private val controlledContactMessagingService: ControlledContactMessagingService,
    @Named("host")
    private val host: String,
    private val statsCalculator: WrappedStatsCalculator,
    objectMapper: ObjectMapper,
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

    // Rows stored by a newer version may have fields this one doesn't know
    private val statsMapper = objectMapper.copy().disable(FAIL_ON_UNKNOWN_PROPERTIES)

    /** Everyone's stats for a year, by contact id. */
    private val statsCache = CacheBuilder.newBuilder()
        .maximumSize(5)
        .expireAfterWrite(1, TimeUnit.HOURS)
        .build<Int, Map<Int, WrappedStats>>()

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
                val message = "What a year, ${contact.name}!" +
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

        val stats = statsCache.get(year) { statsForYear(year) }[contact.id]
            ?: throw NotFoundException("No presses in $year for contact ${contact.id}")

        return buildWrapped(year, contact, stats)
    }

    /**
     * Reads the year's stats from the database, or calculates them if they aren't there. They're only
     * stored once the year is over, since they keep changing until then.
     */
    private fun statsForYear(year: Int): Map<Int, WrappedStats> {
        val stored = wrappedDAO.findStats(year)
        if (stored.isNotEmpty()) {
            return stored.associate { it.contactId to statsMapper.readValue<WrappedStats>(it.stats) }
        }

        logger.info("Calculating Wrapped stats for {}", year)
        val yearIsOver = Instant.now() > endOfYearInstant(year).plus(LATE_WRITES)
        val stats = statsCalculator.calculate(startOfYearInstant(year), endOfYearInstant(year))
        if (yearIsOver) {
            wrappedDAO.insertStats(
                year,
                stats.map { (contactId, s) -> StoredWrappedStats(contactId, statsMapper.writeValueAsString(s)) }
            )
            logger.info("Stored Wrapped stats for {} contacts for {}", stats.size, year)
        }
        return stats
    }

    private fun buildWrapped(year: Int, contact: Contact, stats: WrappedStats): Wrapped {
        val pressesByWeekday = stats.pressesByWeekdayHour.map { it.sum() }
        val favoriteDayCount = pressesByWeekday.max()
        val favoriteDay = DayOfWeek.of(pressesByWeekday.indexOf(favoriteDayCount) + 1)
        val pressesByHour = (0..23).map { hour -> stats.pressesByWeekdayHour.sumOf { it[hour] } }
        val favoriteHourCount = pressesByHour.max()
        val favoriteHour = pressesByHour.indexOf(favoriteHourCount)
        val favoriteHour12Hour = if (favoriteHour % 12 == 0) 12 else favoriteHour % 12
        val favoriteHourAmPm = if (favoriteHour < 12) "AM" else "PM"

        return Wrapped(
            year = year,
            name = contact.name,
            count = stats.count,
            favoriteDay = favoriteDay.getDisplayName(FULL, Locale.US),
            favoriteDayCount = favoriteDayCount,
            favoriteHourString = "$favoriteHour12Hour$favoriteHourAmPm",
            favoriteHourCount = favoriteHourCount,
            rank = stats.rank,
            percentile = stats.percentile,
            uniqueDaysCount = stats.uniqueDaysCount,
            uniqueDaysRank = stats.uniqueDaysRank,
            uniqueDaysPercentile = stats.uniqueDaysPercentile,
        )
    }
}
