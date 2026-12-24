package com.iptvconnect.tv.xtream

import android.util.Xml
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Base64
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** Reads what is on from the two forms providers have it in. Unusable entries are skipped. */
object ProgrammeParser {
    private const val LONGEST_TITLE = 200
    private val SPACES = Regex("\\s+")

    /**
     * Goes through a whole XMLTV guide without keeping it, handing over what is on between [from]
     * and [until]. A file that breaks off or goes wrong halfway is good for what came before.
     */
    fun xmltv(input: InputStream, from: Long, until: Long, found: (String, Programme) -> Unit) {
        var any = false
        try {
            val parser = Xml.newPullParser()
            parser.setInput(input, null)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                if (parser.name == "tv") any = true
                if (parser.name != "programme") continue
                val channel = guideName(parser.getAttributeValue(null, "channel"))
                val start = time(parser.getAttributeValue(null, "start"))
                val end = time(parser.getAttributeValue(null, "stop"))
                if (channel == null || start == null || end == null) continue
                if (end <= start || end <= from || start >= until) continue
                title(parser)?.let { found(channel, Programme(it, start, end)) }
            }
        } catch (_: XmlPullParserException) {
            // Whatever answered, it wasn't a guide.
            if (!any) throw SourceException(Reason.UnexpectedResponse)
        }
        if (!any) throw SourceException(Reason.UnexpectedResponse)
    }

    /** The first title inside the programme the parser is at. */
    private fun title(parser: XmlPullParser): String? {
        val depth = parser.depth
        while (true) {
            when (parser.next()) {
                XmlPullParser.END_DOCUMENT -> return null
                XmlPullParser.END_TAG -> if (parser.depth == depth) return null
                XmlPullParser.START_TAG -> if (parser.name == "title") {
                    val text = StringBuilder()
                    val inside = parser.depth
                    while (!(parser.next() == XmlPullParser.END_TAG && parser.depth == inside)) {
                        if (parser.eventType == XmlPullParser.END_DOCUMENT) return null
                        if (parser.eventType == XmlPullParser.TEXT) text.append(parser.text)
                    }
                    tidy(text.toString())?.let { return it }
                }
            }
        }
    }

    /** "20261224183000 +0100", in milliseconds. Without a zone it is UTC, as the format says. */
    fun time(text: String?): Long? {
        val value = text?.trim() ?: return null
        val digits = value.takeWhile { it.isDigit() }
        if (digits.length != 14 && digits.length != 12) return null
        fun part(from: Int, to: Int) = if (to <= digits.length) digits.substring(from, to).toInt() else 0
        val zone = value.substring(digits.length).trim()
        val offset = when {
            zone.isEmpty() || zone == "Z" || zone == "UTC" || zone == "GMT" -> 0
            zone[0] == '+' || zone[0] == '-' -> {
                val shift = zone.drop(1).replace(":", "")
                if (shift.length != 4) return null
                val number = shift.toIntOrNull() ?: return null
                (number / 100 * 60 + number % 100) * if (zone[0] == '-') -60 else 60
            }
            else -> return null
        }
        return try {
            val local = LocalDateTime.of(
                part(0, 4), part(4, 6), part(6, 8), part(8, 10), part(10, 12), part(12, 14),
            )
            (local.toEpochSecond(ZoneOffset.UTC) - offset) * 1000
        } catch (_: DateTimeException) {
            null
        }
    }

    /**
     * One entry of get_short_epg. The moments are in seconds since 1970; panels that leave them
     * out give local times, which mean something only together with the server's [zone].
     */
    fun short(
        title: String?, start: String?, stop: String?,
        localStart: String?, localEnd: String?, zone: ZoneId?,
    ): Programme? {
        val from = start.seconds() ?: localStart.local(zone) ?: return null
        val to = stop.seconds() ?: localEnd.local(zone) ?: return null
        val name = tidy(decoded(title ?: return null)) ?: return null
        return if (to > from) Programme(name, from, to) else null
    }

    private fun String?.seconds() = this?.toLongOrNull()?.takeIf { it > 0 }?.times(1000)

    private fun String?.local(zone: ZoneId?): Long? {
        if (this == null || zone == null) return null
        return try {
            LocalDateTime.parse(trim().replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }

    /** Titles are normally in base64. Some panels send plain text, which rarely decodes to text. */
    fun decoded(text: String): String = try {
        val bytes = Base64.getDecoder().decode(text.filterNot { it.isWhitespace() })
        val plain = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        if (plain.any { it.isISOControl() && !it.isWhitespace() }) text else plain
    } catch (_: IllegalArgumentException) {
        text
    } catch (_: CharacterCodingException) {
        text
    }

    /** Channels are matched without regard to case, because panels aren't consistent about it. */
    fun guideName(text: String?) = text?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun tidy(title: String) =
        title.trim().replace(SPACES, " ").take(LONGEST_TITLE).takeIf { it.isNotEmpty() }
}
