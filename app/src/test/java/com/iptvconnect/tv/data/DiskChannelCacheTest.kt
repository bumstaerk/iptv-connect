package com.iptvconnect.tv.data

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiskChannelCacheTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private lateinit var folder: File
    private var time = 1_000L
    private val news = Category("1", "News")
    private val channels = listOf(
        Channel("10", "Ærø TV", 7, "http://img.example/a.png"),
        Channel("11", "No extras"),
    )

    @Before
    fun prepare() { folder = File(temporary.root, "lists") }

    private fun cache() = DiskChannelCache(folder) { time }

    @Test
    fun `lists survive a restart and know their age`() {
        cache().save(listOf(news))
        cache().save(news, channels)
        time += 500
        assertEquals(listOf(news), cache().categories()?.value)
        assertEquals(channels, cache().channels(news)?.value)
        assertEquals(500L, cache().channels(news)?.ageMillis)
        assertNull(cache().channels(Category("2", "Sport")))
    }

    @Test
    fun `strange category ids stay inside the folder`() {
        val strange = Category("../../x/æ\u0000", "Strange")
        cache().save(strange, channels)
        assertEquals(channels, cache().channels(strange)?.value)
        assertEquals(1, folder.listFiles()?.size)
    }

    @Test
    fun `damaged files count as missing`() {
        cache().save(news, channels)
        val file = folder.listFiles()!!.single()
        val whole = file.readBytes()
        for (size in 0 until whole.size) {
            file.writeBytes(whole.copyOf(size))
            assertNull("cut to $size", cache().channels(news))
        }
        file.writeBytes(ByteArray(16) + ByteArray(4) { -1 })
        assertNull(cache().channels(news))
    }

    @Test
    fun `a discarded cache deletes its files and stays empty`() {
        val cache = cache()
        cache.save(news, channels)
        cache.discard()
        assertFalse(folder.exists())
        cache.save(news, channels) // a request that finishes after logging out
        assertFalse(folder.exists())
    }

    @Test
    fun `holds a very long list`() {
        val many = List(50_000) { Channel("$it", "Channel $it", it + 1, "http://img.example/$it") }
        cache().save(news, many)
        assertEquals(many, cache().channels(news)?.value)
    }
}
