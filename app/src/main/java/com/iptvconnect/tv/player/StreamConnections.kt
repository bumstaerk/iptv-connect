package com.iptvconnect.tv.player

import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Makes sure only one channel at a time is connected to the provider, because many accounts allow
 * a single connection. The player itself closes the old stream some time after starting the new
 * one, so the connections are cut here instead.
 */
class StreamConnections(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
) {
    private var current: Session? = null

    /** Cuts everything the previous channel had open before handing out the new one. */
    @Synchronized
    fun open(): Call.Factory {
        close()
        return Session().also { current = it }
    }

    @Synchronized
    fun close() {
        current?.end()
        current = null
        // HLS leaves idle connections behind for reuse; the provider may count those too. Closing
        // a secure one talks to the network, which Android forbids on the main thread.
        thread { http.connectionPool.evictAll() }
    }

    private inner class Session : Call.Factory {
        private val calls = Collections.newSetFromMap(WeakHashMap<Call, Boolean>())
        private var ended = false
        private var used = false

        @Synchronized
        override fun newCall(request: Request): Call {
            // Called on a loading thread, so here the idle ones are certain to be gone in time.
            if (!used) http.connectionPool.evictAll()
            used = true
            val call = http.newCall(request)
            // The player may still ask on behalf of a channel that was just left.
            if (ended) call.cancel() else calls += call
            return call
        }

        @Synchronized
        fun end() {
            ended = true
            calls.forEach { it.cancel() }
            calls.clear()
        }
    }
}
