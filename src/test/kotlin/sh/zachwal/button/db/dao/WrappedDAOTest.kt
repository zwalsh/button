package sh.zachwal.button.db.dao

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.BiggestParty
import sh.zachwal.button.db.jdbi.BusiestMinute
import sh.zachwal.button.db.jdbi.HourlyPresses
import sh.zachwal.button.db.jdbi.LongestSession
import sh.zachwal.button.db.jdbi.PressedTogether
import sh.zachwal.button.db.jdbi.TextsAnswered
import sh.zachwal.button.db.jdbi.TextsTriggered
import sh.zachwal.button.db.jdbi.WrappedStatsRow
import sh.zachwal.button.wrapped.BiggestPartyStats
import sh.zachwal.button.wrapped.BuddyStats
import sh.zachwal.button.wrapped.BusiestMinuteStats
import sh.zachwal.button.wrapped.EveryoneStats
import sh.zachwal.button.wrapped.LongestSessionStats
import sh.zachwal.button.wrapped.WrappedStats
import java.time.Instant
import java.time.LocalDate

@ExtendWith(DatabaseExtension::class)
class WrappedDAOTest(private val jdbi: Jdbi) {

    private val startOf2025 = Instant.parse("2025-01-01T05:00:00Z")
    private val startOf2026 = Instant.parse("2026-01-01T05:00:00Z")
    private val june2 = LocalDate.of(2025, 6, 2)

    private lateinit var wrappedDAO: WrappedDAO
    private lateinit var pressDAO: PressDAO
    private var ann = 0
    private var bob = 0
    private var cat = 0

    @BeforeEach
    fun setUp() {
        wrappedDAO = jdbi.onDemand(WrappedDAO::class.java)
        pressDAO = jdbi.onDemand(PressDAO::class.java)
        val contactDAO = jdbi.onDemand(ContactDAO::class.java)
        ann = contactDAO.createContact("Ann", "+15550001").id
        bob = contactDAO.createContact("Bob", "+15550002").id
        cat = contactDAO.createContact("Cat", "+15550003").id
    }

    private fun press(contactId: Int?, vararg times: String) =
        times.forEach { pressDAO.createPressAtTime("", contactId, Instant.parse(it)) }

    private fun hourlyPressesIn2025() = wrappedDAO.hourlyPresses(startOf2025, startOf2026)

    @Test
    fun `hourlyPresses counts each contact's presses in each hour`() {
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:59:59.999Z", "2025-06-02T17:00:00Z")
        press(bob, "2025-06-02T16:30:00Z")

        assertThat(hourlyPressesIn2025()).containsExactly(
            HourlyPresses(ann, june2, hour = 12, presses = 2),
            HourlyPresses(ann, june2, hour = 13, presses = 1),
            HourlyPresses(bob, june2, hour = 12, presses = 1),
        )
    }

    @Test
    fun `hourlyPresses uses Eastern dates and hours, in summer and winter`() {
        press(ann, "2025-01-15T04:30:00Z", "2025-07-15T04:30:00Z")

        assertThat(hourlyPressesIn2025()).containsExactly(
            HourlyPresses(ann, LocalDate.of(2025, 1, 14), hour = 23, presses = 1),
            HourlyPresses(ann, LocalDate.of(2025, 7, 15), hour = 0, presses = 1),
        )
    }

    @Test
    fun `hourlyPresses includes the start time but not the end time`() {
        press(ann, "2025-01-01T04:59:59.999Z", "2025-01-01T05:00:00Z")
        press(ann, "2026-01-01T04:59:59.999Z", "2026-01-01T05:00:00Z")

        assertThat(hourlyPressesIn2025()).containsExactly(
            HourlyPresses(ann, LocalDate.of(2025, 1, 1), hour = 0, presses = 1),
            HourlyPresses(ann, LocalDate.of(2025, 12, 31), hour = 23, presses = 1),
        )
    }

    @Test
    fun `hourlyPresses leaves out signed-out presses`() {
        press(null, "2025-06-02T16:00:00Z")

        assertThat(hourlyPressesIn2025()).isEmpty()
    }

