package com.iptvconnect.tv.data

import android.content.Context
import androidx.core.content.edit
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind

/** How far a film or episode has been watched, in milliseconds. */
data class Progress(val position: Long, val duration: Long) {
    /** The credits count as the end. */
    val watched get() = position >= duration * 0.95

    val fraction get() = (position.toFloat() / duration).coerceIn(0f, 1f)
}

interface ProgressStore {
    fun get(item: Item): Progress?
    fun set(item: Item, progress: Progress)

    /** Ids of the films that were started but not finished. */
    fun unfinishedFilms(): Set<String>
    fun clear()
}

/** Kept like the login: in private storage, out of backups, and deleted when logging out. */
class PrivateProgressStore(context: Context) : ProgressStore {
    private val preferences = context.getSharedPreferences("progress", Context.MODE_PRIVATE)

    override fun get(item: Item): Progress? = read(preferences.getString(key(item), null))

    override fun unfinishedFilms() = preferences.all
        .filter { (key, value) ->
            key.startsWith("${Kind.Film}:") && read(value as? String)?.watched == false
        }
        .keys.map { it.substringAfter(':') }.toSet()

    private fun read(saved: String?): Progress? {
        val parts = saved?.split("/") ?: return null
        val position = parts[0].toLongOrNull() ?: return null
        val duration = parts.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return Progress(position, duration)
    }

    override fun set(item: Item, progress: Progress) = preferences.edit {
        putString(key(item), "${progress.position}/${progress.duration}")
    }

    override fun clear() = preferences.edit { clear() }

    private fun key(item: Item) = "${item.kind}:${item.id}"
}
