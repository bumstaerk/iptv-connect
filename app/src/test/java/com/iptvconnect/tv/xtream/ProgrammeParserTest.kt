package com.iptvconnect.tv.xtream

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.SourceException
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ProgrammeParserTest {
    private val day = Instant.parse("2026-12-24T00:00:00Z").toEpochMilli()
    private val hour = 3_600_000L

    private fun xmltv(text: String) = buildList {
        ProgrammeParser.xmltv(text.byteInputStream(), day, day + 24 * hour) { channel, programme ->
            add(channel to programme)
        }
    }

    private fun programme(start: String, stop: String, inside: String, channel: String = "One.dk") =
        """<programme start="$start" stop="$stop" channel="$channel">$inside</programme>"""

    @Test
    fun `reads times in any zone and titles with accents and entities`() {
        val found = xmltv(
            """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE tv SYSTEM "xmltv.dtd"><tv>
            <channel id="One.dk"><display-name>One</display-name></channel>""" +
                programme(
                    "20261224183000 +0100", "20261224190000 +0100",
                    "<title lang=\"da\">Røde &amp; hvide\n  æbler</title><title>Other</title>" +
                        "<desc>Text</desc>",
                ) +
                programme("20261224120000 -0530", "20261224130000 -0530", "<title>West</title>") +
                programme("202612240600", "202612240700", "<title><![CDATA[Plain <b>]]></title>") +
                "</tv>",
        )
        assertEquals(
            listOf(
                "one.dk" to Programme("Røde & hvide æbler", day + 35 * hour / 2, day + 18 * hour),
                "one.dk" to Programme("West", day + 35 * hour / 2, day + 37 * hour / 2),
                "one.dk" to Programme("Plain <b>", day + 6 * hour, day + 7 * hour),
            ),
            found,
        )
    }

    @Test
    fun `leaves out what is unusable or on another day`() {
        assertEquals(
            listOf("Good"),
            xmltv(
                "<tv>" +
                    programme("20261223100000 +0000", "20261223110000 +0000", "<title>Over</title>") +
                    programme("20261226100000 +0000", "20261226110000 +0000", "<title>Far</title>") +
                    programme("20261224110000 +0000", "20261224100000 +0000", "<title>Back</title>") +
                    programme("soon", "later", "<title>Vague</title>") +
                    programme("20269924100000 +0000", "20261224110000 +0000", "<title>Month</title>") +
                    programme("20261224100000 +0000", "20261224110000 +0000", "<desc>Untitled</desc>") +
                    programme("20261224100000 +0000", "20261224110000 +0000", "<title> </title>") +
                    programme("20261224100000 +0000", "20261224110000 +0000", "<title>A</title>", " ") +
                    programme("20261224100000 +0000", "20261224110000 +0000", "<title>Good</title>") +
                    "</tv>",
            ).map { it.second.title },
        )
    }

    @Test
    fun `a guide that breaks off is good for what came before`() {
        val good = programme("20261224100000 +0000", "20261224110000 +0000", "<title>Good</title>")
        assertEquals(1, xmltv("<tv>$good<programme start=\"2026").size)
        assertEquals(1, xmltv("<tv>$good<a></b></tv>").size)
    }

    @Test
    fun `an answer that isn't a guide is an error`() {
        for (answer in listOf("", "<html><body>Blocked</body></html>", "{\"user_info\":{}}")) {
            assertThrows(SourceException::class.java) { xmltv(answer) }
        }
        assertEquals(0, xmltv("<tv></tv>").size)
    }

    private fun short(entries: String, zone: ZoneId? = null) =
        XtreamParser.programmes("""{"epg_listings":[$entries]}""".byteInputStream(), zone)

    private fun coded(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    @Test
    fun `reads the short guide of one channel`() {
        val answer = short(
            """{"title":"${coded("Næste")}","start_timestamp":"2000","stop_timestamp":"3000"},
            {"title":"${coded("Nu: æøå")}","start_timestamp":1000,"stop_timestamp":2000,
             "start":"2026-12-24 18:00:00","end":"2026-12-24 19:00:00"},
            {"title":"","start_timestamp":"3000","stop_timestamp":"4000"},
            {"title":null}, 7""",
        )
        assertEquals(
            listOf(Programme("Nu: æøå", 1_000_000, 2_000_000), Programme("Næste", 2_000_000, 3_000_000)),
            answer.programmes,
        )
        assertEquals(false, answer.needsZone)
    }

    @Test
    fun `local times need the server's time zone`() {
        val entry = """{"title":"${coded("Nu")}","start":"2026-12-24 18:00:00","end":"2026-12-24 19:00:00"}"""
        assertTrue(short(entry).needsZone)
        assertTrue(short(entry).programmes.isEmpty())
        assertEquals(
            Programme("Nu", day + 17 * hour, day + 18 * hour),
            short(entry, ZoneId.of("Europe/Copenhagen")).programmes.single(),
        )
        val account = """{"user_info":{"auth":1},"server_info":{"timezone":"Europe/Copenhagen"}}"""
        assertEquals(ZoneId.of("Europe/Copenhagen"), XtreamParser.timeZone(account.byteInputStream()))
        val strange = """{"server_info":{"timezone":"Nowhere/Land"}}"""
        assertNull(XtreamParser.timeZone(strange.byteInputStream()))
    }

    @Test
    fun `titles that aren't in base64 are taken as they are`() {
        for (title in listOf("News", "Vejret", "Sport 1", "Rødgrød", "Tour de France: 4. etape")) {
            assertEquals(title, ProgrammeParser.decoded(title))
            assertEquals(title, ProgrammeParser.decoded(coded(title)))
        }
    }

    @Test
    fun `no guide is not an error`() {
        for (answer in listOf("""{"epg_listings":[]}""", "[]", "{}", """{"epg_listings":null}""")) {
            assertEquals(0, XtreamParser.programmes(answer.byteInputStream(), null).programmes.size)
        }
    }
}
