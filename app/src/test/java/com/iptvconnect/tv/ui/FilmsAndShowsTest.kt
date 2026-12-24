package com.iptvconnect.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import com.iptvconnect.tv.Screen
import com.iptvconnect.tv.data.PrivateProgressStore
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
class FilmsAndShowsTest : ScreenTest() {
    private val minute = 60_000L

    private fun openSection(name: String) {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionLeft)
        focusIsOn("Live TV")
        goTo(name, Key.DirectionDown)
        press(Key.DirectionCenter)
    }

    private fun picture(name: String) = File("build/$name.png").outputStream().use {
        screen.onRoot().captureToImage().asAndroidBitmap()
            .compress(Bitmap.CompressFormat.PNG, 100, it)
    }

    private fun serve(provider: FileProvider) {
        source.addressOf = { listOf(Stream("${provider.address}${it.id}.mkv", StreamType.File)) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `from the menu to a film's page and back to its poster`() {
        openSection("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        focusIsOn("Film 1")
        press(Key.DirectionRight)
        focusIsOn("Film 2")
        repeat(5) { press(Key.DirectionDown) }
        focusIsOn("Film 22")
        repeat(2) { press(Key.DirectionUp) }
        focusIsOn("Film 14")
        repeat(2) { press(Key.DirectionDown) }
        picture("films")
        press(Key.DirectionCenter)
        focusIsOn("Play")
        assertTrue(shows("1999  ·  1 h 35 min  ·  Rating 7.5  ·  Comedy"))
        assertReadable("Somebody loses a hat.")
        picture("film")
        back()
        focusIsOn("Film 22")
        back()
        focusIsOn("Comedy")
        // Live TV is still where it was.
        press(Key.DirectionLeft)
        goTo("Live TV", Key.DirectionUp)
        press(Key.DirectionCenter)
        focusIsOn("News")
    }

    @Test
    fun `tens of thousands of films`() {
        source.size = 30_000
        openSection("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        focusIsOn("Film 1")
        model.open(model.state.value.browse.list[24_998])
        focusIsOn("Play")
        back()
        focusIsOn("Film 24999")
    }

    @Test
    fun `a source with channels only has no films or shows`() {
        source.sections = listOf(Section.Live)
        store.saved = login
        launch()
        focusIsOn("News")
        assertFalse(shows("Films") || shows("TV Shows"))
    }

    @Test
    fun `a film can be played when its description fails to load`() {
        source.detailsFailure = SourceException(SourceException.Reason.Timeout)
        openSection("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        focusIsOn("Play")
        assertTrue(shows("No description."))
        press(Key.DirectionCenter)
        assertEquals(Screen.Player, model.state.value.screen)
    }

    @Test
    fun `a film resumes, skips, pauses and remembers`() {
        FileProvider("sound-10min.m4a").use { provider ->
            serve(provider)
            val film = Item("1-1", "Film 1", null, null, Kind.Film, "mkv")
            progress.set(film, Progress(3 * minute, 10 * minute))
            openSection("Films")
            focusIsOn("Comedy")
            press(Key.DirectionCenter)
            press(Key.DirectionCenter)
            focusIsOn("Resume from 3:00")
            press(Key.DirectionCenter)
            waitFor("resumed") { shows("3:0") && shows("/ 10:00") }
            // The simulated TV has no decoders, so this doubles as the test for missing sound.
            assertTrue(shows("No sound: this TV can't play this file's audio format (AAC)."))

            press(Key.DirectionCenter)
            assertTrue(shows("Paused"))
            repeat(6) { press(Key.DirectionRight) }
            waitFor("skipped") { shows("4:0") }
            press(Key.DirectionCenter)
            waitFor("the controls to hide") { !shows("Film 1") }
            press(Key.DirectionUp) // must not change channel, but open the menu
            focusIsOn("Start over")
            assertTrue(describe(), Regex("4:[01]\\d / 10:00").containsMatchIn(describe()))
            back()
            assertEquals(Screen.Player, model.state.value.screen)
            press(Key.DirectionLeft)
            assertTrue(describe(), Regex("(3:5|4:0)\\d / 10:00").containsMatchIn(describe()))
            val shown = Regex("\\d:\\d\\d(?= / )").find(describe())!!.value
            back() // at once, before the player has jumped
            assertEquals(Screen.Details, model.state.value.screen)
            waitFor("the new position") { shows("Resume from $shown") }
            assertEquals(600_000.0, progress.get(film)!!.duration.toDouble(), 1_000.0)
            waitFor("closed") { provider.connected == 0 }
            assertEquals("${provider.starts}", 1, provider.mostAtOnce)
        }
    }

    @Test
    fun `an episode leads to the next one, also in the next season`() {
        FileProvider("sound-10min.m4a").use { provider ->
            serve(provider)
            val episode = { id: String -> Item(id, "", kind = Kind.Episode) }
            progress.set(episode("11"), Progress(10 * minute, 10 * minute))
            progress.set(episode("13"), Progress(9 * minute + 20_000, 10 * minute))
            openSection("TV Shows")
            focusIsOn("Crime")
            press(Key.DirectionCenter)
            focusIsOn("Show 1")
            press(Key.DirectionCenter)
            // Straight to the episode that was left unfinished.
            focusIsOn("Part 1-3")
            assertTrue(shows("✓ Watched"))
            assertTrue(shows("1 min left"))
            press(Key.DirectionCenter)
            waitFor("the last part") { shows("9:2") }
            repeat(4) { press(Key.DirectionRight) }
            waitFor("the next season") { model.state.value.playing?.id == "21" }
            assertTrue(progress.get(episode("13"))!!.watched)
            waitFor("playing on") { shows("/ 10:00") && shows("Show 1  ·  Part 2-1") }
            press(Key.DirectionDown)
            focusIsOn("Next episode")
            press(Key.DirectionCenter)
            assertEquals("22", model.state.value.playing?.id)
            back()
            focusIsOn("Part 2-2")
            back()
            focusIsOn("Season 2")
            back()
            focusIsOn("Show 1")
            waitFor("closed") { provider.connected == 0 }
            assertEquals("${provider.starts}", 1, provider.mostAtOnce)
        }
    }

    @Test
    fun `a picture format this TV lacks is named`() {
        FileProvider("h264-ac3.mkv").use { provider ->
            serve(provider)
            openSection("Films")
            focusIsOn("Comedy")
            press(Key.DirectionCenter)
            press(Key.DirectionCenter)
            focusIsOn("Play")
            press(Key.DirectionCenter)
            waitFor("message") { shows("This TV can't play this video format (H.264).") }
            focusIsOn("Try again")
            press(Key.DirectionRight)
            focusIsOn("Back")
            press(Key.DirectionCenter)
            focusIsOn("Play")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the page of a show`() {
        progress.set(Item("11", "", kind = Kind.Episode), Progress(10 * minute, 10 * minute))
        progress.set(Item("12", "", kind = Kind.Episode), Progress(4 * minute, 10 * minute))
        openSection("TV Shows")
        focusIsOn("Crime")
        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        focusIsOn("Part 1-2")
        assertReadable("People talk.")
        picture("show")
    }

    @Test
    fun `logging out forgets what was watched`() {
        val saved = PrivateProgressStore(RuntimeEnvironment.getApplication())
        val film = Item("1", "Film", kind = Kind.Film)
        saved.set(film, Progress(5, 10))
        assertEquals(Progress(5, 10), saved.get(film))
        assertNull(saved.get(film.copy(kind = Kind.Episode)))
        saved.clear()
        assertNull(saved.get(film))

        progress.set(film, Progress(5, 10))
        store.saved = login
        launch()
        model.logOut()
        assertTrue(progress.saved.isEmpty())
    }

    @Test
    fun `times are written the usual way`() {
        assertEquals("0:05", clock(5_400))
        assertEquals("12:34", clock(754_000))
        assertEquals("1:02:03", clock(3_723_000))
    }
}
