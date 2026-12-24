package com.iptvconnect.tv.ui

import android.provider.Settings
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.data.OwnList
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
class ProgrammesTest : ScreenTest() {
    private val minute = 60_000L
    private val now = System.currentTimeMillis()

    private val provider = FileProvider("sound-10min.m4a")

    @After
    fun stop() = provider.close()

    @Before
    fun clock() {
        source.addressOf = { listOf(Stream("${provider.address}${it.id}.ts", StreamType.File)) }
        Settings.System.putString(screen.activity.contentResolver, Settings.System.TIME_12_24, "24")
    }

    /** On for 30 of 50 minutes, with two more to come. */
    private fun evening(name: String) = listOf(
        Programme("$name now", now - 30 * minute, now + 20 * minute),
        Programme("$name next", now + 20 * minute, now + 60 * minute),
        Programme("$name after that", now + 60 * minute, now + 90 * minute),
        Programme("$name much later", now + 90 * minute, now + 120 * minute),
    )

    private fun openNews() {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionCenter)
        focusIsOn("News 1")
    }

    @Test
    fun `shows what is on from the guide, without asking about every channel`() {
        source.guideOf = { if (it == 3) null else "c$it" }
        source.guide = { found -> (1..60).forEach { n -> evening("P$n").forEach { found("c$n", it) } } }
        openNews()
        waitFor("programmes") { shows("P2 now") && shows("P5 now") }
        assertTrue(shows("P1 next") && shows("P1 after that"))
        assertFalse(shows("P1 much later"))
        assertTrue(shows("20 min left") || shows("19 min left"))
        assertFalse(shows("P3 now"))
        press(Key.DirectionDown)
        waitFor("the next channel") { shows("P2 next") }
        assertEquals(1, source.guideRequests)
        assertEquals(emptyList<String>(), source.asked)
    }

    @Test
    fun `asks about a channel the guide doesn't have, once, when the remote rests on it`() {
        source.programmes = mapOf("1-4" to evening("P4"))
        openNews()
        repeat(3) { press(Key.DirectionDown) }
        focusIsOn("News 4")
        waitFor("its programme") { shows("P4 next") }
        assertTrue("passed channels aren't asked about: ${source.asked}", source.asked.count { it != "1-1" } == 1)
        press(Key.DirectionDown)
        waitFor("the answer") { "1-5" in source.asked }
        press(Key.DirectionUp)
        waitFor("a while") { shows("P4 next") }
        press(Key.DirectionDown)
        screen.mainClock.advanceTimeBy(2_000)
        assertEquals(1, source.asked.count { it == "1-5" })
        assertEquals(1, source.asked.count { it == "1-4" })
    }

    @Test
    fun `without programme info there are no empty lines, and failing is no news`() {
        source.guide = { throw SourceException(SourceException.Reason.ServerError, 404) }
        openNews()
        waitFor("the attempt") { source.guideRequests == 1 && "1-1" in source.asked }
        assertFalse(shows("min left"))
        assertFalse(shows(" to 2"))
        assertTrue(shows("Press OK to watch."))
        assertFalse(shows("Try again"))
    }

    @Test
    fun `the guide is not fetched while something plays, and again when it is over`() {
        val slow = CompletableDeferred<Unit>()
        var cancelled = false
        source.guideOf = { "c$it" }
        source.guide = { found ->
            evening("P2").forEach { found("c2", it) }
            try { slow.await() } catch (e: Throwable) { cancelled = true; throw e }
        }
        openNews()
        waitFor("the download") { source.guideRequests == 1 }
        press(Key.DirectionCenter)
        waitFor("the player") { cancelled }
        // What had come in is shown, without a request.
        waitFor("a neighbour's programme") { shows("P2 now") }
        val asked = source.asked.size
        press(Key.DirectionDown)
        waitFor("the programme being watched") { shows("min left") }
        assertEquals(1, source.guideRequests)
        assertEquals(asked, source.asked.size)
        back()
        waitFor("a second attempt") { source.guideRequests == 2 }
    }

    @Test
    fun `a guide from this morning is not fetched again, but refreshing does`() {
        source.guideOf = { "c$it" }
        guide.saved["c1"] = evening("P1")
        guide.completed = now - 60 * minute
        openNews()
        waitFor("the programme") { shows("P1 now") }
        assertEquals(0, source.guideRequests)
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        goTo("Account", Key.DirectionDown)
        press(Key.DirectionCenter)
        goTo("Refresh the lists", Key.DirectionRight)
        press(Key.DirectionCenter)
        waitFor("a fresh guide") { source.guideRequests == 1 }
    }

    @Test
    fun `favourites from version 0_4 learn their name in the guide`() {
        source.guideOf = { "c$it" }
        guide.saved["c2"] = evening("P2")
        guide.completed = now
        library.set(Section.Live, OwnList.Favourites, listOf(Item("1-2", "News 2", 102)))
        store.saved = login
        launch()
        focusIsOn("Favourites")
        goTo("News", Key.DirectionDown)
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        assertEquals("c2", library.items(Section.Live, OwnList.Favourites).single().guide)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `programmes are drawn as designed`() {
        source.guideOf = { "c$it" }
        guide.completed = now
        (1..60).forEach { guide.saved["c$it"] = evening("Programme $it") }
        guide.saved["c4"] = evening("Et meget langt program med et navn, der bliver ved og ved og ikke vil slutte")
        openNews()
        repeat(4) { press(Key.DirectionDown) }
        waitFor("the programme") { shows("Programme 5 next") }
        assertReadable("News 6")
        picture("programmes")
        press(Key.DirectionUp)
        waitFor("the long one") { shows("min left") }
        picture("programmes-long")
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        waitFor("the ladder") { shows("Programme 6 now") }
        picture("programmes-ladder")
    }
}
