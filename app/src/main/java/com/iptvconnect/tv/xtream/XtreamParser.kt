package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import java.io.BufferedInputStream
import java.io.InputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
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

    fun channels(input: InputStream): List<Channel> = entries(input) { entry ->
        val id = entry.text("stream_id") ?: return@entries null
        Channel(
            id = id,
            name = entry.text("name") ?: "Channel $id",
            number = entry.text("num")?.toIntOrNull()?.takeIf { it > 0 },
            logo = entry.text("stream_icon")?.takeIf(::isWebAddress),
        )
    }.distinctBy { it.id }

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
