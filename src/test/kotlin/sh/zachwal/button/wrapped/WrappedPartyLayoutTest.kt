package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.hypot

class WrappedPartyLayoutTest {

    private val pillHeight = 36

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
                assertWithMessage(what).that(slot.x * 2 - slot.maxWidth).isAtLeast(0)
                assertWithMessage(what).that(slot.x * 2 + slot.maxWidth).isAtMost(PARTY_WIDTH * 2)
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
    fun `the shortest names of a huge party go beside the disc, and extras are left out`() {
        val names = listOf("Al") + List(13) { "Long name $it" } + "Left out"

        val seats = seatNames(names)

        assertThat(seats).hasSize(MOST_NAMES)
        assertThat(seats.last().first).isEqualTo("Al")
        assertThat(seats.map { it.first }).doesNotContain("Left out")
    }
}
