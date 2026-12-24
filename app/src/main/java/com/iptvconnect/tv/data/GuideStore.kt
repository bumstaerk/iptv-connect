package com.iptvconnect.tv.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.iptvconnect.tv.source.Programme
import java.io.File

/** What is on, as last fetched. Channels go by the name the TV guide has for them. */
interface GuideStore {
    /** What is on between [from] and [until], in order, for those of [channels] that are known. */
    fun programmes(channels: Collection<String>, from: Long, until: Long): Map<String, List<Programme>>

    /** When the guide was last fetched to the end; 0 if never. */
    fun completedAt(): Long

    /** Takes in a fresh guide. What was known about a channel stays until the first news of it. */
    fun startUpdate(): Update

    /** Deletes everything. Later calls, from requests still under way, do nothing. */
    fun discard()

    interface Update {
        fun add(channel: String, programme: Programme)
        fun finish()
    }
}

/**
 * A guide can hold hundreds of thousands of programmes, so it goes to a database a few at a time
 * and never has to fit in memory. When storage fails, the guide is merely missing.
 */
class DatabaseGuideStore(
    context: Context,
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
) : GuideStore {
    private var discarded = false

    private val database = object : SQLiteOpenHelper(context, file.path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE programme (channel TEXT, start INTEGER, stop INTEGER, title TEXT, " +
                    "PRIMARY KEY (channel, start)) WITHOUT ROWID",
            )
            db.execSQL("CREATE TABLE completed (at INTEGER)")
        }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    }

    override fun programmes(
        channels: Collection<String>, from: Long, until: Long,
    ): Map<String, List<Programme>> = using(emptyMap()) { db ->
        channels.toSet().associateWith { channel ->
            db.rawQuery(
                "SELECT start, stop, title FROM programme " +
                    "WHERE channel = ? AND stop > CAST(? AS INTEGER) AND start < CAST(? AS INTEGER) " +
                    "ORDER BY start LIMIT 50",
                arrayOf(channel, "$from", "$until"),
            ).use { row ->
                buildList {
                    while (row.moveToNext()) {
                        add(Programme(row.getString(2), row.getLong(0), row.getLong(1)))
                    }
                }
            }
        }.filterValues { it.isNotEmpty() }
    }

    override fun completedAt(): Long = using(0L) { db ->
        db.rawQuery("SELECT MAX(at) FROM completed", null).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }
    }

    override fun startUpdate() = object : GuideStore.Update {
        private val renewed = mutableSetOf<String>()
        private val waiting = mutableListOf<Pair<String, Programme>>()

        override fun add(channel: String, programme: Programme) {
            waiting += channel to programme
            if (waiting.size >= BATCH) store()
        }

        override fun finish() {
            store()
            transaction { db ->
                db.execSQL("DELETE FROM programme WHERE stop < ?", arrayOf(now()))
                db.execSQL("DELETE FROM completed")
                db.execSQL("INSERT INTO completed VALUES (?)", arrayOf(now()))
            }
        }

        private fun store() {
            transaction { db ->
                db.compileStatement("INSERT OR REPLACE INTO programme VALUES (?, ?, ?, ?)").use { row ->
                    waiting.forEach { (channel, programme) ->
                        if (renewed.add(channel)) {
                            db.execSQL("DELETE FROM programme WHERE channel = ?", arrayOf(channel))
                        }
                        row.bindString(1, channel)
                        row.bindLong(2, programme.start)
                        row.bindLong(3, programme.end)
                        row.bindString(4, programme.title)
                        row.executeInsert()
                    }
                }
            }
            waiting.clear()
        }
    }

    @Synchronized
    override fun discard() {
        discarded = true
        database.close()
        SQLiteDatabase.deleteDatabase(file)
    }

    private fun transaction(block: (SQLiteDatabase) -> Unit) = using(Unit) { db ->
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    private fun <T> using(otherwise: T, block: (SQLiteDatabase) -> T): T {
        if (discarded) return otherwise
        return try {
            file.parentFile?.mkdirs()
            block(database.writableDatabase)
        } catch (_: SQLiteException) {
            otherwise
        }
    }

    private companion object {
        const val BATCH = 1_000
    }
}
