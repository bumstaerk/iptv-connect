package com.iptvconnect.tv.ui

import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A made-up provider that counts who is connected at the same time. Its channels stall after a
 * moment: that is when a player waiting for data is slowest to let go of the old connection.
 */
class OneConnectionProvider : AutoCloseable {
    private val server = ServerSocket(0)
    val port get() = server.localPort
    val requests = CopyOnWriteArrayList<String>()

    @Volatile var connected = 0
        private set
    @Volatile var mostAtOnce = 0
        private set

    init {
        thread(isDaemon = true) {
            try {
                while (true) server.accept().let { thread(isDaemon = true) { serve(it) } }
            } catch (_: IOException) {
            }
        }
    }

    private fun serve(socket: Socket): Unit = socket.use {
        val reader = it.getInputStream().bufferedReader()
        val path = reader.readLine()?.split(" ")?.getOrNull(1) ?: return
        while (!reader.readLine().isNullOrEmpty()) Unit
        // Noticing that the previous viewer hung up takes this test's threads a moment.
        Thread.sleep(100)
        synchronized(this) {
            requests += path
            connected++
            mostAtOnce = maxOf(mostAtOnce, connected)
        }
        try {
            // Empty transport-stream packets: valid, but never enough to start a picture.
            val packet = ByteArray(188) { -1 }.also { p ->
                p[0] = 0x47; p[1] = 0x1F; p[3] = 0x10
            }
            val output = it.getOutputStream()
            output.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n\r\n".toByteArray())
            repeat(20) { output.write(packet) }
            output.flush()
            // Then silence, until the viewer hangs up.
            while (it.getInputStream().read() != -1) Unit
        } catch (_: IOException) {
        } finally {
            synchronized(this) { connected-- }
        }
    }

    override fun close() = server.close()
}
