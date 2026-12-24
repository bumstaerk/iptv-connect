package com.iptvconnect.tv.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.xtream.ProgrammeParser
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Enumeration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GuideStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private val file by lazy { temporary.root.resolve("guide/guide.db") }
    private var time = 1_000L

    private fun store() = DatabaseGuideStore(
        InstrumentationRegistry.getInstrumentation().targetContext, file,
    ) { time }

    private fun DatabaseGuideStore.fill(vararg programmes: Pair<String, Programme>) =
        startUpdate().run { programmes.forEach { add(it.first, it.second) }; finish() }

    @Test
    fun `keeps the guide over a restart and gives what is asked for`() {
        time = 200
        store().fill(
            "a" to Programme("Later", 300, 400), "a" to Programme("Now", 100, 300),
            "a" to Programme("Tomorrow", 9_000, 9_100), "b" to Programme("Æbler", 50, 500),
        )
        val found = store().programmes(listOf("a", "b", "c"), 200, 1_000)
        assertEquals(listOf("Now", "Later"), found["a"]?.map { it.title })
        assertEquals(listOf("Æbler"), found["b"]?.map { it.title })
        assertEquals(setOf("a", "b"), found.keys)
        assertEquals(200L, store().completedAt())
    }

    @Test
    fun `a new schedule replaces the old one, channel by channel`() {
        val store = store()
        store.fill("a" to Programme("Old", 100, 5_000), "b" to Programme("Stays", 100, 5_000))
        val update = store.startUpdate()
        repeat(1_000) { update.add("a", Programme("New $it", 200L + it, 5_000)) }
        // Broken off here: what came in counts, and the rest stays.
        assertEquals("New 0", store.programmes(listOf("a"), 200, 201)["a"]?.single()?.title)
        assertEquals("Stays", store.programmes(listOf("b"), 200, 201)["b"]?.single()?.title)
    }

    @Test
    fun `finishing throws away what is over`() {
        val store = store()
        store.fill("a" to Programme("Over", 100, 2_000))
        time = 3_000
        store.fill("b" to Programme("On", 2_500, 4_000))
        assertEquals(setOf("b"), store.programmes(listOf("a", "b"), 0, 9_000).keys)
        assertEquals(3_000L, store.completedAt())
    }

    @Test
    fun `logging out deletes it for good`() {
        val store = store()
        store.fill("a" to Programme("Now", 100, 300))
        val late = store.startUpdate()
        store.discard()
        late.add("a", Programme("Late", 100, 300))
        late.finish()
        assertFalse(file.exists())
        assertEquals(0, store().programmes(listOf("a"), 0, 1_000).size)
    }

    @Test
    fun `a damaged file only costs the guide`() {
        file.parentFile!!.mkdirs()
        file.writeText("not a database, but long enough to look at ".repeat(200))
        val store = store()
        assertEquals(0L, store.completedAt())
        store.fill("a" to Programme("Now", 100, 300))
    }

    @Test
    fun `a guide of 200,000 programmes goes through without being kept in memory`() {
        val channels = 5_000
        val each = 40
        // Made while it is read, like a download.
        val parts = sequence {
            yield("<tv>")
            repeat(channels) { channel ->
                repeat(each) {
                    val hour = "%02d".format(it / 2)
                    val from = if (it % 2 == 0) "0000" else "3000"
                    val to = if (it % 2 == 0) "2959" else "5959"
                    yield(
                        "<programme channel=\"c$channel\" start=\"19700101$hour$from +0000\" " +
                            "stop=\"19700101$hour$to +0000\"><title>Programme $it</title>" +
                            "<desc>${"Something happens. ".repeat(10)}</desc></programme>",
                    )
                }
            }
            yield("</tv>")
        }.map { it.byteInputStream() as InputStream }.iterator()
        val input = SequenceInputStream(object : Enumeration<InputStream> {
            override fun hasMoreElements() = parts.hasNext()
            override fun nextElement() = parts.next()
        })
        val store = store()
        val update = store.startUpdate()
        val start = System.nanoTime()
        ProgrammeParser.xmltv(input, 0, 24 * 3_600_000, update::add)
        update.finish()
        println("GUIDE filled in ${(System.nanoTime() - start) / 1_000_000} ms, ${file.length() / 1024} kB")
        val asked = System.nanoTime()
        val rows = store.programmes((100..110).map { "c$it" }, 5 * 3_600_000, 6 * 3_600_000)
        println("GUIDE read a screen in ${(System.nanoTime() - asked) / 1_000} us")
        assertEquals(11, rows.size)
        assertEquals(listOf("Programme 10", "Programme 11"), rows["c105"]?.map { it.title })
    }
}
