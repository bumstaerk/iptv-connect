package com.iptvconnect.tv.data

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The lists of the current login, as last seen. Works for any kind of source. */
interface ChannelCache {
    fun categories(section: Section): Saved<List<Category>>?
    fun items(section: Section, category: Category): Saved<List<Item>>?
    fun save(section: Section, categories: List<Category>)
    fun save(section: Section, category: Category, items: List<Item>)

    /** How much is in each category, by id, as far as that has been seen. */
    fun counts(section: Section): Map<String, Int>
    fun saveCounts(section: Section, counts: Map<String, Int>)

    /** Deletes everything. Later saves, from requests still under way, are ignored. */
    fun discard()
}

class Saved<T>(val value: T, val ageMillis: Long)

/**
 * One small binary file per list: reading tens of thousands of channels this way is far quicker on
 * a TV than parsing text. A file that is missing or damaged counts as not saved.
 */
class DiskChannelCache(
    private val folder: File,
    private val now: () -> Long = System::currentTimeMillis,
) : ChannelCache {
    private var discarded = false

    override fun categories(section: Section) =
        read(fileFor(section)) { Category(readUTF(), readUTF()) }

    override fun items(section: Section, category: Category) = read(fileFor(section, category)) {
        Item(
            id = readUTF(),
            name = readUTF(),
            number = readInt().takeIf { it > 0 },
            picture = readUTF().ifEmpty { null },
            kind = section.kind,
            format = readUTF().ifEmpty { null },
            year = readUTF().ifEmpty { null },
            added = readLong().takeIf { it > 0 },
            category = readUTF().ifEmpty { null },
            guide = readUTF().ifEmpty { null },
        )
    }

    override fun save(section: Section, categories: List<Category>) =
        write(fileFor(section), categories) {
            writeUTF(it.id)
            writeUTF(it.name)
        }

    override fun save(section: Section, category: Category, items: List<Item>) =
        write(fileFor(section, category), items) {
            writeUTF(it.id)
            writeUTF(it.name)
            writeInt(it.number ?: 0)
            writeUTF(it.picture.orEmpty())
            writeUTF(it.format.orEmpty())
            writeUTF(it.year.orEmpty())
            writeLong(it.added ?: 0)
            writeUTF(it.category.orEmpty())
            writeUTF(it.guide.orEmpty())
        }

    override fun counts(section: Section) =
        read("${section.name}-counts") { readUTF() to readInt() }?.value.orEmpty().toMap()

    override fun saveCounts(section: Section, counts: Map<String, Int>) =
        write("${section.name}-counts", counts.toList()) { (id, count) ->
            writeUTF(id)
            writeInt(count)
        }

    @Synchronized
    override fun discard() {
        discarded = true
        folder.deleteRecursively()
    }

    @Synchronized
    private fun <T> read(name: String, entry: DataInputStream.() -> T): Saved<List<T>>? {
        val file = File(folder, name)
        if (discarded || !file.exists()) return null
        return try {
            DataInputStream(file.inputStream().buffered(BUFFER)).use { input ->
                if (input.readInt() != VERSION) return null
                val savedAt = input.readLong()
                val list = List(input.readInt()) { input.entry() }
                Saved(list, now() - savedAt)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) { // a negative size
            null
        }
    }

    @Synchronized
    private fun <T> write(name: String, list: List<T>, entry: DataOutputStream.(T) -> Unit) {
        if (discarded) return
        val unfinished = File(folder, "$name.new")
        try {
            folder.mkdirs()
            DataOutputStream(unfinished.outputStream().buffered(BUFFER)).use { output ->
                output.writeInt(VERSION)
                output.writeLong(now())
                output.writeInt(list.size)
                list.forEach { output.entry(it) }
            }
            if (!unfinished.renameTo(File(folder, name))) unfinished.delete()
        } catch (_: IOException) {
            // A full disk only costs the quick start.
            unfinished.delete()
        }
    }

    private val Section.kind
        get() = when (this) {
            Section.Live -> Kind.Channel
            Section.Films -> Kind.Film
            Section.Shows -> Kind.Show
        }

    private fun fileFor(section: Section) = "${section.name}-categories"

    // Ids come from the provider, so they are not safe as file names.
    private fun fileFor(section: Section, category: Category) =
        MessageDigest.getInstance("SHA-256")
            .digest(category.id.toByteArray())
            .joinToString("", prefix = "${section.name}-") { "%02x".format(it) }

    private companion object {
        const val VERSION = 4
        const val BUFFER = 64 * 1024
    }
}
