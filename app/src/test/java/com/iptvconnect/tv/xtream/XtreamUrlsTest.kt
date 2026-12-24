package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class XtreamUrlsTest {
    private fun urls(server: String, user: String = "demo", pass: String = "pass1") =
        XtreamUrls(XtreamLogin(server, user, pass))

    private fun server(input: String) = XtreamUrls.parseServer(input)?.toString()

    @Test
    fun `accepts the ways people write a server address`() {
        assertEquals("http://tv.example:8080/", server("http://tv.example:8080"))
        assertEquals("http://tv.example:8080/", server("  http://tv.example:8080//  "))
        assertEquals("http://tv.example:8080/", server("tv.example:8080"))
        assertEquals("http://tv.example/", server("TV.example"))
        assertEquals("https://tv.example/", server("HTTPS://tv.example/"))
        assertEquals("http://tv.example/panel", server("http://tv.example/panel/"))
    }

    @Test
    fun `reduces a pasted link to its server`() {
        assertEquals(
            "http://tv.example:8080/",
            server("http://tv.example:8080/get.php?username=a&password=b&type=m3u_plus"),
        )
        assertEquals("http://tv.example/", server("http://tv.example/player_api.php?username=a"))
    }

    @Test
    fun `refuses what is not a web address`() {
        listOf("", "   ", "ftp://tv.example", "two words", "http://", "tv.example:port")
            .forEach { assertNull(it, server(it)) }
        val error = assertThrows(SourceException::class.java) { urls("not an address") }
        assertEquals(SourceException.Reason.InvalidAddress, error.reason)
    }

    @Test
    fun `builds the api addresses`() {
        val urls = urls("tv.example:8080")
        val api = "http://tv.example:8080/player_api.php?username=demo&password=pass1"
        assertEquals(api, urls.account().toString())
        assertEquals("$api&action=get_live_categories", urls.categories(Section.Live).toString())
        assertEquals("$api&action=get_live_streams", urls.items(Section.Live, null).toString())
        assertEquals("$api&action=get_live_streams&category_id=7", urls.items(Section.Live, "7").toString())
    }

    @Test
    fun `builds the stream addresses`() {
        val urls = urls("https://tv.example/panel")
        assertEquals(
            "https://tv.example/panel/live/demo/pass1/42.ts",
            urls.liveStream("42", "ts").toString(),
        )
        assertEquals(
            "https://tv.example/panel/live/demo/pass1/42.m3u8",
            urls.liveStream("42", "m3u8").toString(),
        )
    }

    @Test
    fun `builds the film and show addresses`() {
        val urls = urls("tv.example")
        fun action(url: Any) = url.toString().substringAfter("&action=")
        assertEquals("get_vod_categories", action(urls.categories(Section.Films)))
        assertEquals("get_series_categories", action(urls.categories(Section.Shows)))
        assertEquals("get_vod_streams&category_id=3", action(urls.items(Section.Films, "3")))
        assertEquals("get_series", action(urls.items(Section.Shows, null)))
        assertEquals("get_vod_info&vod_id=5", action(urls.film("5")))
        assertEquals("get_series_info&series_id=6", action(urls.show("6")))
        assertEquals("http://tv.example/movie/demo/pass1/5.mkv", urls.filmStream("5", "mkv").toString())
        assertEquals("http://tv.example/series/demo/pass1/7.mp4", urls.episodeStream("7", "mp4").toString())
    }

    @Test
    fun `special characters in the login survive`() {
        val urls = urls("tv.example", "me@mail.example", "a/b?c&d#e f%+")
        val live = urls.liveStream("42", "ts")
        assertEquals(
            listOf("live", "me@mail.example", "a/b?c&d#e f%+", "42.ts"),
            live.pathSegments,
        )
        assertEquals("a/b?c&d#e f%+", urls.account().queryParameter("password"))
        assertFalse(live.toString().contains(" "))
    }

    @Test
    fun `the login does not show when printed`() {
        assertEquals("XtreamLogin(***)", XtreamLogin("http://tv.example", "demo", "x").toString())
    }
}
