package sh.zachwal.button.presshistory

import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jdbi.v3.core.Jdbi
import org.jdbi.v3.sqlobject.kotlin.onDemand
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.db.jdbi.contact
import sh.zachwal.button.presser.PressKey
import sh.zachwal.button.presser.Presser
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private class SteppingClock(@Volatile var now: Instant, private val zone: ZoneId) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = SteppingClock(now, zone)
    override fun instant(): Instant = now
    fun advance(seconds: Long) {
        now = now.plusSeconds(seconds)
    }
}

@ExtendWith(DatabaseExtension::class)
class DailyPressTimeServiceTest(jdbi: Jdbi) {

    private val zone = ZoneId.of("America/New_York")
    private val midnight = LocalDate.of(2026, 12, 24).atStartOfDay(zone).toInstant()
    private val clock = SteppingClock(midnight.minusSeconds(3600), zone)
    private val pressDAO: PressDAO = jdbi.onDemand()
    private val service = newService()

    private fun newService(dao: PressDAO = pressDAO) = DailyPressTimeService(dao, DailyStatsConfig(clock, 60_000L))

    private fun mockPresser(remoteHost: String = "1.1.1.1", contact: Contact? = null): Presser = mockk<Presser>().also {
        every { it.remoteHost } returns remoteHost
        every { it.contact } returns contact
        every { it.isPressing() } returns false
    }

    private suspend fun totalSeconds() = service.currentPressTime().total.seconds

    @Test
    fun `counts a press while it is open and stops at the release`() = runBlocking<Unit> {
        val presser = mockPresser()
        service.pressed(presser, PressKey())
        clock.advance(3)
        assertThat(service.currentPressTime())
            .isEqualTo(DailyPressTimeSnapshot(Duration.ofSeconds(3), mapOf("1.1.1.1" to Duration.ofSeconds(3)), 1))

        clock.advance(2)
        service.released(presser, PressKey())
        clock.advance(10)
        assertThat(service.currentPressTime())
            .isEqualTo(DailyPressTimeSnapshot(Duration.ofSeconds(5), mapOf("1.1.1.1" to Duration.ofSeconds(5)), 0))

        service.pressed(presser, PressKey())
        clock.advance(1)
        service.released(presser, PressKey())
        assertThat(totalSeconds()).isEqualTo(6)
    }

    @Test
    fun `two fingers count once, until the last one lifts`() = runBlocking<Unit> {
        val presser = mockPresser()
        service.pressed(presser, PressKey(1))
        clock.advance(2)
        service.pressed(presser, PressKey(2))
        clock.advance(2)
        every { presser.isPressing() } returns true
        service.released(presser, PressKey(1))
        clock.advance(2)
        every { presser.isPressing() } returns false
        service.released(presser, PressKey(2))
        clock.advance(2)

        assertThat(totalSeconds()).isEqualTo(6)
    }

    @Test
    fun `one person in two tabs counts once`() = runBlocking<Unit> {
        val person = contact(id = 7)
        val tab1 = mockPresser("1.1.1.1", person)
        val tab2 = mockPresser("2.2.2.2", person)
        service.pressed(tab1, PressKey())
        clock.advance(2)
        service.pressed(tab2, PressKey())
        clock.advance(2)
        assertThat(service.currentPressTime().peoplePressing).isEqualTo(1)
        service.released(tab1, PressKey())
        clock.advance(2)
        service.released(tab2, PressKey())

        assertThat(service.currentPressTime().byPerson).containsExactly("7", Duration.ofSeconds(6))
    }

    @Test
    fun `different people add up`() = runBlocking<Unit> {
        service.pressed(mockPresser("1.1.1.1"), PressKey())
        clock.advance(2)
        service.pressed(mockPresser("2.2.2.2"), PressKey())
        clock.advance(3)

        val pressTime = service.currentPressTime()
        assertThat(pressTime.total).isEqualTo(Duration.ofSeconds(8))
        assertThat(pressTime.peoplePressing).isEqualTo(2)
    }

    @Test
    fun `a disconnect ends the press, and repeating it changes nothing`() = runBlocking<Unit> {
        val presser = mockPresser()
        service.disconnected(presser)
        service.pressed(presser, PressKey())
        clock.advance(4)
        service.disconnected(presser)
        clock.advance(4)
        service.disconnected(presser)
        service.released(presser, PressKey())

        assertThat(totalSeconds()).isEqualTo(4)
    }

    @Test
    fun `a clock that moves back never subtracts time`() = runBlocking<Unit> {
        val presser = mockPresser()
        service.pressed(presser, PressKey())
        clock.advance(-10)
        assertThat(totalSeconds()).isEqualTo(0)
        service.released(presser, PressKey())
        assertThat(totalSeconds()).isEqualTo(0)
    }

    @Test
    fun `concurrent tabs leave no clock running`() = runBlocking<Unit> {
        val person = contact(id = 7)
        runBlocking(Dispatchers.Default) {
            repeat(50) {
                launch {
                    val tab = mockPresser(contact = person)
                    repeat(100) {
                        service.pressed(tab, PressKey())
                        service.released(tab, PressKey())
                    }
                }
            }
        }
        clock.advance(5)

        assertThat(service.currentPressTime())
            .isEqualTo(DailyPressTimeSnapshot(Duration.ZERO, mapOf("7" to Duration.ZERO), 0))
    }

    @Test
    fun `a press held across midnight counts only from midnight, and idle people are cleared`() = runBlocking<Unit> {
        val idle = mockPresser("1.1.1.1")
        val held = mockPresser("2.2.2.2")
        service.pressed(idle, PressKey())
        service.pressed(held, PressKey())
        clock.advance(60)
        service.released(idle, PressKey())

        // The read is the first call of the new day
        clock.now = midnight.plusSeconds(5)
        assertThat(service.currentPressTime())
            .isEqualTo(DailyPressTimeSnapshot(Duration.ofSeconds(5), mapOf("2.2.2.2" to Duration.ofSeconds(5)), 1))
    }

    @Test
    fun `a release just after midnight counts only from midnight`() = runBlocking<Unit> {
        val presser = mockPresser()
        service.pressed(presser, PressKey())
        clock.now = midnight.plusSeconds(2)
        service.released(presser, PressKey())
        clock.advance(10)

        assertThat(totalSeconds()).isEqualTo(2)
    }

    @Test
    fun `today's time survives a restart and keeps growing`() = runBlocking<Unit> {
        val presser = mockPresser()
        val first = pressDAO.createPressAtTime("1.1.1.1", null, clock.now)
        service.pressed(presser, PressKey(1))
        clock.advance(2)
        val second = pressDAO.createPressAtTime("1.1.1.1", null, clock.now)
        service.pressed(presser, PressKey(2))
        clock.advance(3)
        pressDAO.markReleased(first.id, clock.now)
        pressDAO.markReleased(second.id, clock.now)
        service.disconnected(presser)

        val restarted = newService()
        assertThat(restarted.currentPressTime()).isEqualTo(service.currentPressTime())
        assertThat(restarted.currentPressTime().total).isEqualTo(Duration.ofSeconds(5))

        restarted.pressed(presser, PressKey())
        clock.advance(1)
        assertThat(restarted.currentPressTime().total).isEqualTo(Duration.ofSeconds(6))
    }

    @Test
    fun `starts from zero when loading fails`() = runBlocking<Unit> {
        val brokenDAO = mockk<PressDAO>()
        every { brokenDAO.pressMillisByPersonSince(any(), any()) } throws RuntimeException("no database")

        assertThat(newService(brokenDAO).currentPressTime().total).isEqualTo(Duration.ZERO)
    }
}
