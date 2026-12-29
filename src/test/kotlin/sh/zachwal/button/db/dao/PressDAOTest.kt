package sh.zachwal.button.db.dao

import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.extension.DatabaseExtension
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

@ExtendWith(DatabaseExtension::class)
class PressDAOTest(private val jdbi: Jdbi) {
    private lateinit var pressDAO: PressDAO
    private lateinit var contactDAO: ContactDAO

    @BeforeEach
    fun setup() {
        pressDAO = jdbi.onDemand(PressDAO::class.java)
        contactDAO = jdbi.onDemand(ContactDAO::class.java)
    }

    @Test
    fun `firstPressTimestampForContact returns correct timestamp`() {
        val contact = contactDAO.createContact("Alice", "+15550000001")
        val before = Instant.now()
        pressDAO.createPress("remote1", contact.id)
        val ts = pressDAO.firstPressTimestampForContact(contact.id)!!

        assertThat(ts.toInstant()).isIn(Range.closed(before, Instant.now()))
    }

    @Test
    fun `aggregatePressCountsByDate returns correct counts`() {
        val contact = contactDAO.createContact("Bob", "+15550000002")
        val today = LocalDate.now(ZoneOffset.UTC)
        val yesterday = today.minusDays(1)
        val twoDaysAgo = today.minusDays(2)
        // Insert presses for two days ago, yesterday, today
        pressDAO.createPressAtTime("remote", contact.id, Instant.now().minus(2, ChronoUnit.DAYS))
        pressDAO.createPressAtTime("remote", contact.id, Instant.now().minus(1, ChronoUnit.DAYS))
        pressDAO.createPressAtTime("remote", contact.id, Instant.now())
        val counts = pressDAO.aggregatePressCountsByDate(contact.id, twoDaysAgo, yesterday)
        assertEquals(1, counts[twoDaysAgo])
        assertEquals(1, counts[yesterday])
        assertEquals(null, counts[today])
    }

    @Test
    fun `countByContactSince returns correct per-contact totals`() {
        val alice = contactDAO.createContact("Alice", "+15550000003")
        val bob = contactDAO.createContact("Bob", "+15550000004")
        val since = Instant.now().minus(1, ChronoUnit.HOURS)
        // Alice: 3 presses after since, 1 before
        pressDAO.createPressAtTime("remote", alice.id, since.minus(10, ChronoUnit.MINUTES))
        pressDAO.createPressAtTime("remote", alice.id, since.plus(1, ChronoUnit.MINUTES))
        pressDAO.createPressAtTime("remote", alice.id, since.plus(2, ChronoUnit.MINUTES))
        pressDAO.createPressAtTime("remote", alice.id, since.plus(3, ChronoUnit.MINUTES))
        // Bob: 1 press after since
        pressDAO.createPressAtTime("remote", bob.id, since.plus(5, ChronoUnit.MINUTES))

        val counts = pressDAO.countByContactSince(since)

        assertEquals(3L, counts[alice.id])
        assertEquals(1L, counts[bob.id])
    }

    @Test
    fun `countByContactSince excludes anonymous presses`() {
        val since = Instant.now().minus(1, ChronoUnit.HOURS)
        // Anonymous press (contact_id is null)
        pressDAO.createPressAtTime("remote", null, since.plus(1, ChronoUnit.MINUTES))

        val counts = pressDAO.countByContactSince(since)

        assertThat(counts).isEmpty()
    }

    @Test
    fun `new presses are open with no releasedAt`() {
        val press = pressDAO.createPress("remote", null)

        assertThat(press.id).isGreaterThan(0)
        assertThat(press.releasedAt).isNull()
    }

    @Test
    fun `markReleased sets releasedAt`() {
        val contact = contactDAO.createContact("Carol", "+15550000005")
        val press = pressDAO.createPress("remote", contact.id)
        val releasedAt = press.time.plusMillis(1500)

        assertThat(pressDAO.markReleased(press.id, releasedAt)).isTrue()

        val stored = pressDAO.allPressesForContact(contact.id).toList().single()
        assertThat(stored.releasedAt).isEqualTo(releasedAt)
    }

    @Test
    fun `markReleased does not overwrite an existing releasedAt`() {
        val contact = contactDAO.createContact("Dave", "+15550000006")
        val press = pressDAO.createPress("remote", contact.id)
        val first = press.time.plusSeconds(1)

        assertThat(pressDAO.markReleased(press.id, first)).isTrue()
        assertThat(pressDAO.markReleased(press.id, first.plusSeconds(5))).isFalse()

        val stored = pressDAO.allPressesForContact(contact.id).toList().single()
        assertThat(stored.releasedAt).isEqualTo(first)
    }