    private val noon = Instant.parse("2025-06-02T16:00:00Z")

    private fun pressAt(contactId: Int?, vararg secondsAfterNoon: Long) =
        secondsAfterNoon.forEach { pressDAO.createPressAtTime("", contactId, noon.plusSeconds(it)) }

    private fun busiestMinutesIn2025() = wrappedDAO.busiestMinutes(startOf2025, startOf2026)

    @Test
    fun `busiestMinutes can cross a clock minute but is under 60 seconds`() {
        pressAt(ann, 0, 50, 100, 109, 110)

        assertThat(busiestMinutesIn2025()).containsExactly(BusiestMinute(ann, noon.plusSeconds(50), 3))
    }

    @Test
    fun `busiestMinutes takes the earliest of tied minutes, and each contact's own presses`() {
        pressAt(ann, 0, 1, 600, 601)
        pressAt(bob, 2)
        pressAt(null, 0, 0, 0)

        assertThat(busiestMinutesIn2025())
            .containsExactly(BusiestMinute(ann, noon, 2), BusiestMinute(bob, noon.plusSeconds(2), 1))
    }

    @Test
    fun `busiestMinutes only counts presses in the year`() {
        press(ann, "2025-01-01T04:59:59Z", "2025-01-01T05:00:00Z")
        press(ann, "2026-01-01T04:59:59Z", "2026-01-01T05:00:00Z")

        assertThat(busiestMinutesIn2025()).containsExactly(BusiestMinute(ann, startOf2025, 1))
    }

    private fun notification(triggeredBy: Int?, sentAt: Instant, vararg recipients: Int) =
        jdbi.useHandle<Exception> { handle ->
            val id = handle.createQuery(
                "insert into notification (sent_date, triggered_by_contact_id) values (:at, :by) returning id"
            ).bind("at", sentAt).bind("by", triggeredBy).mapTo(Int::class.java).one()
            recipients.forEachIndexed { i, contactId ->
                handle.execute(
                    "insert into sent_message (twilio_id, sent_date, contact_id, notification_id) values (?, ?, ?, ?)",
                    "$id-$i",
                    sentAt,
                    contactId,
                    id
                )
            }
        }

    private fun textsTriggeredIn2025() = wrappedDAO.textsTriggered(startOf2025, startOf2026)

    @Test
    fun `textsTriggered leaves out your own text and duplicates`() {
        notification(ann, noon, ann, bob, bob, cat)
        notification(ann, noon.plusSeconds(3600), bob)

        assertThat(textsTriggeredIn2025()).containsExactly(TextsTriggered(ann, 3))
    }

    @Test
    fun `textsTriggered leaves out people who texted nobody else, and unknown triggers`() {
        notification(ann, noon, ann)
        notification(bob, noon)
        notification(null, noon, cat)

        assertThat(textsTriggeredIn2025()).isEmpty()
    }

    @Test
    fun `textsTriggered only counts notifications sent in the year`() {
        notification(ann, startOf2025.minusSeconds(1), bob)
        notification(ann, startOf2025, bob)
        notification(ann, startOf2026, bob)

        assertThat(textsTriggeredIn2025()).containsExactly(TextsTriggered(ann, 1))
    }

    private fun biggestPartiesIn2025() = wrappedDAO.biggestParties(startOf2025, startOf2026)

    @Test
    fun `biggestParties is the earliest clock minute with the most other contacts`() {
        pressAt(ann, 0, 600, 1200)
        pressAt(bob, 0, 659, 1200)
        pressAt(cat, 601, 1200)

        val later = noon.plusSeconds(600)
        assertThat(biggestPartiesIn2025()).containsExactly(
            BiggestParty(ann, later, listOf(bob, cat)),
            BiggestParty(bob, later, listOf(ann, cat)),
            BiggestParty(cat, later, listOf(ann, bob)),
        )
    }

    @Test
    fun `biggestParties counts each person once and not signed-out presses`() {
        pressAt(ann, 0, 1, 2)
        pressAt(bob, 3, 4)
        pressAt(null, 5)

        assertThat(biggestPartiesIn2025())
            .containsExactly(BiggestParty(ann, noon, listOf(bob)), BiggestParty(bob, noon, listOf(ann)))
    }

