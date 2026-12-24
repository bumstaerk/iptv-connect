package com.iptvconnect.tv.xtream

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Programme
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
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Talks to a made-up provider running on this computer. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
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

    @Test
    fun `asks for the programmes of one channel and for the whole guide`() = runBlocking {
        answer("""{"epg_listings":[{"title":"TnU=","start_timestamp":"100","stop_timestamp":"200"}]}""")
        answer(
            """<tv><programme channel="One.DK" start="19700101000200 +0000" stop="19700101000300 +0000">
            <title>Now</title></programme></tv>""",
        )
        val channel = Item("42", "One")
        assertEquals(listOf(Programme("Nu", 100_000, 200_000)), source.programmes(channel))
        val guide = mutableListOf<Pair<String, Programme>>()
        source.guide(0, 1_000_000) { name, programme -> guide += name to programme }
        assertEquals(listOf("one.dk" to Programme("Now", 120_000, 180_000)), guide)

        val short = server.takeRequest().url
        assertEquals("get_short_epg", short.queryParameter("action"))
        assertEquals("42", short.queryParameter("stream_id"))
        val whole = server.takeRequest().url
        assertEquals("/xmltv.php", whole.encodedPath)
        assertEquals("demo", whole.queryParameter("username"))
    }

    @Test
    fun `asks for the time zone once, and only when the times need it`() = runBlocking {
        val local = """{"epg_listings":[{"title":"TnU=","start":"2026-12-24 18:00:00","end":"2026-12-24 19:00:00"}]}"""
        answer(local)
        answer("""{"user_info":{"auth":1},"server_info":{"timezone":"Europe/Copenhagen"}}""")
        answer(local)
        answer(local)
        val start = java.time.Instant.parse("2026-12-24T17:00:00Z").toEpochMilli()
        assertEquals(start, source.programmes(Item("1", "One")).single().start)
        assertEquals(start, source.programmes(Item("2", "Two")).single().start)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `a provider without a guide fails quietly and without the login`() {
        answer("Not found", 404)
        val error = failure { source.guide(0, 1) { _, _ -> } }
        assertEquals(Reason.ServerError, error.reason)
        assertFalse(error.toString().contains("hidden-word"))
    }
}
