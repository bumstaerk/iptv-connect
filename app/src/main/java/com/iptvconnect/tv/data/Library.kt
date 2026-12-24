package com.iptvconnect.tv.data

import android.content.Context
import androidx.core.content.edit
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** The viewer's own lists, newest first. */
enum class OwnList(val most: Int) {
    Favourites(Int.MAX_VALUE),
    /** Channels watched lately. */
    Recent(20),
    /** Films and shows that were started but not finished. */
    Continue(50),
}

interface Library {
    fun items(section: Section, list: OwnList): List<Item>
    fun set(section: Section, list: OwnList, items: List<Item>)
    fun clear()

    fun contains(section: Section, list: OwnList, item: Item) =
        items(section, list).any { it.id == item.id }

    /** Puts [item] first, also when it was in the list already. */
    fun add(section: Section, list: OwnList, item: Item) {
        val before = items(section, list)
        if (before.firstOrNull() == item) return
        set(section, list, (listOf(item) + before.filter { it.id != item.id }).take(list.most))
    }

    fun remove(section: Section, list: OwnList, item: Item) =
        set(section, list, items(section, list).filter { it.id != item.id })
}

/**
 * Kept like the login: in private storage, out of backups, and deleted when logging out. Whole
 * items are kept, so the lists can be shown without asking the provider for anything.
 */
class PrivateLibrary(context: Context) : Library {
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val known = mutableMapOf<String, List<Item>>()

    override fun items(section: Section, list: OwnList): List<Item> =
        known.getOrPut("$section $list") { read("$section $list") }

    override fun set(section: Section, list: OwnList, items: List<Item>) {
        known["$section $list"] = items
        preferences.edit { putString("$section $list", JsonArray(items.map(::write)).toString()) }
    }

    override fun clear() {
        known.clear()
        preferences.edit { clear() }
    }

    private fun read(key: String): List<Item> = try {
        val saved = preferences.getString(key, null)?.let(Json::parseToJsonElement) as? JsonArray
        saved.orEmpty().mapNotNull { (it as? JsonObject)?.let(::read) }
    } catch (_: SerializationException) {
        emptyList()
    }

    private fun write(item: Item) = buildJsonObject {
        put("id", item.id)
        put("name", item.name)
        put("kind", item.kind.name)
        item.number?.let { put("number", it) }
        item.picture?.let { put("picture", it) }
        item.format?.let { put("format", it) }
        item.year?.let { put("year", it) }
        item.guide?.let { put("guide", it) }
    }

    private fun read(entry: JsonObject): Item? {
        fun text(key: String) = (entry[key] as? JsonPrimitive)?.contentOrNull
        return Item(
            id = text("id") ?: return null,
            name = text("name") ?: return null,
            number = (entry["number"] as? JsonPrimitive)?.intOrNull,
            picture = text("picture"),
            kind = Kind.entries.firstOrNull { it.name == text("kind") } ?: return null,
            format = text("format"),
            year = text("year"),
            guide = text("guide"),
        )
    }
}
