package com.iptvconnect.tv.ui

import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** A made-up provider of one file. Slow, able to jump, and counting who is connected at once. */
class FileProvider(name: String) : AutoCloseable {
    private val file = checkNotNull(javaClass.getResourceAsStream("/$name")).readBytes()
    private val server = ServerSocket(0)
    val address = "http://127.0.0.1:${server.localPort}/movie/demo/pass1/"
    val starts = CopyOnWriteArrayList<Int>()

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
        val head = generateSequence { reader.readLine()?.ifEmpty { null } }.toList()
        val start = head.firstNotNullOfOrNull { line ->
            Regex("(?i)range: bytes=(\\d+)-.*").matchEntire(line)?.groupValues?.get(1)?.toInt()
        } ?: 0
        Thread.sleep(100) // as in OneConnectionProvider
        synchronized(this) {
            starts += start
            connected++
            mostAtOnce = maxOf(mostAtOnce, connected)
        }
        try {
            val output = it.getOutputStream()
            output.write(
                ("HTTP/1.1 206 Partial Content\r\nAccept-Ranges: bytes\r\nConnection: close\r\n" +
                    "Content-Length: ${file.size - start}\r\n" +
                    "Content-Range: bytes $start-${file.size - 1}/${file.size}\r\n\r\n").toByteArray(),
            )
            for (at in start until file.size step 2_000) {
                output.write(file, at, minOf(2_000, file.size - at))
                output.flush()
                Thread.sleep(5)
            }
        } catch (_: IOException) {
        } finally {
            synchronized(this) { connected-- }
        }
    }

    override fun close() = server.close()
}
