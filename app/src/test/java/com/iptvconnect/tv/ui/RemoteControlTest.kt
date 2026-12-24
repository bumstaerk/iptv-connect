package com.iptvconnect.tv.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvconnect.tv.AppViewModel
import com.iptvconnect.tv.Screen
import com.iptvconnect.tv.data.LoginStore
import com.iptvconnect.tv.data.PrivateLoginStore
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import com.iptvconnect.tv.xtream.XtreamLogin
import java.io.File
import java.time.Duration
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/** Drives the real screens with remote-control keys only, on simulated Android 14. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = Application::class)
class RemoteControlTest {
    @get:Rule
    val screen = createAndroidComposeRule<ComponentActivity>()

    private val login = XtreamLogin("http://tv.example", "demo", "pass1")
    private val store = object : LoginStore {
        var saved: XtreamLogin? = null
        override fun load() = saved
        override fun save(login: XtreamLogin) { saved = login }
    }
    private val source = FakeSource()
    private lateinit var model: AppViewModel

    private class FakeSource : ChannelSource {
        var failure: SourceException? = null
        var streams = emptyList<Stream>()
        override suspend fun connect() { failure?.let { throw it } }
        override suspend fun categories(): List<Category> {
            failure?.let { throw it }
            return listOf(Category("1", "News"), Category("2", "Sport"))
        }
        override suspend fun channels(category: Category) =
            (1..60).map { Channel("${category.id}-$it", "${category.name} $it") }
        override suspend fun streams(channel: Channel) = streams
    }

    @Before
    fun useRemote() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    private fun launch() {
        model = AppViewModel(store) { source }
        screen.setContent { App(model) }
        screen.waitForIdle()
    }

    private fun press(key: Key) {
        screen.onRoot().performKeyInput { pressKey(key) }
        screen.waitForIdle()
    }

    private fun back() {
        screen.runOnUiThread { screen.activity.onBackPressedDispatcher.onBackPressed() }
        screen.waitForIdle()
    }

    private fun focusIsOn(text: String) {
        screen.waitUntil(5_000) {
            screen.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes().size == 1
        }
    }

    @Test
    fun `typing a login leads to the categories`() {
        launch()
        val fields = listOf("Server address", "Username", "Password")
        fields.zip(listOf(login.server, login.username, login.password)).forEach { (label, text) ->
            screen.onNode(hasContentDescription(label)).assertIsFocused().performTextInput(text)
            press(Key.DirectionDown)
        }
        focusIsOn("Connect")
        press(Key.DirectionCenter)
        focusIsOn("News")
        assertEquals(login, store.saved)
    }

    /** Draws the screen for real and compares the brightest and darkest pixel of a text. */
    private fun assertReadable(text: String) {
        val pixels = screen.onNodeWithText(text).assertIsDisplayed().captureToImage().toPixelMap()
        val light = (0 until pixels.width).flatMap { x ->
            (0 until pixels.height).map { y -> pixels[x, y].luminance() }
        }
        val contrast = (light.max() + 0.05f) / (light.min() + 0.05f)
        assertTrue("'$text' has a contrast of only $contrast", contrast >= 7f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `field labels stay readable when empty, focused and filled`() {
        launch()
        // Written to the build folder so the simulated screen can be looked at.
        val picture = screen.onRoot().captureToImage().asAndroidBitmap()
        File("build/login-screen.png").outputStream().use {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val labels = listOf("Server address", "Username", "Password")
        val all = labels + "Example: http://example.com:8080"
        all.forEach(::assertReadable)
        labels.forEach { label ->
            screen.onNode(hasContentDescription(label)).assertIsFocused().performTextInput("abc")
            all.forEach(::assertReadable)
            press(Key.DirectionDown)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `plain messages are readable`() {
        store.saved = login
        launch()
        assertReadable("Choose a category.")
    }

    @Test
    fun `the label stays in view when the keyboard leaves little room`() {
        screen.setContent {
            Box(Modifier.height(200.dp)) { LoginScreen(null, false, null) {} }
        }
        screen.waitForIdle()
        fun check(label: String) {
            screen.onNode(hasContentDescription(label)).assertIsFocused()
            val top = screen.onNodeWithText(label).getUnclippedBoundsInRoot().top
            val bottom = screen.onNode(hasContentDescription(label)).getUnclippedBoundsInRoot().bottom
            assertTrue("$label is cut off: $top to $bottom", top >= 0.dp && bottom <= 200.dp)
        }
        check("Server address")
        press(Key.DirectionDown)
        check("Username")
        press(Key.DirectionDown)
        check("Password")
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        check("Password")
        press(Key.DirectionUp)
        check("Username")
        press(Key.DirectionUp)
        check("Server address")
    }

    @Test
    fun `a refused login is explained and not saved`() {
        source.failure = SourceException(SourceException.Reason.LoginRejected)
        launch()
        model.connect(login)
        screen.waitForIdle()
        screen.onNodeWithText("The server did not accept this username and password.")
            .assertIsDisplayed()
        assertEquals(null, store.saved)
    }

    @Test
    fun `browse, play and come back to the same channel`() {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionDown)
        focusIsOn("Sport")
        press(Key.DirectionCenter)
        focusIsOn("Sport 1")
        repeat(30) { press(Key.DirectionDown) }
        focusIsOn("Sport 31")
        press(Key.DirectionCenter)
        assertEquals(Screen.Player, model.state.value.screen)
        back()
        focusIsOn("Sport 31")
        back()
        focusIsOn("Sport")
        assertTrue(!screen.activity.isFinishing)
        back()
        assertTrue(screen.activity.isFinishing)
    }

    @Test
    fun `left and right move between the lists`() {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        press(Key.DirectionLeft)
        focusIsOn("News")
        press(Key.DirectionRight)
        focusIsOn("News 1")
    }

    @Test
    fun `a failed list can be retried`() {
        store.saved = login
        source.failure = SourceException(SourceException.Reason.Timeout)
        launch()
        screen.onNodeWithText("The server took too long to answer.").assertIsDisplayed()
        focusIsOn("Try again")
        source.failure = null
        press(Key.DirectionCenter)
        focusIsOn("News")
    }

    @Test
    fun `changing the login can be abandoned`() {
        store.saved = login
        launch()
        focusIsOn("News")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        focusIsOn("Change login")
        press(Key.DirectionCenter)
        assertEquals(Screen.Login, model.state.value.screen)
        back()
        focusIsOn("News")
    }

    @Test
    fun `a channel that is missing says so and both formats were tried`() {
        MockWebServer().use { server ->
            repeat(10) { server.enqueue(MockResponse.Builder().code(404).build()) }
            server.start()
            source.streams = listOf(
                Stream(server.url("/a.ts").toString(), StreamType.MpegTs),
                Stream(server.url("/a.m3u8").toString(), StreamType.Hls),
            )
            store.saved = login
            launch()
            press(Key.DirectionCenter)
            focusIsOn("News 1")
            press(Key.DirectionCenter)
            screen.waitUntil(15_000) {
                // The player waits between retries, and simulated time stands still by itself.
                ShadowSystemClock.advanceBy(Duration.ofMillis(100))
                screen.onAllNodes(hasText("HTTP 404", substring = true))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            focusIsOn("Try again")
            assertEquals("/a.ts", server.takeRequest().url.encodedPath)
            assertEquals("/a.m3u8", server.takeRequest().url.encodedPath)
            press(Key.DirectionRight)
            focusIsOn("Back to channels")
            press(Key.DirectionCenter)
            focusIsOn("News 1")
        }
    }

    @Test
    fun `the login is kept between starts`() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PrivateLoginStore(context).save(login)
        assertEquals(login, PrivateLoginStore(context).load())
    }
}
