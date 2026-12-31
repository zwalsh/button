package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import kotlinx.html.html
import kotlinx.html.stream.createHTML
import org.junit.jupiter.api.Test

/** The cards about answering texts and about other people. */
class WrappedPeopleCardsTest {

    private fun page(stats: WrappedStats = wrappedStats(), names: Map<Int, String> = mapOf(2 to "Otis")) =
        createHTML(prettyPrint = false).html { wrappedPage(Wrapped(2026, "Ann", stats, names)) }

    @Test
    fun `shows the three cards in order`() {
        val page = page()

        assertThat(page).contains("You answered the Button’s texts…")
        assertThat(page).contains(">16</p><h2>times.</h2>")
        assertThat(page).contains("Fastest: 15 seconds")
        assertThat(page).contains(">24</p><h2>different people.</h2>")
        assertThat(page).contains("You pressed most often with…")
        assertThat(page).contains(">Otis</p>")
        assertThat(page).contains(">12 minutes pressing together<")
        assertThat(Regex("wrapped-card card-(\\w+)").findAll(page).map { it.groupValues[1] }.toList())
            .containsAtLeast("time", "answered", "people", "buddy", "summary").inOrder()
    }

    @Test
    fun `uses the singular for one`() {
        val page = page(wrappedStats().copy(textsAnswered = 1, fastestAnswerMillis = 1500, peoplePressedWith = 1, buddy = BuddyStats(2, 1)))

        assertThat(page).contains(">1</p><h2>time.</h2>")
        assertThat(page).contains("Fastest: 1 second<")
        assertThat(page).contains(">1</p><h2>different person.</h2>")
        assertThat(page).contains(">1 minute pressing together<")
    }

    @Test
    fun `hides the cards with nothing to show`() {
        val page = page(
            wrappedStats().copy(textsAnswered = 0, fastestAnswerMillis = null, peoplePressedWith = 0, buddy = null)
        )

        assertThat(page).doesNotContain("card-answered")
        assertThat(page).doesNotContain("card-people")
        assertThat(page).doesNotContain("card-buddy")
    }

    @Test
    fun `hides the buddy card if they no longer exist`() {
        assertThat(page(names = emptyMap())).doesNotContain("card-buddy")
    }

    @Test
    fun `escapes the buddy's name`() {
        val page = page(names = mapOf(2 to "<b>Al</b>"))

        assertThat(page).contains("&lt;b&gt;Al&lt;/b&gt;")
        assertThat(page).doesNotContain("<b>Al</b>")
    }

    @Test
    fun `formats answer times, rounding down but never to nothing`() {
        assertThat(listOf(0L, 999, 1999, 2000, 59_999, 60_000, 125_900, 599_999).map { formatAnswerTime(it) })
            .containsExactly("1 second", "1 second", "1 second", "2 seconds", "59 seconds", "1m 0s", "2m 5s", "9m 59s")
            .inOrder()
    }

    @Test
    fun `the crowd has a button for each person`() {
        for (people in listOf(1, 2, 7, 24, 150, 400)) {
            assertThat(Regex("class=\"top\"").findAll(crowd(people)).count()).isEqualTo(people)
        }
    }
}
