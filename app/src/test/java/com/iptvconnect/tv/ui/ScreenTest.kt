package com.iptvconnect.tv.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvconnect.tv.AppViewModel
import com.iptvconnect.tv.data.DiskChannelCache
import com.iptvconnect.tv.data.LoginStore
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.data.ProgressStore
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Season
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.xtream.XtreamLogin
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** The real screens on simulated Android 14, driven with remote-control keys only. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = Application::class)
abstract class ScreenTest {
    @get:Rule
    val screen = createAndroidComposeRule<ComponentActivity>()

    protected val login = XtreamLogin("http://tv.example", "demo", "pass1")
    protected class MemoryStore : LoginStore {
        var saved: XtreamLogin? = null
        override fun load() = saved
        override fun save(login: XtreamLogin) { saved = login }
        override fun clear() { saved = null }
    }
    protected val store = MemoryStore()
    protected val source = FakeSource()

    @get:Rule
    val folder = TemporaryFolder()
    protected val cache by lazy { DiskChannelCache(folder.root.resolve("lists")) }
    protected lateinit var model: AppViewModel

    protected class FakeSource : ChannelSource {
        var failure: SourceException? = null
        var detailsFailure: SourceException? = null
        var size = 60
        var logoOf: (Int) -> String? = { null }
        var addressOf: (Item) -> List<Stream> = { emptyList() }
        var channelRequests = 0

        override var sections = listOf(Section.Live, Section.Films, Section.Shows)

        override suspend fun connect() { failure?.let { throw it } }

        override suspend fun categories(section: Section): List<Category> {
            failure?.let { throw it }
            return when (section) {
                Section.Live -> listOf(Category("1", "News"), Category("2", "Sport"))
                Section.Films -> listOf(Category("1", "Comedy"), Category("2", "Drama"))
                Section.Shows -> listOf(Category("1", "Crime"))
            }
        }

        override suspend fun items(section: Section, category: Category): List<Item> {
            failure?.let { throw it }
            return when (section) {
                Section.Live -> {
                    channelRequests++
                    (1..size).map {
                        Item("${category.id}-$it", "${category.name} $it", 100 + it, logoOf(it))
                    }
                }
                Section.Films -> (1..size).map {
                    Item("${category.id}-$it", "Film $it", null, logoOf(it), Kind.Film, "mkv")
                }
                Section.Shows -> (1..3).map { Item("$it", "Show $it", kind = Kind.Show) }
            }
        }

        override suspend fun details(item: Item): Details {
            detailsFailure?.let { throw it }
            return if (item.kind == Kind.Film) {
                Details("Somebody loses a hat.", "1999", 95, "7.5", "Comedy")
            } else {
                Details("People talk.", seasons = (1..2).map { season ->
                    Season(season, (1..3).map {
                        Item("$season$it", "Part $season-$it", it, kind = Kind.Episode)
                    })
                })
            }
        }

        override suspend fun streams(item: Item) = addressOf(item)
    }

    protected class MemoryProgress : ProgressStore {
        val saved = mutableMapOf<String, Progress>()
        override fun get(item: Item) = saved["${item.kind} ${item.id}"]
        override fun set(item: Item, progress: Progress) {
            saved["${item.kind} ${item.id}"] = progress
        }
        override fun clear() = saved.clear()
    }
    protected val progress = MemoryProgress()

    @Before
    fun useRemote() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    protected fun launch() {
        model = AppViewModel(store, progress, { cache }, Dispatchers.Unconfined) { source }
        screen.setContent { App(model) }
        screen.waitForIdle()
    }

    protected fun press(key: Key) {
        screen.onRoot().performKeyInput { pressKey(key) }
        screen.waitForIdle()
    }

    protected fun back() {
        screen.runOnUiThread { screen.activity.onBackPressedDispatcher.onBackPressed() }
        screen.waitForIdle()
    }

    protected fun focusIsOn(text: String) {
        try {
            screen.waitUntil(5_000) {
                screen.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes().size == 1
            }
        } catch (_: ComposeTimeoutException) {
            throw AssertionError("Focus should be on '$text'. ${describe()}")
        }
    }

    /** What is on screen and has focus, for messages of failing tests. */
    protected fun describe(): String {
        fun texts(matcher: SemanticsMatcher) = screen.onAllNodes(matcher).fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("|") }
        return "Focused: ${texts(isFocused())}, on screen: ${texts(hasText("", substring = true))}"
    }

    /** Goes [key]-wards until [text] has focus, as a person would. */
    protected fun goTo(text: String, key: Key) {
        repeat(20) {
            val there = screen.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes()
            if (there.isNotEmpty()) return
            press(key)
        }
        focusIsOn(text)
    }

    protected fun shows(text: String) =
        screen.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** For what depends on the player: simulated time stands still by itself. */
    protected fun waitFor(what: String, condition: () -> Boolean) = try {
        screen.waitUntil(what, 15_000) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(50))
            screen.waitForIdle() // delivers what the player has to say
            condition()
        }
    } catch (_: ComposeTimeoutException) {
        throw AssertionError("Waited for $what. ${describe()}")
    }

    /** Draws the screen for real and compares the brightest and darkest pixel of a text. */
    protected fun assertReadable(text: String) {
        val pixels = screen.onNodeWithText(text).assertIsDisplayed().captureToImage().toPixelMap()
        val light = (0 until pixels.width).flatMap { x ->
            (0 until pixels.height).map { y -> pixels[x, y].luminance() }
        }
        val contrast = (light.max() + 0.05f) / (light.min() + 0.05f)
        assertTrue("'$text' has a contrast of only $contrast", contrast >= 7f)
    }
}
