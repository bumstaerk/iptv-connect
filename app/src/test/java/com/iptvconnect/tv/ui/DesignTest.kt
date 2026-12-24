package com.iptvconnect.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iptvconnect.tv.data.OwnList
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Season
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import java.io.ByteArrayOutputStream
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
class DesignTest : ScreenTest() {
    private val minute = 60_000L
    private val long = "Ærø Østersøens Åbne Kanal for Meget Lange Navne og Ord uden Ende FHD HEVC 50 fps"

    private fun open(section: String) {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionLeft)
        goTo(section, Key.DirectionDown)
        press(Key.DirectionCenter)
    }

    private fun near(what: String, expected: Int, actual: Dp) =
        assertEquals("$what (design pixels)", expected.toDouble(), actual.value * 2.0, 3.0)

    private fun place(node: SemanticsNodeInteraction, left: Int, top: Int, width: Int? = null, height: Int? = null) {
        val at = node.getUnclippedBoundsInRoot()
        near("left", left, at.left)
        near("top", top, at.top)
        width?.let { near("width", it, at.right - at.left) }
        height?.let { near("height", it, at.bottom - at.top) }
    }

    @Test
    fun `every pair of colours that carries text can be read`() {
        fun contrast(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }
        val pairs = listOf(
            Palette.Text to Palette.Ground, Palette.Text to Palette.Raised,
            Palette.Quiet to Palette.Ground, Palette.Quiet to Palette.Raised,
            Palette.Progress to Palette.Ground, Palette.OnFocus to Palette.Focus,
        ) + Palette.Initials.map { it to Palette.Logo }
        pairs.forEach { (text, ground) ->
            assertTrue("$text on $ground: ${contrast(text, ground)}", contrast(text, ground) >= 4.5f)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `live TV is laid out as designed, also with long names`() {
        store.saved = login
        source.logoOf = { null }
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        repeat(4) { press(Key.DirectionDown) }
        place(screen.onNode(hasText("Search")), 40, 54, 128, 108)
        place(screen.onNode(hasText("Live TV")), 40, 176, 128, 108)
        place(screen.onNode(hasText("Account")), 40, 918, 128, 108)
        place(screen.onNode(hasText("Favourites")), 200, 54, 330, 76)
        place(screen.onNode(hasText("News 1") and hasText("101")), 560, 134, 650, 94)
        place(screen.onNode(hasText("News 2") and hasText("102")), 560, 234, 650, 94)
        val hint = screen.onNodeWithText("Press OK to watch. Hold OK to add to favourites.")
        hint.assertIsDisplayed()
        near("left", 1256, hint.getUnclippedBoundsInRoot().left)
        picture("live-plain")
        library.set(Section.Live, OwnList.Favourites, listOf(
            Item("a", long, 12345), Item("b", "Rødgrød med fløde på åen", 4321), Item("c", "Uden nummer"),
        ))
        press(Key.DirectionLeft)
        goTo("Favourites", Key.DirectionUp)
        press(Key.DirectionCenter)
        focusIsOn(long)
        place(screen.onAllNodes(hasText(long) and hasText("12345")).onFirst(), 560, 134, 650, 94)
        screen.onNodeWithText("Press OK to watch. Hold OK to remove from favourites.").assertIsDisplayed()
        assertWhole("12345")
        assertWhole("4321")
        picture("live-long")
        press(Key.DirectionCenter)
        screen.mainClock.advanceTimeByFrame()
        picture("ladder-short")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the ladder shows what the arrows lead to`() {
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        press(Key.DirectionCenter)
        val nearby = { model.state.value.nearby().let { n -> (n.above + n.below).map { it.name } } }
        assertEquals(listOf("News 59", "News 60", "News 2", "News 3"), nearby())
        press(Key.DirectionDown)
        repeat(3) { press(Key.DirectionDown) }
        assertEquals(listOf("News 3", "News 4", "News 6", "News 7"), nearby())
        val tops = listOf("News 3", "News 4", "News 5", "News 6", "News 7").map {
            screen.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot().top
        }
        assertEquals(tops.sorted(), tops)
        assertWhole("105")
        val step = tops[3] - tops[1] // two rows of 100 and the one being watched, 178
        near("News 4 to News 6", 278, step)
        picture("ladder")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `posters are laid out as designed`() {
        source.nameOf = { if (it == "Film 2") long else it }
        progress.set(Item("1-1", "", kind = Kind.Film), Progress(49 * minute, 90 * minute))
        progress.set(Item("1-5", "", kind = Kind.Film), Progress(90 * minute, 90 * minute))
        open("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        focusIsOn("Film 1")
        val poster = { name: String -> screen.onNode(hasText(name)) }
        place(poster("41 min left"), 584, 146, 228)
        place(poster("Watched"), 584 + 4 * 262, 146, 228)
        place(poster("Film 6"), 584, 146 + 454, 228)
        // The second row is on screen in full, with its captions.
        assertTrue(poster("Film 6").getUnclippedBoundsInRoot().bottom <= 540.dp)
        picture("films")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a film with a long name and plot keeps its buttons on screen`() {
        source.nameOf = { long }
        source.details = Details(
            List(40) { "En meget lang beskrivelse på dansk." }.joinToString(" "), "1999", 95, "7.5",
            "Drama, Komedie, Science Fiction, Eventyr, Familie",
        )
        progress.set(Item("1-1", "", kind = Kind.Film), Progress(73 * minute, 95 * minute))
        open("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        focusIsOn("Resume from 1:13:00")
        listOf("Start over", "Add to favourites").forEach {
            val at = screen.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$it: $at", at.bottom <= 514.dp && at.right <= 760.px)
        }
        assertTrue(screen.onAllNodes(hasText(long)).onFirst().getUnclippedBoundsInRoot().top >= 26.dp)
        picture("film-long")
        press(Key.DirectionDown)
        focusIsOn("Start over")
        press(Key.DirectionRight)
        focusIsOn("Add to favourites")
        press(Key.DirectionCenter)
        focusIsOn("Remove favourite")
        assertEquals(1, library.items(Section.Films, OwnList.Favourites).size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the page of a show with many seasons`() {
        source.details = Details("Folk taler.", "2024", rating = "8.1", genre = "Krimi", seasons = (1..12).map { s ->
            Season(s, (1..9).map { Item("$s-$it", "Show 1 - S0${s}E0$it - Åben dør $it", it, kind = Kind.Episode, minutes = 47) })
        })
        progress.set(Item("2-1", "", kind = Kind.Episode), Progress(47 * minute, 47 * minute))
        progress.set(Item("2-2", "", kind = Kind.Episode), Progress(29 * minute, 47 * minute))
        open("TV shows")
        focusIsOn("Crime")
        press(Key.DirectionCenter)
        focusIsOn("Show 1")
        press(Key.DirectionCenter)
        focusIsOn("Åben dør 2")
        focusIsOn("18 min left")
        place(screen.onNode(hasText("Åben dør 1")), 720, 278, 1144, 100)
        picture("show")
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        focusIsOn("Season 2")
        repeat(10) { press(Key.DirectionRight) }
        focusIsOn("Season 12")
        press(Key.DirectionRight)
        focusIsOn("Add to favourites")
        press(Key.DirectionCenter)
        focusIsOn("Remove favourite")
        press(Key.DirectionDown)
        focusIsOn("Åben dør 2")
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        focusIsOn("Season 2")
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        focusIsOn("Åben dør 1")
        assertEquals("Season 3", model.state.value.episodes.category?.name)
        press(Key.DirectionLeft)
        focusIsOn("TV shows")
        press(Key.DirectionCenter)
        focusIsOn("Show 1")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the player's panel and the other pages can be read`() {
        FileProvider("sound-10min.m4a").use { provider ->
            source.addressOf = { listOf(Stream("${provider.address}${it.id}.mkv", StreamType.File)) }
            open("TV shows")
            focusIsOn("Crime")
            press(Key.DirectionCenter)
            press(Key.DirectionCenter)
            focusIsOn("Season 1")
            press(Key.DirectionDown)
            focusIsOn("Part 1-1")
            press(Key.DirectionCenter)
            waitFor("playing") { shows("Ends at") }
            press(Key.DirectionDown)
            focusIsOn("Next episode")
            assertFalse(shows("Audio") || shows("Subtitles")) // there is nothing to choose
            assertReadable("Show 1, season 1 episode 1")
            picture("player")
            back()
            back()
        }
        model.openAccount()
        focusIsOn("Back to the lists")
        assertReadable("Log out")
        picture("account")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a film's wide picture is behind the text, with a slanted edge`() {
        val orange = 0xFFFF8000.toInt()
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888).apply { eraseColor(orange) }
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "image/png")
                .body(Buffer().write(png)).build())
            server.start()
            source.details = Details("Folk taler.", backdrop = server.url("/wide.png").toString())
            open("Films")
            focusIsOn("Comedy")
            press(Key.DirectionCenter)
            press(Key.DirectionCenter)
            focusIsOn("Play")
            fun pixel(x: Int, y: Int) = screen.onRoot().captureToImage().toPixelMap()[x, y]
            fun isOrange(x: Int, y: Int) = pixel(x, y).let { it.red > 0.9f && it.blue < 0.1f }
            waitFor("the picture") { isOrange(1500, 500) }
            assertTrue(isOrange(910, 5) && isOrange(775, 1070))
            assertFalse(isOrange(885, 5) || isOrange(750, 1070))
            assertReadable("Folk taler.")
            picture("film-wide")
        }
    }

    /** Numbers must never end in an ellipsis. */
    private fun assertWhole(text: String) {
        screen.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().forEach {
            val layouts = mutableListOf<TextLayoutResult>()
            it.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            assertFalse("'$text' is cut off", layouts.single().isLineEllipsized(0))
        }
    }

    @Test
    fun `titles lose what the page already says`() {
        fun title(name: String, number: Int? = 3) = episodeTitle("Cabin", Item("1", name, number))
        assertEquals("No signal", title("Cabin - S02E03 - No signal"))
        assertEquals("No signal", title("cabin s02 e03: No signal"))
        assertEquals("Episode 3", title("Cabin - S02E03"))
        assertEquals("Cabin", title("Cabin", null))
        assertEquals("Cabins", title("Cabins"))
        assertEquals("24 hours", title("24 hours"))
    }
}
