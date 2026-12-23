package sh.zachwal.button.presshistory

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.presser.PressKey
import sh.zachwal.button.presser.Presser
import sh.zachwal.button.presser.PresserObserver
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes

/**
 * Today's press time, including presses that are still open.
 *
 * [byPerson] is keyed by contact id, or by remote (address and port) for people who aren't signed in, so each of their
 * connections counts as a person. [total] grows by [peoplePressing] seconds each second.
 */
data class DailyPressTimeSnapshot(
    val total: Duration,
    val byPerson: Map<String, Duration>,
    val peoplePressing: Int,
)

/**
 * One person's press time today. The clock runs while any of their connections is pressing.
 *
 * Not thread-safe: [DailyPressTimeService] only uses it while holding its lock.
 */
private class PersonPressTime(var completed: Duration = Duration.ZERO) {
    // A Presser is one connection, so someone signed in has several if they press in two tabs or on two devices at once
    val openPressers = mutableSetOf<Presser>()

    // When the clock last started. Only meaningful while openPressers isn't empty.
    var openSince: Instant = Instant.EPOCH

    val isPressing: Boolean get() = openPressers.isNotEmpty()

    fun total(now: Instant): Duration = if (isPressing) completed + elapsed(now) else completed

    fun start(presser: Presser, now: Instant) {
        if (!isPressing) openSince = now
        openPressers.add(presser)
    }

    fun stop(presser: Presser, now: Instant) {
        if (openPressers.remove(presser) && !isPressing) completed += elapsed(now)
    }

    // Zero rather than negative if the system clock moved back
    private fun elapsed(now: Instant): Duration = Duration.between(openSince, now).coerceAtLeast(Duration.ZERO)
}

/**
 * Tracks in memory how long each person has pressed today.
 *
 * A person's clock runs while they have at least one press open, so two fingers at once count once, and so do two tabs of
 * someone who is signed in.
 */
@Singleton
class DailyPressTimeService @Inject constructor(
    private val pressDAO: PressDAO,
    config: DailyStatsConfig,
) : PresserObserver {

    private val logger = LoggerFactory.getLogger(DailyPressTimeService::class.java)
    private val clock: Clock = config.clock

    // Guards people and trackingDate. Not reentrant.
    private val mutex = Mutex()
    private var trackingDate: LocalDate = LocalDate.now(clock)
    private val people: MutableMap<String, PersonPressTime> = loadPeople(trackingDate)

    // Only touched by logIfChanged
    private var lastLogged: DailyPressTimeSnapshot? = null

    init {
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            while (true) {
                delay(LOG_INTERVAL)
                try {
                    logIfChanged()
                } catch (e: Exception) {
                    logger.error("Failed to log today's press time", e)
                }
            }
        }
    }

    override suspend fun pressed(presser: Presser, press: PressKey) = mutex.withLock {
        val now = clock.instant()
        rollOverIfNewDay(now)
        people.getOrPut(personId(presser)) { PersonPressTime() }.start(presser, now)
    }

    override suspend fun released(presser: Presser, press: PressKey) {
        if (presser.isPressing()) return
        stop(presser)
    }

    // Not cancellable: if a closing connection's coroutine were cancelled while waiting for the lock, the person's
    // clock would never stop.
    override suspend fun disconnected(presser: Presser) = withContext(NonCancellable) {
        stop(presser)
    }

    suspend fun currentPressTime(): DailyPressTimeSnapshot = mutex.withLock {
        val now = clock.instant()
        rollOverIfNewDay(now)
        val byPerson = people.mapValues { (_, person) -> person.total(now) }
        DailyPressTimeSnapshot(
            total = byPerson.values.fold(Duration.ZERO, Duration::plus),
            byPerson = byPerson,
            peoplePressing = people.values.count { it.isPressing },
        )
    }

    /** Logs today's total, unless nobody has pressed since the last time. */
    private suspend fun logIfChanged() {
        val pressTime = currentPressTime()
        if (pressTime == lastLogged) return
        lastLogged = pressTime
        logger.info(
            "Press time today: total={}, people={}, pressing={}",
            formatHms(pressTime.total), pressTime.byPerson.size, pressTime.peoplePressing
        )
    }

    // Hours keep counting past 24, since the total adds up everyone's time
    private fun formatHms(duration: Duration): String =
        "%d:%02d:%02d.%02d".format(
            duration.toHours(), duration.toMinutesPart(), duration.toSecondsPart(), duration.toMillisPart() / 10
        )

    private suspend fun stop(presser: Presser) = mutex.withLock {
        val now = clock.instant()
        rollOverIfNewDay(now)
        people[personId(presser)]?.stop(presser, now)
        Unit
    }

    /**
     * On a new day, forgets yesterday's time and restarts the clock at midnight for anyone still pressing. Every
     * operation starts with this, so no timer is needed. Call only while holding [mutex].
     */
    private fun rollOverIfNewDay(now: Instant) {
        val today = now.atZone(clock.zone).toLocalDate()
        // isAfter, so a clock that moves back across midnight doesn't throw away the day
        if (today.isAfter(trackingDate)) {
            val midnight = startOf(today)
            val finalMillis = people.mapValues { (_, person) ->
                person.total(startOf(trackingDate.plusDays(1))).toMillis()
            }
            logger.info("Final press time for {}: total={}ms, by person={}", trackingDate, finalMillis.values.sum(), finalMillis)
            people.values.removeIf { !it.isPressing }
            people.values.forEach {
                it.completed = Duration.ZERO
                it.openSince = midnight
            }
            trackingDate = today
        }
    }

    private fun loadPeople(date: LocalDate): MutableMap<String, PersonPressTime> {
        val dayStart = startOf(date)
        val millisByPerson = try {
            pressDAO.pressMillisByPersonSince(dayStart, searchFrom = dayStart.minus(LOOKBACK))
        } catch (e: Exception) {
            logger.error("Failed to load today's press time, starting from zero", e)
            emptyMap()
        }
        logger.info("Loaded press time for {}: total={}ms, people={}", date, millisByPerson.values.sum(), millisByPerson.size)
        return millisByPerson.mapValuesTo(mutableMapOf()) { (_, millis) -> PersonPressTime(Duration.ofMillis(millis)) }
    }

    private fun startOf(date: LocalDate): Instant = date.atStartOfDay(clock.zone).toInstant()

    // Must match how PressDAO.pressMillisByPersonSince identifies people
    private fun personId(presser: Presser): String = presser.contact?.id?.toString() ?: presser.remoteHost

    companion object {
        private val LOG_INTERVAL = 1.minutes

        // How long before midnight a press can have started and still be found on startup
        private val LOOKBACK = Duration.ofHours(24)
    }
}
