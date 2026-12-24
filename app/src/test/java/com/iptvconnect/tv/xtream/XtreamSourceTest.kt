package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import com.iptvconnect.tv.source.StreamType
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Talks to a made-up provider running on this computer. */
class XtreamSourceTest {
    private val server = MockWebServer()
    private lateinit var source: XtreamSource

    @Before
    fun start() {
        server.start()
        val http = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        source = XtreamSource(
            XtreamLogin(server.url("/").toString(), "demo", "hidden-word"), http,
        )
    }

    @After
    fun stop() = server.close()

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun failure(block: suspend () -> Unit): SourceException = runBlocking {
        try {
            block()
        } catch (e: SourceException) {
            return@runBlocking e
        }
        fail("Expected a SourceException")
        error("unreachable")
    }

    @Test
    fun `goes from login to stream address`() = runBlocking {
        answer("""{"user_info":{"auth":1,"status":"Active"}}""")
        answer("""[{"category_id":"3","category_name":"News"}]""")
        answer("""[{"stream_id":42,"name":"Channel One","category_id":"3"}]""")

        source.connect()
        val categories = source.categories(Section.Live)
        val channels = source.items(Section.Live, categories.first())
        val streams = source.streams(channels.single())

        assertEquals(listOf("News", "All channels"), categories.map { it.name })
        assertEquals(listOf(Item("42", "Channel One", category = "3")), channels)
        assertEquals(listOf(StreamType.MpegTs, StreamType.Hls), streams.map { it.type })
        assertEquals(server.url("/live/demo/hidden-word/42.ts").toString(), streams[0].url)

        val login = server.takeRequest().url
        assertEquals("/player_api.php", login.encodedPath)
        assertEquals("demo", login.queryParameter("username"))
        assertEquals("hidden-word", login.queryParameter("password"))
        assertNull(login.queryParameter("action"))
        assertEquals("get_live_categories", server.takeRequest().url.queryParameter("action"))
        val list = server.takeRequest().url
        assertEquals("get_live_streams", list.queryParameter("action"))
        assertEquals("3", list.queryParameter("category_id"))
    }

    @Test
    fun `goes from a show to the address of an episode`() = runBlocking {
        answer("[]")
        answer("""[{"series_id":6,"name":"Show"}]""")
        answer("""{"episodes":{"1":[{"id":"61","container_extension":"mkv"},{"id":"62"}]}}""")
        val all = source.categories(Section.Shows).single()
        val show = source.items(Section.Shows, all).single()
        val episodes = source.details(show).seasons.single().episodes
        val streams = episodes.map { source.streams(it).single() }
        assertEquals("All TV shows", all.name)
        assertEquals(server.url("/series/demo/hidden-word/61.mkv").toString(), streams[0].url)
        assertEquals(server.url("/series/demo/hidden-word/62.mp4").toString(), streams[1].url)
        assertEquals(StreamType.File, streams[0].type)
        assertTrue(source.streams(show).isEmpty())
    }

    @Test
    fun `all channels asks without a category`() = runBlocking {
        answer("[]")
        answer("[]")
        val all: Category = source.categories(Section.Live).single()
        source.items(Section.Live, all)
        server.takeRequest()
        assertNull(server.takeRequest().url.queryParameter("category_id"))
    }

    @Test
    fun `reports http problems`() {
        answer("", 401)
        assertEquals(Reason.LoginRejected, failure { source.connect() }.reason)
        answer("", 503)
        val error = failure { source.categories(Section.Live) }
        assertEquals(Reason.ServerError, error.reason)
        assertEquals(503, error.httpStatus)
    }

    @Test
    fun `reports a silent server`() {
        server.enqueue(MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build())
        assertEquals(Reason.Timeout, failure { source.connect() }.reason)
    }

    @Test
    fun `reports a server that is not there and keeps the login out of the error`() {
        server.close()
        val error = failure { source.connect() }
        assertEquals(Reason.Unreachable, error.reason)
        assertFalse(error.stackTraceToString().contains("hidden-word"))
        assertNull(error.cause)
    }

    @Test
    fun `an answer that echoes the login does not leak it`() {
        answer("hidden-word is wrong")
        val error = failure { source.connect() }
        assertEquals(Reason.UnexpectedResponse, error.reason)
        assertFalse(error.stackTraceToString().contains("hidden-word"))
    }
}
