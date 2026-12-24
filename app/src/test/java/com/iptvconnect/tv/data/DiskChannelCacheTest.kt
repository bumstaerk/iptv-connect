package com.iptvconnect.tv.data

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section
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
    private val live = Section.Live
    private var time = 1_000L
    private val news = Category("1", "News")
    private val channels = listOf(
        Item("10", "Ærø TV", 7, "http://img.example/a.png", guide = "aeroe.dk"),
        Item("11", "No extras"),
    )

    @Before
    fun prepare() { folder = File(temporary.root, "lists") }

    private fun cache() = DiskChannelCache(folder) { time }

    @Test
    fun `lists survive a restart and know their age`() {
        cache().save(live, listOf(news))
        cache().save(live, news, channels)
        time += 500
        assertEquals(listOf(news), cache().categories(live)?.value)
        assertEquals(channels, cache().items(live, news)?.value)
        assertEquals(500L, cache().items(live, news)?.ageMillis)
        assertNull(cache().items(live, Category("2", "Sport")))
    }

    @Test
    fun `sections with the same category id are kept apart`() {
        val films = listOf(Item("10", "Film", null, null, Kind.Film, "mkv", "1999", added = 5L, category = "7"))
        cache().save(live, news, channels)
        cache().save(Section.Films, news, films)
        assertEquals(channels, cache().items(live, news)?.value)
        assertEquals(films, cache().items(Section.Films, news)?.value)
        assertNull(cache().items(Section.Shows, news))
    }

    @Test
    fun `strange category ids stay inside the folder`() {
        val strange = Category("../../x/æ\u0000", "Strange")
        cache().save(live, strange, channels)
        assertEquals(channels, cache().items(live, strange)?.value)
        assertEquals(1, folder.listFiles()?.size)
    }

    @Test
    fun `damaged files count as missing`() {
        cache().save(live, news, channels)
        val file = folder.listFiles()!!.single()
        val whole = file.readBytes()
        for (size in 0 until whole.size) {
            file.writeBytes(whole.copyOf(size))
            assertNull("cut to $size", cache().items(live, news))
        }
        file.writeBytes(ByteArray(16) + ByteArray(4) { -1 })
        assertNull(cache().items(live, news))
    }

    @Test
    fun `a discarded cache deletes its files and stays empty`() {
        val cache = cache()
        cache.save(live, news, channels)
        cache.discard()
        assertFalse(folder.exists())
        cache.save(live, news, channels) // a request that finishes after logging out
        assertFalse(folder.exists())
    }

    @Test
    fun `counts are kept per section`() {
        cache().saveCounts(live, mapOf("1" to 42, "æ" to 0))
        assertEquals(mapOf("1" to 42, "æ" to 0), cache().counts(live))
        assertEquals(emptyMap<String, Int>(), cache().counts(Section.Films))
    }

    @Test
    fun `holds a very long list`() {
        val many = List(50_000) { Item("$it", "Channel $it", it + 1, "http://img.example/$it") }
        cache().save(live, news, many)
        assertEquals(many, cache().items(live, news)?.value)
    }
}