    @Test
    fun `biggestParties leaves out anyone who always pressed alone`() {
        pressAt(ann, 0)
        pressAt(bob, 60)
        pressAt(null, 0)

        assertThat(biggestPartiesIn2025()).isEmpty()
    }

    @Test
    fun `biggestParties only counts presses in the year`() {
        press(ann, "2025-01-01T04:59:00Z", "2026-01-01T05:00:00Z")
        press(bob, "2025-01-01T04:59:00Z", "2026-01-01T05:00:00Z")

        assertThat(biggestPartiesIn2025()).isEmpty()
    }

    /** A text sent to each of [recipients] because [triggeredBy] pressed. */
    private fun text(triggeredBy: Int?, sentAt: String, vararg recipients: Int) = jdbi.useHandle<Exception> { handle ->
        val at = Instant.parse(sentAt)
        val notificationId = handle.createQuery(
            "insert into notification (sent_date, triggered_by_contact_id) values (:at, :by) returning id"
        ).bind("at", at).bind("by", triggeredBy).mapTo(Int::class.java).one()
        recipients.forEachIndexed { i, contactId ->
            handle.execute(
                "insert into sent_message (twilio_id, sent_date, contact_id, notification_id) values (?, ?, ?, ?)",
                "$notificationId-$i", at, contactId, notificationId
            )
        }
    }

    private fun textsAnsweredIn2025() = wrappedDAO.textsAnswered(startOf2025, startOf2026)

    @Test
    fun `textsAnswered counts presses within 10 minutes of a text, and finds the fastest`() {
        text(ann, "2025-06-02T16:00:00Z", bob)
        press(bob, "2025-06-02T16:00:40Z", "2025-06-02T16:00:50Z")
        text(ann, "2025-06-03T16:00:00Z", bob)
        press(bob, "2025-06-03T16:00:15.500Z")
        text(ann, "2025-06-04T16:00:00Z", bob)
        press(bob, "2025-06-04T16:10:00Z") // too late

        assertThat(textsAnsweredIn2025()).containsExactly(TextsAnswered(bob, answered = 2, fastestMillis = 15_500))
    }

    @Test
    fun `textsAnswered leaves out texts that arrived while already pressing`() {
        text(null, "2025-06-02T16:00:00Z", ann, bob)
        press(ann, "2025-06-02T15:50:00.001Z", "2025-06-02T16:00:05Z")
        press(bob, "2025-06-02T15:50:00Z", "2025-06-02T16:00:05Z")

        assertThat(textsAnsweredIn2025()).containsExactly(TextsAnswered(bob, answered = 1, fastestMillis = 5_000))
    }

    @Test
    fun `textsAnswered leaves out your own texts and texts that weren't for a press`() {
        text(ann, "2025-06-02T16:00:00Z", ann)
        press(ann, "2025-06-02T16:00:05Z")
        jdbi.useHandle<Exception> {
            it.execute(
                "insert into sent_message (twilio_id, sent_date, contact_id) values ('wrapped', ?, ?)",
                Instant.parse("2025-06-03T16:00:00Z"), ann
            )
        }
        press(ann, "2025-06-03T16:00:05Z")

        assertThat(textsAnsweredIn2025()).isEmpty()
    }

    @Test
    fun `textsAnswered counts someone texted twice for one notification once`() {
        text(ann, "2025-06-02T16:00:00Z", bob, bob)
        press(bob, "2025-06-02T16:00:05Z")

        assertThat(textsAnsweredIn2025()).containsExactly(TextsAnswered(bob, answered = 1, fastestMillis = 5_000))
    }

    @Test
    fun `textsAnswered goes by the year the text was sent in Eastern time`() {
        text(ann, "2025-01-01T04:59:59Z", bob)
        press(bob, "2025-01-01T05:00:30Z")
        text(ann, "2025-12-31T23:00:00Z", bob)
        press(bob, "2025-12-31T23:00:20Z")
        text(ann, "2026-01-01T05:00:00Z", bob)
        press(bob, "2026-01-01T05:00:01Z")

        assertThat(textsAnsweredIn2025()).containsExactly(TextsAnswered(bob, answered = 1, fastestMillis = 20_000))
    }

