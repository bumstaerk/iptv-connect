package com.iptvconnect.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.iptvconnect.tv.Screen
import com.iptvconnect.tv.data.OwnList
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
class SearchTest : ScreenTest() {
    private val all = Category("all", "Everything")

    private fun open() {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionLeft)
        goTo("Search", Key.DirectionUp)
        press(Key.DirectionCenter)
        screen.waitForIdle()
    }

    private fun type(text: String) {
        screen.onNode(hasSetTextAction()).performTextInput(text)
        waitFor("the answer") { model.state.value.search.answered.endsWith(text) }
    }

    private fun shown(section: Section) = model.state.value.search.items(section).map { it.name }

    @Test
    fun `finds channels, films and shows, and fetches each list once`() {
        open()
        source.listRequests.clear()
        type("1")
        assertTrue(shown(Section.Live).first().startsWith("Everything"))
        screen.onNode(hasSetTextAction()).performTextReplacement("film 12")
        waitFor("the film") { shown(Section.Films) == listOf("Film 12") }
        assertEquals(emptyList<String>(), shown(Section.Shows))
        assertTrue(shows("Films"))
        assertFalse(shows("TV shows 1"))
        // Fetched when the search opened, one after another, and not again.
        assertEquals(emptyList<String>(), source.listRequests)
        back()
        back()
        assertEquals(Screen.Browse, model.state.value.screen)
        press(Key.DirectionLeft)
        goTo("Search", Key.DirectionUp)
        press(Key.DirectionCenter)
        assertEquals(emptyList<String>(), source.listRequests.filter { it.endsWith("all") })
        assertEquals("", model.state.value.search.query)
    }

    @Test
    fun `the arrows lead through the results and back, and Back returns to the one opened`() {
        open()
        type("film")
        press(Key.DirectionDown)
        focusIsOn("Film 1")
        repeat(7) { press(Key.DirectionRight) }
        focusIsOn("Film 8")
        press(Key.DirectionCenter)
        focusIsOn("Play")
        assertEquals("Film 8", model.state.value.opened?.name)
        back()
        focusIsOn("Film 8")
        assertEquals(Screen.Search, model.state.value.screen)
        press(Key.DirectionUp)
        assertTrue(screen.onAllNodes(hasSetTextAction() and androidx.compose.ui.test.isFocused())
            .fetchSemanticsNodes().isNotEmpty())
        press(Key.DirectionLeft)
        focusIsOn("Search")
        goTo("Films", Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(Screen.Browse, model.state.value.screen)
        assertFalse(model.state.value.searching)
    }

    @Test
    fun `while watching a channel found here, the arrows go through what was found`() {
        open()
        type("everything 5")
        press(Key.DirectionDown)
        focusIsOn("Everything 5")
        press(Key.DirectionCenter)
        assertEquals("Everything 5", model.state.value.playing?.name)
        press(Key.DirectionDown)
        assertEquals("Everything 50", model.state.value.playing?.name)
        back()
        focusIsOn("Everything 50")
        // The list this was opened from is untouched.
        assertEquals(null, model.state.value.browse.item)
    }

    @Test
    fun `holding OK makes a channel a favourite`() {
        open()
        type("everything 7")
        press(Key.DirectionDown)
        focusIsOn("Everything 7")
        assertTrue(shows("Hold OK to add to favourites."))
        holdOk()
        assertEquals(
            listOf("Everything 7"),
            library.items(Section.Live, OwnList.Favourites).map { it.name },
        )
        assertTrue(shows("Hold OK to remove from favourites."))
        assertEquals(Screen.Search, model.state.value.screen)
    }

    @Test
    fun `uses the saved lists, says what went wrong and tries again`() {
        store.saved = login
        cache.save(Section.Live, listOf(Category("1", "News")))
        cache.save(Section.Live, all, listOf(Item("9", "Saved news", 9)))
        source.failure = SourceException(SourceException.Reason.Timeout)
        launch()
        focusIsOn("News")
        press(Key.DirectionLeft)
        goTo("Search", Key.DirectionUp)
        press(Key.DirectionCenter)
        type("news")
        assertEquals(listOf("Saved news"), shown(Section.Live))
        assertTrue(shows("Can't search the films."))
        source.failure = null
        press(Key.DirectionDown)
        focusIsOn("Try again")
        press(Key.DirectionCenter)
        waitFor("films to be searchable") { model.state.value.search.failed.isEmpty() }
        assertFalse(shows("Can't search"))
        assertTrue("focus must be somewhere: ${describe()}", hasFocus())
    }

    private fun hasFocus() =
        screen.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `says so when there is nothing`() {
        open()
        assertTrue(shows("Type at least two letters"))
        type("qqq")
        assertTrue(shows("Nothing found for “qqq”."))
        press(Key.DirectionDown)
        assertTrue(hasFocus())
    }

    @Test
    fun `logging out forgets what was searched`() {
        open()
        type("film")
        press(Key.DirectionLeft)
        goTo("Account", Key.DirectionDown)
        press(Key.DirectionCenter)
        goTo("Log out", Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(Screen.Login, model.state.value.screen)
        assertFalse(model.state.value.searching)
        assertEquals("", model.state.value.search.query)
        assertTrue(guide.discarded)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `looks like the rest of the app`() {
        source.nameOf = { if (it == "Film 12") "Film 12 Ærø Østersøens Åbne Kanal for Meget Lange Navne" else it }
        open()
        assertReadable("Channels, films and TV shows")
        picture("search-empty")
        type("1")
        press(Key.DirectionDown)
        picture("search")
        press(Key.DirectionDown)
        assertEquals(Kind.Film, model.state.value.search.items(Section.Films).first().kind)
        picture("search-films")
    }
}
