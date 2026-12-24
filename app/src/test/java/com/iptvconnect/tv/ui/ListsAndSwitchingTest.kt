package com.iptvconnect.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.Refresh
import com.iptvconnect.tv.Screen
import com.iptvconnect.tv.data.DiskChannelCache
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

@OptIn(ExperimentalTestApi::class)
class ListsAndSwitchingTest : ScreenTest() {
    private val news = Category("1", "News")

    private fun oldCache() = DiskChannelCache(folder.root.resolve("lists")) { 1_000L }

    private fun waitFor(what: String, condition: () -> Boolean) = screen.waitUntil(what, 15_000) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(50))
        condition()
    }

    private fun shows(text: String) =
        screen.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `an old saved list is shown while the provider cannot be reached`() {
        store.saved = login
        oldCache().save(listOf(news))
        oldCache().save(news, listOf(Channel("9", "From last time", 3)))
        source.failure = SourceException(SourceException.Reason.Unreachable)
        launch()
        focusIsOn("News")
        press(Key.DirectionCenter)
        focusIsOn("From last time")
        assertTrue(model.state.value.channelsRefresh is Refresh.Failed)
        assertTrue(shows("Showing the saved list."))
    }

    @Test
    fun `an old saved list is replaced and focus survives a channel that is gone`() {
        store.saved = login
        oldCache().save(listOf(news))
        oldCache().save(news, listOf(Channel("9", "From last time", 3)))
        launch()
        focusIsOn("News")
        press(Key.DirectionCenter)
        screen.waitUntil(5_000) { shows("News 1") }
        assertEquals(60, (model.state.value.channels as Load.Ready).value.size)
        // Wherever it landed, the remote must still work.
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        focusIsOn("News")
        assertEquals("News 1", cache.channels(news)?.value?.first()?.name)
    }

    @Test
    fun `a recent list is not fetched again until asked`() {
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        press(Key.DirectionLeft)
        focusIsOn("News")
        press(Key.DirectionCenter) // the category that is already open
        focusIsOn("News 1")
        assertEquals(1, source.channelRequests)
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        focusIsOn("Refresh")
        press(Key.DirectionCenter)
        assertEquals(2, source.channelRequests)
        focusIsOn("Refresh")
    }

    @Test
    fun `a list of thousands opens and returns to its place`() {
        source.size = 20_000
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        model.play((model.state.value.channels as Load.Ready).value[14_999])
        screen.waitForIdle()
        back()
        focusIsOn("News 15000")
    }

    @Test
    fun `the remote switches channels, also from the error screen, and wraps`() {
        store.saved = login
        launch()
        press(Key.DirectionCenter)
        focusIsOn("News 1")
        press(Key.DirectionCenter)
        val playing = { model.state.value.channel?.name }
        press(Key.ChannelUp)
        assertEquals("News 2", playing())
        press(Key.DirectionUp)
        assertEquals("News 3", playing())
        screen.onNodeWithText("News 3").assertIsDisplayed()
        screen.onNodeWithText("103").assertIsDisplayed()
        // The made-up channels have no address, so each ends on the error screen.
        waitFor("error screen") { shows("no address to play") }
        focusIsOn("Try again")
        press(Key.DirectionDown)
        assertEquals("News 2", playing())
        press(Key.ChannelDown)
        press(Key.ChannelDown)
        assertEquals("News 60", playing())
        press(Key.ChannelUp)
        assertEquals("News 1", playing())
        press(Key.ChannelDown)
        back()
        focusIsOn("News 60")
    }

    @Test
    fun `rapid switching never holds two connections`() {
        OneConnectionProvider().use { provider ->
            source.addressOf = { channel ->
                listOf(Stream("http://127.0.0.1:${provider.port}/${channel.id}.ts", StreamType.MpegTs))
            }
            store.saved = login
            launch()
            press(Key.DirectionCenter)
            focusIsOn("News 1")
            press(Key.DirectionCenter)
            waitFor("first channel") { provider.requests.size == 1 }
            repeat(5) { press(Key.ChannelUp) }
            waitFor("settled channel") { provider.requests.size >= 2 }
            press(Key.ChannelUp)
            waitFor("next channel") { provider.requests.size >= 3 }
            back()
            waitFor("everything closed") { provider.connected == 0 }
            assertEquals(1, provider.mostAtOnce)
            // Passing channels are not all opened, and the last one always is.
            assertEquals("/1-1.ts", provider.requests.first())
            assertEquals("/1-7.ts", provider.requests.last())
            assertTrue("${provider.requests}", provider.requests.size <= 5)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `logos are drawn and broken ones leave the initials`() {
        val magenta = 0xFFFF00FF.toInt()
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(80, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(magenta) }
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.url.encodedPath == "/good.png") {
                        MockResponse.Builder().addHeader("Content-Type", "image/png")
                            .body(Buffer().write(png)).build()
                    } else {
                        MockResponse.Builder().code(404).build()
                    }
            }
            server.start()
            source.logoOf = { if (it % 2 == 1) server.url("/good.png").toString() else server.url("/bad.png").toString() }
            store.saved = login
            launch()
            press(Key.DirectionCenter)
            focusIsOn("News 1")
            fun picture() = screen.onRoot().captureToImage().asAndroidBitmap()
            waitFor("a logo") {
                val image = picture().copy(Bitmap.Config.ARGB_8888, false)
                val pixels = IntArray(image.width * image.height)
                image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
                pixels.count { it == magenta } > 5_000
            }
            File("build/channel-list.png").outputStream().use {
                picture().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test
    fun `initials come from the first two words`() {
        assertEquals("D1", initials("DR 1 HD"))
        assertEquals("NE", initials("News"))
        assertEquals("ÆT", initials("|| ærø-tv"))
        assertEquals("TV", initials(" *** "))
    }
}
