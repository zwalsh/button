package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import java.time.Instant
import java.time.LocalDate

@ExtendWith(DatabaseExtension::class)
class WrappedStatsCalculatorTest(private val jdbi: Jdbi) {

    private val from = Instant.parse("2025-01-01T05:00:00Z")
    private val to = Instant.parse("2026-01-01T05:00:00Z")
    private val noon = Instant.parse("2025-06-02T16:00:00Z") // a Monday

    private lateinit var calculator: WrappedStatsCalculator
    private var ann = 0
    private var bob = 0
    private var cat = 0

    @BeforeEach
    fun setUp() {
        calculator = WrappedStatsCalculator(jdbi.onDemand(WrappedDAO::class.java))
        val contactDAO = jdbi.onDemand(ContactDAO::class.java)
        ann = contactDAO.createContact("Ann", "+15550001").id
        bob = contactDAO.createContact("Bob", "+15550002").id
        cat = contactDAO.createContact("Cat", "+15550003").id
    }

    private fun press(contactId: Int?, vararg times: Instant) = jdbi.useHandle<Exception> { handle ->
        times.forEach {
            handle.execute("insert into press (time, remote, contact_id) values (?, '', ?)", it, contactId)
        }
    }

    private fun notification(triggeredBy: Int?, sentAt: Instant, vararg recipients: Int) =
        jdbi.useHandle<Exception> { handle ->
            val id = handle.createQuery(
                "insert into notification (sent_date, triggered_by_contact_id) values (:at, :by) returning id"
            ).bind("at", sentAt).bind("by", triggeredBy).mapTo(Int::class.java).one()
            recipients.forEachIndexed { i, contactId ->
                handle.execute(
                    "insert into sent_message (twilio_id, sent_date, contact_id, notification_id) values (?, ?, ?, ?)",
                    "$id-$i", sentAt, contactId, id
                )
            }
        }

    private fun stats() = calculator.calculate(from, to)

    @Test
    fun `percentiles only compare people who pressed that year`() {
        press(ann, noon, noon.plusSeconds(1))
        press(bob, noon)
        // Cat never pressed

        val stats = stats()

        assertThat(stats.keys).containsExactly(ann, bob)
        assertThat(stats.getValue(ann).percentile).isEqualTo(1)
        assertThat(stats.getValue(bob).percentile).isEqualTo(100)
        assertThat(stats.getValue(bob).rank).isEqualTo(2)
    }

    @Test
    fun `days and hours are Eastern, and the year includes its first instant but not its last`() {
        press(ann, from, to.minusMillis(1), from.minusMillis(1), to)

        val stats = stats().getValue(ann)

        assertThat(stats.pressesByDate)
            .containsExactly(LocalDate.of(2025, 1, 1), 1, LocalDate.of(2025, 12, 31), 1)
        // Both are Wednesdays
        assertThat(stats.pressesByWeekdayHour[2][0]).isEqualTo(1)
        assertThat(stats.pressesByWeekdayHour[2][23]).isEqualTo(1)
        assertThat(stats.pressesByWeekdayHour.flatten().sum()).isEqualTo(2)
    }

    @Test
    fun `longest streak counts consecutive days`() {
        listOf(0L, 1, 2, 4, 5).forEach { press(ann, noon.plusSeconds(it * 86_400)) }

        assertThat(stats().getValue(ann).longestStreak).isEqualTo(3)
        assertThat(stats().getValue(ann).uniqueDaysCount).isEqualTo(5)
    }

    @Test
    fun `busiest minute can cross a clock minute but is under 60 seconds`() {
        press(ann, noon, noon.plusSeconds(50), noon.plusSeconds(100), noon.plusSeconds(109), noon.plusSeconds(110))

        val busiest = stats().getValue(ann).busiestMinute

        assertThat(busiest).isEqualTo(BusiestMinuteStats(noon.plusSeconds(50), 3))
    }

    @Test
    fun `longest session ends at a gap of over a minute`() {
        press(ann, noon, noon.plusSeconds(60), noon.plusSeconds(120), noon.plusSeconds(181), noon.plusSeconds(200))

        assertThat(stats().getValue(ann).longestSession).isEqualTo(LongestSessionStats(noon, 120_000))
    }

    @Test
    fun `texts triggered leaves out your own text and duplicates`() {
        press(ann, noon)
        press(bob, noon)
        notification(ann, noon, ann, bob, bob, cat)

        assertThat(stats().getValue(ann).notificationsTriggered).isEqualTo(1)
        assertThat(stats().getValue(ann).textsTriggered).isEqualTo(2)
        assertThat(stats().getValue(bob).textsTriggered).isEqualTo(0)
    }

    @Test
    fun `answering a text means pressing soon after it, when you weren't already`() {
        notification(ann, noon, ann, bob, cat)
        press(ann, noon.minusSeconds(1), noon.plusSeconds(5))
        press(bob, noon.plusSeconds(15), noon.plusSeconds(20))
        press(cat, noon.minusSeconds(60), noon.plusSeconds(15))
        val later = noon.plusSeconds(86_400)
        notification(null, later, bob, cat)
        press(bob, later.plusSeconds(601))
        press(cat, later.plusSeconds(599))

        val stats = stats()

        assertThat(stats.getValue(ann).textsAnswered).isEqualTo(0)
        assertThat(stats.getValue(ann).fastestAnswerMillis).isNull()
        assertThat(stats.getValue(bob).textsAnswered).isEqualTo(1)
        assertThat(stats.getValue(bob).fastestAnswerMillis).isEqualTo(15_000)
        assertThat(stats.getValue(cat).textsAnswered).isEqualTo(1)
    }

    @Test
    fun `biggest party is the earliest minute with the most other contacts`() {
        val later = noon.plusSeconds(600)
        press(ann, noon, later, later.plusSeconds(600))
        press(bob, noon, later.plusSeconds(59), later.plusSeconds(600))
        press(cat, later.plusSeconds(1), later.plusSeconds(600))
        press(null, noon, noon, noon)

        assertThat(stats().getValue(ann).biggestParty).isEqualTo(BiggestPartyStats(later, listOf(bob, cat)))
        assertThat(stats().getValue(ann).peoplePressedWith).isEqualTo(2)
    }

    @Test
    fun `someone who always pressed alone has no party or buddy`() {
        press(ann, noon)

        val stats = stats().getValue(ann)

        assertThat(stats.biggestParty).isNull()
        assertThat(stats.buddy).isNull()
        assertThat(stats.peoplePressedWith).isEqualTo(0)
    }

    @Test
    fun `buddy is the biggest overlap, not the most shared minutes`() {
        val minutes = (0L..39).map { noon.plusSeconds(it * 60) }
        press(ann, *minutes.take(5).toTypedArray())
        press(bob, *minutes.toTypedArray()) // shares 5 of 40
        press(cat, *minutes.take(4).toTypedArray()) // shares 4 of 5

        assertThat(stats().getValue(ann).buddy).isEqualTo(BuddyStats(cat, 4))
    }

    @Test
    fun `everyone includes signed-out presses`() {
        press(ann, noon)
        press(null, noon.plusSeconds(86_400))

        assertThat(stats().getValue(ann).everyone).isEqualTo(EveryoneStats(presses = 2, contacts = 1, days = 2))
    }
}
