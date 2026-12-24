package com.iptvconnect.tv.ui

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.Dp
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.Nearby
import com.iptvconnect.tv.Special
import com.iptvconnect.tv.data.OwnList
import com.iptvconnect.tv.data.PrivateLibrary
import com.iptvconnect.tv.data.PrivateLoginStore
import com.iptvconnect.tv.data.PrivateProgressStore
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Season
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import com.iptvconnect.tv.xtream.XtreamLogin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalTestApi::class)
class OwnListsTest : ScreenTest() {
    private val minute = 60_000L

    private fun names(section: Section, list: OwnList) = library.items(section, list).map { it.name }

    private fun open(section: String) {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionLeft)
        goTo(section, Key.DirectionDown)
        press(Key.DirectionCenter)
    }

    @Test
    fun `holding OK adds and removes a favourite, and focus moves on`() {
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        assertTrue(shows("Hold OK to add to favourites."))
        holdOk()
        assertEquals(listOf("News 1"), names(Section.Live, OwnList.Favourites))
        focusIsOn("News 1") // and it isn't playing
        assertTrue(shows("Hold OK to remove from favourites."))
        repeat(2) {
            press(Key.DirectionDown)
            holdOk()
        }
        press(Key.DirectionLeft)
        goTo("Favourites", Key.DirectionUp)
        press(Key.DirectionCenter)
        focusIsOn("News 3") // the newest first
        press(Key.DirectionDown)
        holdOk()
        focusIsOn("News 1")
        holdOk()
        focusIsOn("News 3")
        holdOk()
        assertTrue(shows("No favourites yet."))
        focusIsOn("Favourites")
        assertTrue(library.saved.values.all { it.isEmpty() })
    }

    @Test
    fun `the app opens at the favourites once there are any`() {
        store.saved = login
        library.add(Section.Live, OwnList.Favourites, Item("1-7", "News 7", 107))
        launch()
        focusIsOn("Favourites")
    }

    @Test
    fun `a channel is recent after a while, and the list keeps still while switching in it`() {
        FileProvider("sound-10min.m4a").use { provider ->
            source.addressOf = { listOf(Stream("${provider.address}${it.id}.ts", StreamType.File)) }
            store.saved = login
            library.set(
                Section.Live, OwnList.Recent, listOf(Item("1-5", "News 5"), Item("1-6", "News 6")),
            )
            launch()
            focusIsOn("Recent")
            press(Key.DirectionCenter)
            focusIsOn("News 5")
            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            waitFor("watched") { names(Section.Live, OwnList.Recent).first() == "News 6" }
            // The order on screen has not changed, so up still leads back.
            press(Key.DirectionUp)
            assertEquals("News 5", model.state.value.playing?.name)
            press(Key.DirectionDown)
            back()
            focusIsOn("News 6")
            assertEquals(listOf("News 6", "News 5"), model.state.value.browse.list.map { it.name })
        }
    }

    @Test
    fun `new films come from everything, newest first`() {
        source.size = 500
        open("Films")
        focusIsOn("Comedy")
        goTo("New", Key.DirectionUp)
        press(Key.DirectionCenter)
        focusIsOn("Film 500")
        assertEquals(120, model.state.value.browse.list.size)
        assertEquals(listOf("Films all"), source.listRequests)
        // Seeing everything also tells how much is in each category.
        assertEquals(166, model.state.value.browse.counts["1"])
        assertEquals(334, model.state.value.browse.counts["2"])
        // Once more from the saved list, without a request.
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        focusIsOn("Film 500")
        assertEquals(1, source.listRequests.size)
    }

    @Test
    fun `what was started can be continued, until it is finished`() {
        open("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        focusIsOn("Film 1")
        val film = model.state.value.browse.list[2]
        model.saveProgress(film, 5 * minute, 90 * minute)
        assertEquals(listOf("Film 3"), names(Section.Films, OwnList.Continue))
        press(Key.DirectionLeft)
        goTo("Continue", Key.DirectionUp)
        press(Key.DirectionCenter)
        focusIsOn("Film 3")
        focusIsOn("85 min left")
        model.saveProgress(film, 89 * minute, 90 * minute)
        assertEquals(emptyList<String>(), names(Section.Films, OwnList.Continue))
    }

    @Test
    fun `a show stays under Continue until its last episode`() {
        open("TV shows")
        focusIsOn("Crime")
        press(Key.DirectionCenter)
        focusIsOn("Show 1")
        press(Key.DirectionCenter)
        focusIsOn("Season 1")
        val parts = { (model.state.value.details as Load.Ready).value.seasons.flatMap { it.episodes } }
        model.saveProgress(parts().first(), 45 * minute, 45 * minute)
        assertEquals(listOf("Show 1"), names(Section.Shows, OwnList.Continue))
        model.saveProgress(parts().last(), 45 * minute, 45 * minute)
        assertEquals(emptyList<String>(), names(Section.Shows, OwnList.Continue))
    }

    @Test
    fun `an upgrade from 0_3 keeps the login and the watch progress`() {
        val context: Context = RuntimeEnvironment.getApplication()
        // Exactly what version 0.3.0 wrote.
        context.getSharedPreferences("login", Context.MODE_PRIVATE).edit()
            .putString("server", "http://tv.example").putString("username", "demo")
            .putString("password", "pass1").commit()
        context.getSharedPreferences("progress", Context.MODE_PRIVATE).edit()
            .putString("Film:1-4", "600000/5400000").putString("Film:1-5", "5400000/5400000")
            .putString("Episode:12", "60000/120000").commit()
        assertEquals(XtreamLogin("http://tv.example", "demo", "pass1"), PrivateLoginStore(context).load())
        val kept = PrivateProgressStore(context)
        assertEquals(Progress(600_000, 5_400_000), kept.get(Item("1-4", "", kind = Kind.Film)))
        assertEquals(Progress(60_000, 120_000), kept.get(Item("12", "", kind = Kind.Episode)))
        assertEquals(setOf("1-4"), kept.unfinishedFilms())

        // The film turns up under Continue as soon as a list says what it is.
        progress.set(Item("1-4", "", kind = Kind.Film), Progress(600_000, 5_400_000))
        open("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        focusIsOn("Film 1")
        assertEquals(listOf("Film 4"), names(Section.Films, OwnList.Continue))
        assertTrue(shows("80 min left"))
    }

    @Test
    fun `own lists survive a restart and end with the login`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val film = Item("9", "Ærø \"å\"", 3, "http://img.example/a.jpg", Kind.Film, "mkv", "1999")
        PrivateLibrary(context).add(Section.Films, OwnList.Favourites, film)
        assertEquals(listOf(film), PrivateLibrary(context).items(Section.Films, OwnList.Favourites))
        repeat(30) { PrivateLibrary(context).add(Section.Live, OwnList.Recent, Item("$it", "C$it")) }
        assertEquals(20, PrivateLibrary(context).items(Section.Live, OwnList.Recent).size)
        PrivateLibrary(context).clear()
        assertTrue(PrivateLibrary(context).items(Section.Films, OwnList.Favourites).isEmpty())

        store.saved = login
        launch()
        library.add(Section.Films, OwnList.Favourites, film)
        progress.set(film, Progress(1, 2))
        model.connect(login.copy(password = "new"))
        screen.waitForIdle()
        assertEquals(1, library.saved.size) // the same account
        assertEquals(1, progress.saved.size)
        model.connect(login.copy(username = "other"))
        screen.waitForIdle()
        assertTrue(library.saved.isEmpty() && progress.saved.isEmpty())
        library.add(Section.Films, OwnList.Favourites, film)
        model.logOut()
        assertTrue(library.saved.isEmpty())
    }

    @Test
    fun `refreshing also makes the other sections fetch again`() {
        open("Films")
        focusIsOn("Comedy")
        press(Key.DirectionCenter)
        focusIsOn("Film 1")
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        goTo("Live TV", Key.DirectionUp)
        press(Key.DirectionCenter)
        focusIsOn("News")
        Thread.sleep(5) // the lists are told apart by the clock
        model.refresh()
        model.openSection(Section.Films)
        screen.waitForIdle()
        model.openCategory(model.state.value.browse.category!!)
        screen.waitForIdle()
        assertEquals(listOf("Films 1", "Films 1"), source.listRequests)
    }

    @Test
    fun `a short list has no channel twice in the ladder`() {
        store.saved = login
        val expected = mapOf(1 to 0, 2 to 1, 3 to 2, 4 to 3, 5 to 4, 6 to 4)
        launch()
        expected.forEach { (size, others) ->
            library.set(Section.Live, OwnList.Favourites, (1..size).map { Item("$it", "C$it") })
            model.openCategory(Special.Favourites)
            model.play(model.state.value.browse.list.first())
            val nearby: Nearby = model.state.value.nearby()
            val shown = nearby.above + nearby.below
            assertEquals("$size channels", others, shown.size)
            assertEquals(shown.distinct(), shown)
            assertFalse(shown.any { it.id == "1" })
            model.stopPlaying()
        }
    }
}
