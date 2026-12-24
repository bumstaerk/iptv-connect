package com.iptvconnect.tv.player

import com.iptvconnect.tv.ui.OneConnectionProvider
import java.io.IOException
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamConnectionsTest {
    @Test
    fun `a new channel cuts the old one and the old one cannot come back`() {
        OneConnectionProvider().use { provider ->
            fun request(path: String) =
                Request.Builder().url("http://127.0.0.1:${provider.port}/$path").build()

            val connections = StreamConnections()
            val old = connections.open()
            val stream = old.newCall(request("a")).execute().body.byteStream()
            assertEquals(0x47, stream.read())

            val new = connections.open()
            val started = System.nanoTime()
            assertThrows(IOException::class.java) { stream.readBytes() }
            assertTrue("cut at once", System.nanoTime() - started < 2_000_000_000)
            assertThrows(IOException::class.java) { old.newCall(request("late")).execute() }

            assertEquals(0x47, new.newCall(request("b")).execute().body.byteStream().read())
            assertEquals(listOf("/a", "/b"), provider.requests)
            assertEquals(1, provider.mostAtOnce)
            connections.close()
        }
    }
}
