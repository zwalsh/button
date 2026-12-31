package sh.zachwal.button.wrapped

import com.google.common.truth.Truth.assertThat
import kotlinx.html.html
import kotlinx.html.stream.createHTML
import org.junit.jupiter.api.Test
import java.io.File
import java.time.Instant

class WrappedPageTest {

    private val instant = Instant.parse("2026-07-05T01:41:00Z")

    private fun page(
        year: Int = 2026,
        presses: Int = 384,
        texts: Int = 1232,
        totalTimeMillis: Long = 18_305_000,
        others: List<Int> = listOf(7, 8),
        names: Map<Int, String> = mapOf(7 to "Otis", 8 to "Bea"),
    ): String {
        val stats = wrappedStats().copy(
            busiestMinute = BusiestMinuteStats(instant, presses),
            textsTriggered = texts,
            totalTimeMillis = totalTimeMillis,
            biggestParty = others.takeIf { it.isNotEmpty() }?.let { BiggestPartyStats(instant, it) },
        )
        return createHTML(prettyPrint = false).html { wrappedPage(Wrapped(year, "Ann", stats, names)) }
    }

    /** The revealed text of a card, without tags, or null if the card isn't there. */
    private fun answer(page: String, card: String): String? {
        val section = page.split("<section").find { "wrapped-card card-$card\"" in it } ?: return null
        return section.substringAfter("face answer").substringAfter(">")
            .replace(Regex("<svg.*?</svg>"), " ")
            .replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tile(page: String, name: String): String? = page.substringAfter("tile tile-$name\">", "")
        .takeIf { it.isNotEmpty() }
        ?.substringBefore("</div>")
        ?.replace(Regex("<[^>]*>"), " ")
        ?.replace(Regex("\\s+"), " ")
        ?.trim()

    @Test
    fun `new cards come after the time card`() {
        val cards = Regex("wrapped-card card-([a-z-]+)").findAll(page()).map { it.groupValues[1] }.toList()

        assertThat(cards).containsAtLeast("time", "peak", "texts", "party", "summary").inOrder()
    }

    @Test
    fun `every card has a stylesheet, and the page links to it`() {
        val page = page()
        val cards = Regex("wrapped-card card-([a-z-]+)").findAll(page).map { "card-${it.groupValues[1]}" }.toList()

        (cards + "base").forEach {
            assertThat(page).contains("/static/src/css/wrapped/$it.css")
            assertThat(File("frontend/src/main/css/wrapped/$it.css").exists()).isTrue()
        }
    }

    @Test
    fun `peak speed is per second, with its date`() {
        val page = page()

        assertThat(answer(page, "peak")).isEqualTo("Your peak press speed was… 6.4 per second Sat, Jul 4")
        assertThat(tile(page, "peak")).isEqualTo("6.4/sec peak speed")
    }

    @Test
    fun `peak speed under 1 per second is presses in one minute`() {
        val page = page(presses = 59)

        assertThat(answer(page, "peak")).contains("59 presses in one minute")
        assertThat(tile(page, "peak")).isEqualTo("59/min peak speed")
        assertThat(answer(page(presses = 1), "peak")).contains("1 press in one minute")
        assertThat(answer(page(presses = 60), "peak")).contains("1.0 per second")
    }

    @Test
    fun `texts card repeats the real text behind the number`() {
        val page = page()

        assertThat(answer(page, "texts")).startsWith("You triggered… Someone's pressing The Button!")
        assertThat(answer(page, "texts")).endsWith("1,232 texts!")
        assertThat(tile(page, "texts")).isEqualTo("1,232 texts triggered")
    }

    @Test
    fun `one text is singular`() {
        val page = page(texts = 1)

        assertThat(answer(page, "texts")).endsWith("1 text!")
        assertThat(tile(page, "texts")).isEqualTo("1 text triggered")
    }

    @Test
    fun `texts are hidden when there are none and before 2026`() {
        listOf(page(texts = 0), page(year = 2025)).forEach {
            assertThat(answer(it, "texts")).isNull()
            assertThat(tile(it, "texts")).isNull()
        }
    }

    @Test
    fun `party counts everyone and names the others`() {
        val page = page()

        assertThat(answer(page, "party"))
            .isEqualTo("Your biggest Button Party… 3 at once Otis Bea Sat, Jul 4 · 9:41PM")
        assertThat(tile(page, "party")).isEqualTo("3 at once biggest party")
    }

    @Test
    fun `party number includes people who no longer exist`() {
        val page = page(names = mapOf(8 to "Bea"))

        assertThat(answer(page, "party")).contains("3 at once Bea Sat")
    }

    @Test
    fun `party is hidden if there was none`() {
        val page = page(others = emptyList())

        assertThat(answer(page, "party")).isNull()
        assertThat(tile(page, "party")).isNull()
    }

    @Test
    fun `total time has a card and a tile, unless it's under a second`() {
        val page = page()

        assertThat(answer(page, "total-time")).isEqualTo("You spent… 5h 5m pressing the Button.")
        assertThat(tile(page, "total-time")).isEqualTo("5h 5m total time")

        val none = page(totalTimeMillis = 999)
        assertThat(answer(none, "total-time")).isNull()
        assertThat(tile(none, "total-time")).isNull()
    }

    @Test
    fun `the stopwatch's hand points at the minutes, partway between them`() {
        assertThat(stopwatch(191_000)).contains("rotate(19.1deg)")
        assertThat(stopwatch(75 * 60_000)).contains("rotate(90.0deg)")
    }

    @Test
    fun `names are escaped`() {
        val page = page(names = mapOf(7 to "<script>alert(1)</script>"))

        assertThat(page).doesNotContain("<script>alert")
        assertThat(page).contains("&lt;script&gt;alert")
    }
}
