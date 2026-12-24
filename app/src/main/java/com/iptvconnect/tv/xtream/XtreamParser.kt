package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Season
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import java.io.BufferedInputStream
import java.io.InputStream
import java.time.DateTimeException
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.decodeToSequence

/**
 * Reads Xtream answers. Providers disagree on almost everything: numbers may be strings, fields may
 * be missing or null, and lists may arrive as objects. Unusable entries are skipped; only an answer
 * that makes no sense at all is an error.
 */
@OptIn(ExperimentalSerializationApi::class)
object XtreamParser {
    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    private val YEAR = Regex("(19|20)\\d\\d")
    private val YEAR_IN_NAME = Regex("\\(((?:19|20)\\d\\d)\\)\\s*$")
    private val FORMAT = Regex("[a-z0-9]{1,5}")
    private val INACTIVE = setOf("expired", "banned", "disabled")

    /** Throws unless the answer describes a usable account. */
    fun checkAccount(input: InputStream) = decoding {
        val root = json.decodeFromStream<JsonElement>(skipByteOrderMark(input)) as? JsonObject
        val user = root?.get("user_info") as? JsonObject
            ?: throw SourceException(Reason.UnexpectedResponse)
        checkUser(user)
    }

    fun categories(input: InputStream): List<Category> = entries(input) { entry ->
        val id = entry.text("category_id") ?: return@entries null
        Category(id, entry.text("category_name") ?: "Category $id")
    }.distinctBy { it.id }

    fun channels(input: InputStream): List<Item> = entries(input) { entry ->
        val id = entry.text("stream_id") ?: return@entries null
        Item(
            id = id,
            name = entry.text("name") ?: "Channel $id",
            number = entry.number("num"),
            picture = entry.picture("stream_icon"),
            category = entry.text("category_id"),
            guide = ProgrammeParser.guideName(entry.text("epg_channel_id")),
        )
    }.distinctBy { it.id }

    fun films(input: InputStream): List<Item> = entries(input) { entry ->
        val id = entry.text("stream_id") ?: return@entries null
        Item(
            id = id,
            name = entry.text("name") ?: "Film $id",
            picture = entry.picture("stream_icon", "cover"),
            kind = Kind.Film,
            format = entry.format(),
            year = entry.year(),
            added = entry.moment("added"),
            category = entry.text("category_id"),
        )
    }.distinctBy { it.id }

    fun shows(input: InputStream): List<Item> = entries(input) { entry ->
        val id = entry.text("series_id") ?: return@entries null
        Item(
            id = id,
            name = entry.text("name") ?: "Show $id",
            picture = entry.picture("cover", "stream_icon"),
            kind = Kind.Show,
            year = entry.year(),
            added = entry.moment("last_modified", "added"),
            category = entry.text("category_id"),
        )
    }.distinctBy { it.id }

    /** The time zone the server gives local times in, from the answer about the account. */
    fun timeZone(input: InputStream): ZoneId? = decoding {
        val root = json.decodeFromStream<JsonElement>(skipByteOrderMark(input)) as? JsonObject
        try {
            (root?.get("server_info") as? JsonObject)?.text("timezone")?.let(ZoneId::of)
        } catch (_: DateTimeException) {
            null
        }
    }

    /** Reads get_short_epg, in order. [zone] is the server's, where that is known. */
    fun programmes(input: InputStream, zone: ZoneId?): ShortGuide = decoding {
        val root = json.decodeFromStream<JsonElement>(skipByteOrderMark(input))
        val listed = ((root as? JsonObject)?.get("epg_listings") as? JsonArray)
            .orEmpty().filterIsInstance<JsonObject>()
        ShortGuide(
            listed.mapNotNull {
                ProgrammeParser.short(
                    it.text("title"), it.text("start_timestamp"), it.text("stop_timestamp"),
                    it.text("start"), it.text("end") ?: it.text("stop"), zone,
                )
            }.distinctBy { it.start }.sortedBy { it.start },
            needsZone = zone == null && listed.any {
                it.text("start_timestamp") == null && it.text("start") != null
            },
        )
    }

    /** With [needsZone], some entries were left out that the server's time zone makes readable. */
    class ShortGuide(val programmes: List<Programme>, val needsZone: Boolean)

    /** Reads get_vod_info and get_series_info; anything missing is simply left out. */
    fun details(input: InputStream): Details = decoding {
        val root = json.decodeFromStream<JsonElement>(skipByteOrderMark(input)) as? JsonObject
            ?: throw SourceException(Reason.UnexpectedResponse)
        (root["user_info"] as? JsonObject)?.let { checkUser(it) }
        // Panels answer with an empty array when they know nothing.
        val info = root["info"] as? JsonObject ?: JsonObject(emptyMap())
        Details(
            plot = info.text("plot") ?: info.text("description"),
            year = info.year(),
            minutes = info.minutes(),
            rating = info.text("rating")?.toDoubleOrNull()?.takeIf { it > 0 }
                ?.let { String.format(Locale.ROOT, "%.1f", it) },
            genre = info.text("genre"),
            seasons = seasons(root["episodes"]),
            backdrop = info.pictures("backdrop_path"),
        )
    }

    /** Episodes come keyed by season, as a list of seasons, or as one long list. */
    private fun seasons(episodes: JsonElement?): List<Season> {
        val found = mutableListOf<Pair<Int, Item>>()
        fun collect(element: JsonElement?, season: Int) {
            when (element) {
                is JsonArray -> element.forEach { collect(it, season) }
                is JsonObject -> {
                    val item = episode(element)
                    if (item != null) found += (element.season() ?: season) to item
                    else element.forEach { (key, value) ->
                        if (value !is JsonPrimitive) collect(value, key.toIntOrNull() ?: season)
                    }
                }
                else -> Unit
            }
        }
        when (episodes) {
            is JsonArray -> episodes.forEachIndexed { index, it -> collect(it, index + 1) }
            else -> collect(episodes, 1)
        }
        return found.distinctBy { it.second.id }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()
            .map { (number, list) ->
                Season(number, list.sortedBy { it.number ?: Int.MAX_VALUE })
            }
    }