    private fun pressedTogetherIn2025() = wrappedDAO.pressedTogether(startOf2025, startOf2026)

    @Test
    fun `pressedTogether counts shared clock minutes, in both directions`() {
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:00:30Z", "2025-06-02T16:01:00Z", "2025-06-02T16:05:59Z")
        press(bob, "2025-06-02T16:00:59Z", "2025-06-02T16:01:59Z", "2025-06-02T16:06:00Z")

        assertThat(pressedTogetherIn2025()).containsExactly(
            PressedTogether(ann, bob, sharedMinutes = 2),
            PressedTogether(bob, ann, sharedMinutes = 2),
        )
    }

    @Test
    fun `pressedTogether leaves out signed-out presses and people who never overlapped`() {
        press(ann, "2025-06-02T16:00:00Z")
        press(null, "2025-06-02T16:00:00Z")
        press(bob, "2025-06-02T17:00:00Z")

        assertThat(pressedTogetherIn2025()).isEmpty()
    }

    @Test
    fun `pressedTogether only counts minutes in the Eastern year`() {
        listOf(ann, bob).forEach {
            press(it, "2025-01-01T04:59:59Z", "2025-01-01T05:00:00Z", "2026-01-01T05:00:00Z")
        }

        assertThat(pressedTogetherIn2025()).containsExactly(
            PressedTogether(ann, bob, sharedMinutes = 1),
            PressedTogether(bob, ann, sharedMinutes = 1),
        )
    }

    private fun longestSessionsIn2025() = wrappedDAO.longestSessions(startOf2025, startOf2026)

    @Test
    fun `longestSessions allows gaps of up to a minute`() {
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:01:00Z", "2025-06-02T16:02:00Z")
        press(ann, "2025-06-02T16:03:00.001Z", "2025-06-02T16:03:30Z")

        assertThat(longestSessionsIn2025())
            .containsExactly(LongestSession(ann, Instant.parse("2025-06-02T16:00:00Z"), 120_000))
    }

    @Test
    fun `longestSessions finds each contact's own, ignoring others' presses in between`() {
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:01:30Z")
        press(bob, "2025-06-02T16:00:45Z", "2025-06-02T16:00:50.500Z")
        press(null, "2025-06-02T16:00:45Z")

        assertThat(longestSessionsIn2025()).containsExactly(
            LongestSession(ann, Instant.parse("2025-06-02T16:00:00Z"), 0),
            LongestSession(bob, Instant.parse("2025-06-02T16:00:45Z"), 5_500),
        )
    }

    @Test
    fun `longestSessions gives a tie to the earlier session`() {
        press(ann, "2025-06-03T16:00:00Z", "2025-06-03T16:00:10Z")
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:00:10Z")

        assertThat(longestSessionsIn2025())
            .containsExactly(LongestSession(ann, Instant.parse("2025-06-02T16:00:00Z"), 10_000))
    }

    @Test
    fun `longestSessions only counts presses within the year`() {
        press(ann, "2025-01-01T04:59:30Z", "2025-01-01T05:00:00Z", "2025-01-01T05:00:20Z")
        press(ann, "2026-01-01T04:59:59Z", "2026-01-01T05:00:00Z", "2026-01-01T05:00:40Z")

        assertThat(longestSessionsIn2025())
            .containsExactly(LongestSession(ann, Instant.parse("2025-01-01T05:00:00Z"), 20_000))
    }

    @Test
    fun `totalPresses counts everyone's presses, signed out too`() {
        press(ann, "2025-06-02T16:00:00Z", "2025-06-02T16:00:00Z")
        press(bob, "2025-06-02T16:00:00Z")
        press(null, "2025-06-02T16:00:00Z")

        assertThat(wrappedDAO.totalPresses(startOf2025, startOf2026)).isEqualTo(4)
    }

