package com.iptvconnect.tv.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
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
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.xtream.XtreamLogin
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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
        var streams = emptyList<Stream>()
        override suspend fun connect() { failure?.let { throw it } }
        override suspend fun categories(): List<Category> {
            failure?.let { throw it }
            return listOf(Category("1", "News"), Category("2", "Sport"))
        }
        var size = 60
        var logoOf: (Int) -> String? = { null }
        var addressOf: ((Channel) -> List<Stream>)? = null
        var channelRequests = 0
        override suspend fun channels(category: Category): List<Channel> {
            channelRequests++
            failure?.let { throw it }
            return (1..size).map {
                Channel("${category.id}-$it", "${category.name} $it", 100 + it, logoOf(it))
            }
        }
        override suspend fun streams(channel: Channel) = addressOf?.invoke(channel) ?: streams
    }

    @Before
    fun useRemote() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    protected fun launch() {
        model = AppViewModel(store, { cache }, Dispatchers.Unconfined) { source }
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
        screen.waitUntil(5_000) {
            screen.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes().size == 1
        }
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
