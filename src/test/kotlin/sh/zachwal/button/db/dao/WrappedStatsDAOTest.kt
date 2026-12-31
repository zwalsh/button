package sh.zachwal.button.db.dao

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.extension.DatabaseExtension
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
class WrappedStatsDAOTest(private val jdbi: Jdbi) {

    private val june2 = LocalDate.of(2025, 6, 2)

    private lateinit var wrappedStatsDAO: WrappedStatsDAO
    private var ann = 0
    private var bob = 0
    private var cat = 0

    @BeforeEach
    fun setUp() {
        wrappedStatsDAO = jdbi.onDemand(WrappedStatsDAO::class.java)
        val contactDAO = jdbi.onDemand(ContactDAO::class.java)
        ann = contactDAO.createContact("Ann", "+15550001").id
        bob = contactDAO.createContact("Bob", "+15550002").id
        cat = contactDAO.createContact("Cat", "+15550003").id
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
            totalTimeMillis = 5_000_000_122,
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

        wrappedStatsDAO.storeStats(listOf(row))

        assertThat(wrappedStatsDAO.storedStats(2025)).containsExactly(row)
        assertThat(wrappedStatsDAO.storedStats(2025).single().toStats()).isEqualTo(row.toStats())
    }

    @Test
    fun `stored stats keep missing values and empty lists`() {
        val row = withoutOptionalStats(statsRow(ann))

        wrappedStatsDAO.storeStats(listOf(row, statsRow(bob)))

        assertThat(wrappedStatsDAO.storedStats(2025)).containsExactly(row, statsRow(bob))
        val stats = row.toStats()
        assertThat(stats.pressesByDate).isEmpty()
        assertThat(stats.biggestParty).isNull()
        assertThat(stats.fastestAnswerMillis).isNull()
        assertThat(stats.buddy).isNull()
    }

    @Test
    fun `stored stats are kept apart by year`() {
        wrappedStatsDAO.storeStats(listOf(statsRow(ann, 2024)))
        wrappedStatsDAO.storeStats(listOf(statsRow(ann, 2025), statsRow(bob, 2025)))

        assertThat(wrappedStatsDAO.storedStats(2024)).containsExactly(statsRow(ann, 2024))
        assertThat(wrappedStatsDAO.storedStats(2025)).containsExactly(statsRow(ann), statsRow(bob))
        assertThat(wrappedStatsDAO.storedStats(2023)).isEmpty()
    }

    @Test
    fun `storing stats again keeps what's there`() {
        wrappedStatsDAO.storeStats(listOf(statsRow(ann)))

        wrappedStatsDAO.storeStats(listOf(statsRow(ann).copy(pressCount = 999), statsRow(bob)))

        assertThat(wrappedStatsDAO.storedStats(2025)).containsExactly(statsRow(ann), statsRow(bob))
    }

    @Test
    fun `if one row can't be stored, none are`() {
        val noSuchContact = statsRow(cat + 1000)

        assertThrows<Exception> {
            wrappedStatsDAO.storeStats(listOf(statsRow(ann), statsRow(bob), noSuchContact))
        }

        assertThat(wrappedStatsDAO.storedStats(2025)).isEmpty()
    }
}