    @Test
    fun `markReleased returns false for unknown press`() {
        assertThat(pressDAO.markReleased(-1, Instant.now())).isFalse()
    }

    private val dayStart = Instant.parse("2026-12-23T05:00:00Z")

    private fun createReleasedPress(remote: String, contactId: Int?, startSecond: Long, endSecond: Long) {
        val press = pressDAO.createPressAtTime(remote, contactId, dayStart.plusSeconds(startSecond))
        pressDAO.markReleased(press.id, dayStart.plusSeconds(endSecond))
    }

    private fun pressMillis() = pressDAO.pressMillisByPersonSince(dayStart, dayStart.minus(1, ChronoUnit.DAYS))

    @Test
    fun `pressMillisByPersonSince merges a person's overlapping presses`() {
        createReleasedPress("remote", null, 0, 10)
        createReleasedPress("remote", null, 5, 15)
        createReleasedPress("remote", null, 6, 7)
        createReleasedPress("remote", null, 100, 101)

        assertThat(pressMillis()).containsExactly("remote", 16_000L)
    }

    @Test
    fun `pressMillisByPersonSince counts only time since the start of the day`() {
        createReleasedPress("across", null, -60, 5)
        createReleasedPress("yesterday", null, -60, -5)
        createReleasedPress("too long ago", null, -100_000, 5)

        assertThat(pressMillis()).containsExactly("across", 5_000L)
    }

    @Test
    fun `pressMillisByPersonSince skips presses with no usable end`() {
        pressDAO.createPressAtTime("open", null, dayStart.plusSeconds(1))
        createReleasedPress("ends before it starts", null, 10, 5)

        assertThat(pressMillis()).isEmpty()
    }

    @Test
    fun `pressMillisByPersonSince identifies people by contact, then by remote`() {
        val contact = contactDAO.createContact("Erin", "+15550000007")
        createReleasedPress("home", contact.id, 0, 2)
        createReleasedPress("phone", contact.id, 10, 13)
        createReleasedPress("home", null, 0, 4)

        assertThat(pressMillis()).containsExactly(contact.id.toString(), 5_000L, "home", 4_000L)
    }

    private fun createPressLasting(contactId: Int?, startSecond: Long, millis: Long) {
        val press = pressDAO.createPressAtTime("remote", contactId, dayStart.plusSeconds(startSecond))
        pressDAO.markReleased(press.id, press.time.plusMillis(millis))
    }

    private fun longestPresses(limit: Int = 50) = pressDAO.longestPressByContact(dayStart, limit)
        .map { it.name to it.duration.toMillis() }

    @Test
    fun `longestPressByContact returns each contact's best press, longest first`() {
        val alice = contactDAO.createContact("Alice", "+15550000008")
        val bob = contactDAO.createContact("Bob", "+15550000009")
        val carol = contactDAO.createContact("Carol", "+15550000010")
        createPressLasting(alice.id, 0, 2_000)
        createPressLasting(alice.id, 10, 5_000)
        createPressLasting(alice.id, 20, 3_000)
        createPressLasting(bob.id, 30, 5_001)
        createPressLasting(carol.id, 40, 1_000)

        assertThat(longestPresses()).containsExactly("Bob" to 5_001L, "Alice" to 5_000L, "Carol" to 1_000L).inOrder()
        assertThat(longestPresses(limit = 2)).containsExactly("Bob" to 5_001L, "Alice" to 5_000L).inOrder()
        assertThat(pressDAO.longestPressByContact(dayStart, 50)[1].time).isEqualTo(dayStart.plusSeconds(10))
    }

    @Test
    fun `longestPressByContact ignores presses that started before the cutoff`() {
        val alice = contactDAO.createContact("Alice", "+15550000008")
        val bob = contactDAO.createContact("Bob", "+15550000009")
        createPressLasting(alice.id, -1, 60_000)
        createPressLasting(alice.id, 0, 2_000)
        createPressLasting(bob.id, -1, 60_000)

        assertThat(longestPresses()).containsExactly("Alice" to 2_000L)
    }

    @Test
    fun `longestPressByContact skips open, signed-out and short presses`() {
        val alice = contactDAO.createContact("Alice", "+15550000008")
        val bob = contactDAO.createContact("Bob", "+15550000009")
        pressDAO.createPressAtTime("remote", alice.id, dayStart)
        createPressLasting(null, 0, 60_000)
        createPressLasting(bob.id, 0, 999)

        assertThat(longestPresses()).isEmpty()
    }
}
