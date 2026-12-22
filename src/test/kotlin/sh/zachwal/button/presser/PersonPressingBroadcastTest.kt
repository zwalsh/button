package sh.zachwal.button.presser

import io.mockk.clearMocks
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import sh.zachwal.button.db.jdbi.contact
import sh.zachwal.button.presshistory.DailyStatsService
import sh.zachwal.button.presshistory.DailyStatsSnapshot

class PersonPressingBroadcastTest {
    private val dailyStatsService = mockk<DailyStatsService>(relaxed = true).also {
        every { it.currentStats() } returns DailyStatsSnapshot(0, 0, 0)
    }

    @Test
    fun `broadcasts PersonPressing to all other pressers when a new person presses`() = runBlocking {
        val contact1 = contact(id = 1, name = "Alice")
        val contact2 = contact(id = 2, name = "Bob")
        val presser1 = mockk<Presser>(relaxed = true)
        val presser2 = mockk<Presser>(relaxed = true)
        every { presser1.contact } returns contact1
        every { presser1.name() } returns contact1.name
        every { presser2.contact } returns contact2
        every { presser2.name() } returns contact2.name
        val manager = PresserManager(dailyStatsService)
        manager.addPresser(presser1)
        manager.addPresser(presser2)
        // Simulate presser1 pressing
        manager.pressed(presser1, PressKey())
        // Both pressers should be notified about Alice
        coVerify { presser2.notifyPersonPressing("Alice") }
        coVerify { presser1.notifyPersonPressing("Alice") }
    }

    @Test
    fun `broadcasts PersonReleased to all pressers when a person releases`() = runBlocking {
        val contact1 = contact(id = 1, name = "Alice")
        val contact2 = contact(id = 2, name = "Bob")
        val presser1 = mockk<Presser>(relaxed = true)
        val presser2 = mockk<Presser>(relaxed = true)
        every { presser1.contact } returns contact1
        every { presser1.name() } returns contact1.name
        every { presser2.contact } returns contact2
        every { presser2.name() } returns contact2.name
        val manager = PresserManager(dailyStatsService)
        manager.addPresser(presser1)
        manager.addPresser(presser2)
        // Simulate presser1 releasing
        manager.released(presser1, PressKey())
        // Both pressers should be notified about Alice's release
        coVerify { presser2.notifyPersonReleased("Alice") }
        coVerify { presser1.notifyPersonReleased("Alice") }
    }

    @Test
    fun `a person stays in the count until their last finger lifts`() = runBlocking {
        val presser = mockk<Presser>(relaxed = true)
        every { presser.name() } returns "Alice"
        val manager = PresserManager(dailyStatsService)
        manager.addPresser(presser)
        manager.pressed(presser, PressKey())
        manager.pressed(presser, PressKey())
        // one person, however many fingers
        coVerify(exactly = 0) { presser.updatePressingCount(2) }

        clearMocks(presser, answers = false)
        every { presser.isPressing() } returns true
        manager.released(presser, PressKey())
        coVerify(exactly = 0) { presser.updatePressingCount(any()) }
        coVerify(exactly = 0) { presser.notifyPersonReleased(any()) }

        every { presser.isPressing() } returns false
        manager.released(presser, PressKey())
        coVerify(exactly = 1) { presser.updatePressingCount(0) }
        coVerify(exactly = 1) { presser.notifyPersonReleased("Alice") }
    }
}
