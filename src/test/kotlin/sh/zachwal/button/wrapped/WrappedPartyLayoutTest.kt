package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.hypot

class WrappedPartyLayoutTest {

    private val pillHeight = 34

    private fun NameSlot.overlaps(other: NameSlot) =
        abs(x - other.x) * 2 < maxWidth + other.maxWidth && abs(y - other.y) < pillHeight

    private fun NameSlot.touchesDisc(): Boolean {
        val dx = maxOf(0, abs(x - PARTY_CENTER_X) - maxWidth / 2)
        // The disc's edge sticks out below it
        return (0..12).any { edge ->
            val dy = maxOf(0, abs(y - PARTY_CENTER_Y - edge) - pillHeight / 2)
            hypot(dx.toDouble(), dy.toDouble()) <= PARTY_DISC_SIZE / 2
        }
    }

    @Test
    fun `every name gets a slot, up to the most that fit`() {
        (0..MOST_NAMES).forEach { assertThat(nameSlots(it)).hasSize(it) }
        assertThat(MOST_NAMES).isEqualTo(14)
        assertThat(nameSlots(40)).hasSize(MOST_NAMES)
    }

    @Test
    fun `pills never overlap each other, the disc or the edges`() {
        (1..MOST_NAMES).forEach { names ->
            val slots = nameSlots(names)
            slots.forEachIndexed { i, slot ->
                val what = "$names names, $slot"
                assertWithMessage(what).that(slots.drop(i + 1).none { slot.overlaps(it) }).isTrue()
                assertWithMessage(what).that(slot.touchesDisc()).isFalse()
                // The card has 26 more on each side, and the progress dots are in the last 13
                assertWithMessage(what).that(slot.x - slot.maxWidth / 2).isAtLeast(-10)
                assertWithMessage(what).that(slot.x + slot.maxWidth / 2).isAtMost(PARTY_WIDTH + 10)
                assertWithMessage(what).that(slot.y - pillHeight / 2).isAtLeast(0)
                assertWithMessage(what).that(slot.y + pillHeight / 2).isAtMost(PARTY_HEIGHT)
            }
        }
    }

    @Test
    fun `a small party keeps its order`() {
        assertThat(seatNames(listOf("Al", "Bartholomew")).map { it.first }).containsExactly("Al", "Bartholomew").inOrder()
    }

    @Test
    fun `the shortest names go beside the disc, and the rest keep their order`() {
        val names = listOf("Bartholomew", "Al", "Clementine", "Persephone", "Bo", "Montgomery")

        val seats = seatNames(names)

        val (beside, others) = seats.partition { (_, slot) -> abs(slot.y - PARTY_CENTER_Y) < 10 }
        assertThat(beside.map { it.first }).containsExactly("Al", "Bo").inOrder()
        assertThat(others.map { it.first })
            .containsExactly("Bartholomew", "Clementine", "Persephone", "Montgomery").inOrder()
    }

    @Test
    fun `everyone gets one seat, even with the same name`() {
        val names = listOf("Al", "Al", "Al", "Bo", "Bo", "Bo", "Bo")

        val seats = seatNames(names)

        assertThat(seats.map { it.first }).containsExactlyElementsIn(names)
        assertThat(seats.map { it.second }.toSet()).hasSize(names.size)
    }

    @Test
    fun `names that don't fit in a huge party are left out`() {
        val seats = seatNames(List(MOST_NAMES) { "Name $it" } + "Left out")

        assertThat(seats).hasSize(MOST_NAMES)
        assertThat(seats.map { it.first }).doesNotContain("Left out")
    }
}