    @Test
    fun `totalPresses includes the start time but not the end time`() {
        press(null, "2025-01-01T04:59:59.999Z", "2025-01-01T05:00:00Z")
        press(null, "2026-01-01T04:59:59.999Z", "2026-01-01T05:00:00Z")

        assertThat(wrappedDAO.totalPresses(startOf2025, startOf2026)).isEqualTo(2)
    }

    /** Every value is different, so a swapped or forgotten column shows up. */
    private fun statsRow(contactId: Int, year: Int = 2025) = WrappedStatsRow.of(
        year,
        contactId,
        WrappedStats(
            count = 101,
            rank = 102,
            percentile = 3,
            uniqueDaysCount = 104,
            uniqueDaysRank = 105,
            uniqueDaysPercentile = 6,
            pressesByDate = mapOf(june2 to 107, LocalDate.of(2025, 1, 1) to 108, LocalDate.of(2025, 12, 31) to 109),
            daysByHour = List(24) { 200 + it },
            pressesByHour = List(24) { 300 + it },
            busiestMinute = BusiestMinuteStats(Instant.parse("2025-03-04T05:06:07.123456Z"), 110),
            textsTriggered = 111,
            biggestParty = BiggestPartyStats(Instant.parse("2025-07-08T09:10:00Z"), listOf(112, 113)),
            textsAnswered = 114,
            fastestAnswerMillis = 5_000_000_115,
            peoplePressedWith = 116,
            buddy = BuddyStats(contactId = 117, sharedMinutes = 118),
            longestStreak = 119,
            longestSession = LongestSessionStats(Instant.parse("2025-11-12T13:14:15.654321Z"), 5_000_000_120),
            everyone = EveryoneStats(presses = 121),
        )
    )

    private fun withoutOptionalStats(row: WrappedStatsRow) = WrappedStatsRow.of(
        row.year,
        row.contactId,
        row.toStats().copy(
            pressesByDate = emptyMap(),
            biggestParty = null,
            fastestAnswerMillis = null,
            buddy = null,
        )
    )

    @Test
    fun `stored stats read back as they were`() {
        val row = statsRow(ann)

        wrappedDAO.storeStats(listOf(row))

        assertThat(wrappedDAO.storedStats(2025)).containsExactly(row)
        assertThat(wrappedDAO.storedStats(2025).single().toStats()).isEqualTo(row.toStats())
    }

    @Test
    fun `stored stats keep missing values and empty lists`() {
        val row = withoutOptionalStats(statsRow(ann))

        wrappedDAO.storeStats(listOf(row, statsRow(bob)))

        assertThat(wrappedDAO.storedStats(2025)).containsExactly(row, statsRow(bob))
        val stats = row.toStats()
        assertThat(stats.pressesByDate).isEmpty()
        assertThat(stats.biggestParty).isNull()
        assertThat(stats.fastestAnswerMillis).isNull()
        assertThat(stats.buddy).isNull()
    }

    @Test
    fun `stored stats are kept apart by year`() {
        wrappedDAO.storeStats(listOf(statsRow(ann, 2024)))
        wrappedDAO.storeStats(listOf(statsRow(ann, 2025), statsRow(bob, 2025)))

        assertThat(wrappedDAO.storedStats(2024)).containsExactly(statsRow(ann, 2024))
        assertThat(wrappedDAO.storedStats(2025)).containsExactly(statsRow(ann), statsRow(bob))
        assertThat(wrappedDAO.storedStats(2023)).isEmpty()
    }

    @Test
    fun `storing stats again keeps what's there`() {
        wrappedDAO.storeStats(listOf(statsRow(ann)))

        wrappedDAO.storeStats(listOf(statsRow(ann).copy(pressCount = 999), statsRow(bob)))

        assertThat(wrappedDAO.storedStats(2025)).containsExactly(statsRow(ann), statsRow(bob))
    }

    @Test
    fun `if one row can't be stored, none are`() {
        val noSuchContact = statsRow(cat + 1000)

        assertThrows<Exception> {
            wrappedDAO.storeStats(listOf(statsRow(ann), statsRow(bob), noSuchContact))
        }

        assertThat(wrappedDAO.storedStats(2025)).isEmpty()
    }
}
