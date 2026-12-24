package com.iptvconnect.tv.data

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The lists of the current login, as last seen. Works for any kind of source. */
interface ChannelCache {
    fun categories(): Saved<List<Category>>?
    fun channels(category: Category): Saved<List<Channel>>?
    fun save(categories: List<Category>)
    fun save(category: Category, channels: List<Channel>)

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

    override fun categories() = read(CATEGORIES) { Category(readUTF(), readUTF()) }

    override fun channels(category: Category) = read(fileFor(category)) {
        Channel(
            id = readUTF(),
            name = readUTF(),
            number = readInt().takeIf { it > 0 },
            logo = readUTF().ifEmpty { null },
        )
    }

    override fun save(categories: List<Category>) = write(CATEGORIES, categories) {
        writeUTF(it.id)
        writeUTF(it.name)
    }

    override fun save(category: Category, channels: List<Channel>) =
        write(fileFor(category), channels) {
            writeUTF(it.id)
            writeUTF(it.name)
            writeInt(it.number ?: 0)
            writeUTF(it.logo.orEmpty())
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

    // Ids come from the provider, so they are not safe as file names.
    private fun fileFor(category: Category) = MessageDigest.getInstance("SHA-256")
        .digest(category.id.toByteArray())
        .joinToString("", prefix = "channels-") { "%02x".format(it) }

    private companion object {
        const val VERSION = 1
        const val CATEGORIES = "categories"
        const val BUFFER = 64 * 1024
    }
}
