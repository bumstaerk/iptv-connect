package com.iptvconnect.tv.data

import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Section
import java.text.Normalizer

/** The best matches, and how many there were in all. */
data class Found(val items: List<Item>, val total: Int)

/** Names prepared for searching, so that tens of thousands can be gone through at every letter. */
class SearchIndex {
    private class Entry(val item: Item, val name: String)

    @Volatile
    private var entries = emptyMap<Section, List<Entry>>()

    operator fun contains(section: Section) = section in entries

    @Synchronized
    fun put(section: Section, items: List<Item>) {
        entries = entries + (section to items.map { Entry(it, simple(it.name)) })
    }

    @Synchronized
    fun clear() {
        entries = emptyMap()
    }

    /** Every word of [query] must be in the name. A number also finds the channels it begins. */
    fun find(section: Section, query: String): Found {
        val whole = simple(query)
        val words = whole.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return Found(emptyList(), 0)
        val number = whole.takeIf { it.all(Char::isDigit) }
        val ranked = List(RANKS) { mutableListOf<Item>() }
        var total = 0
        for (entry in entries[section].orEmpty()) {
            val rank = rank(entry, whole, words, number) ?: continue
            total++
            if (ranked[rank].size < MOST) ranked[rank] += entry.item
        }
        return Found(ranked.flatten().take(MOST), total)
    }

    private fun rank(entry: Entry, whole: String, words: List<String>, number: String?): Int? {
        val listed = if (number == null) null else entry.item.number?.toString()
        val name = entry.name
        return when {
            number != null && listed == number -> 0
            name == whole -> 1
            words.all { it in name } -> when {
                name.startsWith(whole) -> 2
                words.all { name.startsWith(it) || " $it" in name } -> 3
                else -> 5
            }
            number != null && listed != null && listed.startsWith(number) -> 4
            else -> null
        }
    }

    companion object {
        const val MOST = 60
        private const val RANKS = 6
        private val MARKS = Regex("\\p{Mn}+")

        /**
         * Lower case, without accents or punctuation, so that a name can be found with the letters
         * at hand: "ø" and "o" are the same, and so are "æ" and "ae".
         */
        fun simple(text: String): String {
            val plain = if (text.all { it.code < 128 }) text else {
                Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "")
            }
            val result = StringBuilder(plain.length)
            for (char in plain) {
                when (val lower = char.lowercaseChar()) {
                    'ø' -> result.append('o')
                    'æ' -> result.append("ae")
                    'œ' -> result.append("oe")
                    'ß' -> result.append("ss")
                    'đ', 'ð' -> result.append('d')
                    'ł' -> result.append('l')
                    '\'', '’' -> Unit
                    else -> if (lower.isLetterOrDigit()) result.append(lower)
                    else if (result.isNotEmpty() && result.last() != ' ') result.append(' ')
                }
            }
            return result.trimEnd().toString()
        }
    }
}
