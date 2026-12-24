package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamParserTest {
    private fun categories(json: String) = XtreamParser.categories(json.byteInputStream())
    private fun channels(json: String) = XtreamParser.channels(json.byteInputStream())
    private fun account(json: String) = XtreamParser.checkAccount(json.byteInputStream())

    private fun reasonOf(block: () -> Unit) =
        assertThrows(SourceException::class.java) { block() }.reason

    @Test
    fun `ids may be strings or numbers`() {
        val json = """[{"category_id":"1","category_name":"News","parent_id":0},
            {"category_id":2,"category_name":"Sport"}]"""
        assertEquals(listOf(Category("1", "News"), Category("2", "Sport")), categories(json))
        assertEquals(
            listOf(Item("10", "One", 1), Item("11", "Two")),
            channels("""[{"stream_id":10,"name":"One","num":"1"},{"stream_id":"11","name":"Two"}]"""),
        )
    }

    @Test
    fun `odd entries are skipped and missing names filled in`() {
        val json = """[null, 5, "x", [], {}, {"stream_id":null,"name":"No id"},
            {"stream_id":"","name":"Empty id"}, {"stream_id":{"a":1}},
            {"stream_id":1}, {"stream_id":2,"name":null}, {"stream_id":3,"name":" Three "},
            {"stream_id":3,"name":"Again"}, {"stream_id":4,"name":123}]"""
        assertEquals(
            listOf(
                Item("1", "Channel 1"), Item("2", "Channel 2"),
                Item("3", "Three"), Item("4", "123"),
            ),
            channels(json),
        )
    }

    @Test
    fun `numbers and logos are used only when they make sense`() {
        val json = """[{"stream_id":1,"num":7,"stream_icon":"http://img.example/a.png"},
            {"stream_id":2,"num":"8","stream_icon":" HTTPS://img.example/b.png "},
            {"stream_id":3,"num":0,"stream_icon":""},
            {"stream_id":4,"num":"x","stream_icon":"data:image/png;base64,AAAA"},
            {"stream_id":5,"num":null,"stream_icon":null},
            {"stream_id":6,"num":[],"stream_icon":"n/a"}]"""
        val found = channels(json)
        assertEquals(listOf(7, 8, null, null, null, null), found.map { it.number })
        assertEquals(
            listOf("http://img.example/a.png", "HTTPS://img.example/b.png", null, null, null, null),
            found.map { it.picture },
        )
    }

    @Test
    fun `a list may arrive as an object`() {
        val json = """{"0":{"stream_id":1,"name":"A"},"5":{"stream_id":2,"name":"B"}}"""
        assertEquals(listOf(Item("1", "A"), Item("2", "B")), channels(json))
    }

    @Test
    fun `nothing to list is not an error`() {
        listOf("[]", "{}", "null", "false", "  [ ] ").forEach {
            assertTrue(it, channels(it).isEmpty())
        }
    }

    @Test
    fun `text outside ascii and a byte order mark are fine`() {
        assertEquals(
            listOf(Item("1", "Ærø TV æøå")),
            channels("\uFEFF[{\"stream_id\":1,\"name\":\"Ærø TV \\u00e6øå\"}]"),
        )
    }

    @Test
    fun `answers that are not a list are errors`() {
        listOf("", "<html>Blocked</html>", "[{\"stream_id\":1,", "{\"error\":\"x\"}", "\"no\"")
            .forEach { assertEquals(it, Reason.UnexpectedResponse, reasonOf { channels(it) }) }
    }

    @Test
    fun `a refused login instead of a list is recognised`() {
        assertEquals(
            Reason.LoginRejected,
            reasonOf { categories("""{"user_info":{"auth":0}}""") },
        )
    }

    @Test
    fun `usable accounts pass`() {
        account("""{"user_info":{"auth":1,"status":"Active"},"server_info":{}}""")
        account("""{"user_info":{"auth":"1","status":"Trial"}}""")
        account("""{"user_info":{"auth":true}}""")
        account("""{"user_info":{"username":"demo","status":"Active"}}""")
    }

    @Test
    fun `unusable accounts say why`() {
        assertEquals(Reason.LoginRejected, reasonOf { account("""{"user_info":{"auth":0}}""") })
        assertEquals(Reason.LoginRejected, reasonOf { account("""{"user_info":{"auth":"0"}}""") })
        assertEquals(Reason.LoginRejected, reasonOf { account("""{"user_info":{}}""") })
        assertEquals(
            Reason.AccountInactive,
            reasonOf { account("""{"user_info":{"auth":1,"status":"Expired"}}""") },
        )
        listOf("[]", "", "{}", "<html>").forEach {
            assertEquals(it, Reason.UnexpectedResponse, reasonOf { account(it) })
        }
    }

    @Test
    fun `reads a very long list`() {
        val json = (1..50_000).joinToString(",", "[", "]") { """{"stream_id":$it,"name":"C$it"}""" }
        assertEquals(50_000, channels(json).size)
    }

    private fun details(json: String) = XtreamParser.details(json.byteInputStream())

    @Test
    fun `films and shows keep their own ids, posters and file types`() {
        val films = XtreamParser.films(
            """[{"stream_id":"5","name":"A","stream_icon":"http://img.example/a.jpg",
                "container_extension":"MKV","num":9,"added":"1700000000","category_id":"3"},
                {"stream_id":6,"name":"B (2004)","container_extension":"../x","added":""},
                {"series_id":7,"name":"Not a film"}]""".byteInputStream(),
        )
        assertEquals(
            listOf(
                Item(
                    "5", "A", null, "http://img.example/a.jpg", Kind.Film, "mkv",
                    added = 1_700_000_000, category = "3",
                ),
                Item("6", "B (2004)", kind = Kind.Film, year = "2004"),
            ),
            films,
        )
        val shows = XtreamParser.shows(
            """[{"series_id":7,"name":"C","cover":"https://img.example/c.jpg",
                "releaseDate":"2011-04-17","last_modified":1600000000}]""".byteInputStream(),
        )
        assertEquals(
            listOf(
                Item(
                    "7", "C", null, "https://img.example/c.jpg", Kind.Show,
                    year = "2011", added = 1_600_000_000,
                ),
            ),
            shows,
        )
    }

    @Test
    fun `film details in their many forms`() {
        assertEquals(
            Details("Plot", "1999", 105, "7.5", "Drama"),
            details(
                """{"info":{"plot":"Plot","releasedate":"1999-03-01","duration_secs":"6300",
                "rating":7.54,"genre":"Drama"},"movie_data":{"stream_id":1}}""",
            ),
        )
        assertEquals(
            Details("Text", "2004", 62),
            details("""{"info":{"description":"Text","releaseDate":"1 May 2004","rating":"0",
                "duration":"01:02:03"}}"""),
        )
        listOf(
            """["http://img.example/b.jpg","http://img.example/c.jpg"]""",
            """["", null, "http://img.example/b.jpg"]""",
            "\"http://img.example/b.jpg\"",
        ).forEach {
            assertEquals(
                it, "http://img.example/b.jpg", details("""{"info":{"backdrop_path":$it}}""").backdrop,
            )
        }
        listOf("[]", "null", "\"\"", "[\"/abc.jpg\"]", "{}").forEach {
            assertEquals(it, null, details("""{"info":{"backdrop_path":$it}}""").backdrop)
        }
        assertEquals(Details(minutes = 45), details("""{"info":{"episode_run_time":"45","plot":""}}"""))
        listOf("""{"info":[],"movie_data":[]}""", """{"info":null}""", "{}")
            .forEach { assertEquals(it, Details(), details(it)) }
        assertEquals(Reason.UnexpectedResponse, reasonOf { details("[]") })
    }

    @Test
    fun `episodes keyed by season, as lists of seasons, or as one list`() {
        val keyed = details(
            """{"info":{"plot":"P"},"seasons":[],"episodes":{
            "10":[{"id":"101","episode_num":1,"title":"Ten one"}],
            "2":[{"id":22,"episode_num":"2","title":"Two two","container_extension":"mp4",
                  "season":2,"info":{"movie_image":"http://img.example/22.jpg","duration":"00:47:10"}},
                 {"id":21,"episode_num":1,"title":"","info":[]}, null, {"title":"No id"}]}}""",
        ).seasons
        assertEquals(listOf(2, 10), keyed.map { it.number })
        assertEquals(
            listOf(
                Item("21", "Episode 1", 1, kind = Kind.Episode),
                Item("22", "Two two", 2, "http://img.example/22.jpg", Kind.Episode, "mp4", minutes = 47),
            ),
            keyed[0].episodes,
        )
        val lists = details(
            """{"episodes":[[{"id":1,"episode_num":1}],[{"id":2,"episode_num":1}]]}""",
        ).seasons
        assertEquals(listOf(1 to "1", 2 to "2"), lists.map { it.number to it.episodes.single().id })
        val flat = details(
            """{"episodes":[{"id":1,"season":"1"},{"id":2,"season":2},{"id":3,"season":1}]}""",
        ).seasons
        assertEquals(listOf(listOf("1", "3"), listOf("2")), flat.map { s -> s.episodes.map { it.id } })
        listOf("[]", "{}", "null", "\"\"").forEach {
            assertTrue(it, details("""{"episodes":$it}""").seasons.isEmpty())
        }
    }
}
