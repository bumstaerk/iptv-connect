package com.iptvconnect.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvconnect.tv.Screen
import com.iptvconnect.tv.data.PrivateLoginStore
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import java.io.File
import java.time.Duration
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

@OptIn(ExperimentalTestApi::class)
class RemoteControlTest : ScreenTest() {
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
    fun `the account page is reached from any row and can be left`() {
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        repeat(20) { press(Key.DirectionDown) }
        focusIsOn("News 21")
        press(Key.DirectionLeft)
        focusIsOn("News")
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        while (screen.onAllNodes(isFocused() and hasText("Account")).fetchSemanticsNodes().isEmpty()) {
            press(Key.DirectionDown)
        }
        press(Key.DirectionCenter)
        focusIsOn("Back to channels")
        press(Key.DirectionRight)
        focusIsOn("Change login")
        press(Key.DirectionCenter)
        assertEquals(Screen.Login, model.state.value.screen)
        back()
        assertEquals(Screen.Browse, model.state.value.screen)
        assertEquals(login, store.saved)
    }

    @Test
    fun `logging out forgets everything`() {
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        model.openAccount()
        focusIsOn("Back to channels")
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        focusIsOn("Log out")
        press(Key.DirectionCenter)
        assertEquals(Screen.Login, model.state.value.screen)
        assertEquals(null, model.state.value.login)
        assertEquals(null, store.saved)
        assertTrue(!folder.root.resolve("lists").exists())
        back()
        assertTrue(screen.activity.isFinishing)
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