    private fun episode(entry: JsonObject): Item? {
        val id = entry.text("id") ?: return null
        val number = entry.number("episode_num")
        val info = entry["info"] as? JsonObject
        return Item(
            id = id,
            name = entry.text("title") ?: "Episode ${number ?: id}",
            number = number,
            picture = info?.picture("movie_image", "cover_big"),
            kind = Kind.Episode,
            format = entry.format(),
            minutes = info?.minutes(),
        )
    }

    private fun JsonObject.season() = text("season")?.toIntOrNull()?.takeIf { it >= 0 }

    private fun JsonObject.minutes(): Int? {
        text("duration_secs")?.toDoubleOrNull()?.takeIf { it >= 60 }
            ?.let { return (it / 60).toInt() }
        val clock = text("duration")?.split(":")?.map { it.trim().toIntOrNull() ?: return null }
        if (clock?.size == 3) return (clock[0] * 60 + clock[1]).takeIf { it > 0 }
        return (text("episode_run_time") ?: text("runtime"))?.toIntOrNull()?.takeIf { it > 0 }
    }

    /** From a field of its own, or from a name that ends in "(1999)". */
    private fun JsonObject.year() = listOf("releasedate", "releaseDate", "release_date", "year")
        .firstNotNullOfOrNull { text(it)?.let(YEAR::find)?.value }
        ?: text("name")?.let(YEAR_IN_NAME::find)?.groupValues?.get(1)

    private fun JsonObject.moment(vararg keys: String) =
        keys.firstNotNullOfOrNull { key -> text(key)?.toLongOrNull()?.takeIf { it > 0 } }

    /** One address, or the first of a list of them. */
    private fun JsonObject.pictures(key: String) = when (val value = get(key)) {
        is JsonArray -> value.firstNotNullOfOrNull {
            (it as? JsonPrimitive)?.content?.trim()?.takeIf(::isWebAddress)
        }
        else -> picture(key)
    }

    private fun JsonObject.number(key: String) = text(key)?.toIntOrNull()?.takeIf { it > 0 }

    private fun JsonObject.picture(vararg keys: String) =
        keys.firstNotNullOfOrNull { key -> text(key)?.takeIf(::isWebAddress) }

    /** Ends up in an address, so only something that looks like a file extension will do. */
    private fun JsonObject.format() =
        text("container_extension")?.removePrefix(".")?.lowercase()?.takeIf(FORMAT::matches)

    // Some panels put whole images, or nonsense, in the logo field.
    private fun isWebAddress(text: String) = text.length <= 2_000 &&
        (text.startsWith("http://", true) || text.startsWith("https://", true))

    private fun checkUser(user: JsonObject) {
        val status = user.text("status")?.lowercase()
        if (status in INACTIVE) throw SourceException(Reason.AccountInactive)
        val accepted = when (user.text("auth")?.lowercase()) {
            "1", "true" -> true
            null -> status != null || user.text("username") != null
            else -> false
        }
        if (!accepted) throw SourceException(Reason.LoginRejected)
    }

    /** Lists can hold tens of thousands of channels, so arrays are read one entry at a time. */
    private fun <T : Any> entries(input: InputStream, map: (JsonObject) -> T?): List<T> = decoding {
        val stream = skipByteOrderMark(input)
        if (firstCharacter(stream) == '['.code) {
            json.decodeToSequence<JsonElement>(stream, DecodeSequenceMode.ARRAY_WRAPPED)
                .mapNotNull { (it as? JsonObject)?.let(map) }
                .toList()
        } else {
            when (val root = json.decodeFromStream<JsonElement>(stream)) {
                is JsonNull -> emptyList()
                // Some panels answer "false" when there is nothing to list.
                is JsonPrimitive ->
                    if (root.content == "false") emptyList()
                    else throw SourceException(Reason.UnexpectedResponse)
                is JsonObject -> {
                    // A refused login gets the account answer instead of a list.
                    (root["user_info"] as? JsonObject)?.let {
                        checkUser(it)
                        throw SourceException(Reason.UnexpectedResponse)
                    }
                    val found = root.values.mapNotNull { (it as? JsonObject)?.let(map) }
                    if (found.isEmpty() && root.isNotEmpty()) {
                        throw SourceException(Reason.UnexpectedResponse)
                    }
                    found
                }
                else -> throw SourceException(Reason.UnexpectedResponse)
            }
        }
    }

    // The original exception quotes the answer, which can contain the login, so it is dropped.
    private inline fun <T> decoding(block: () -> T): T = try {
        block()
    } catch (_: SerializationException) {
        throw SourceException(Reason.UnexpectedResponse)
    }

    private fun JsonObject.text(key: String): String? {
        val value = get(key) as? JsonPrimitive ?: return null
        if (value is JsonNull) return null
        return value.content.trim().takeIf { it.isNotEmpty() }
    }

    private fun skipByteOrderMark(input: InputStream): InputStream {
        val stream = BufferedInputStream(input)
        stream.mark(3)
        val mark = List(3) { stream.read() }
        if (mark != listOf(0xEF, 0xBB, 0xBF)) stream.reset()
        return stream
    }

    private fun firstCharacter(stream: InputStream): Int {
        while (true) {
            stream.mark(1)
            val next = stream.read()
            if (next == -1) return -1
            if (!next.toChar().isWhitespace()) {
                stream.reset()
                return next
            }
        }
    }
}
