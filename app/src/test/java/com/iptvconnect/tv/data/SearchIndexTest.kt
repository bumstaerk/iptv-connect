package com.iptvconnect.tv.data

import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexTest {
    private val index = SearchIndex()

    private fun put(vararg names: String) = index.put(
        Section.Live, names.mapIndexed { i, name -> Item("$i", name, number = 100 + i) },
    )

    private fun find(query: String) = index.find(Section.Live, query).items.map { it.name }

    @Test
    fun `accents, case and punctuation don't matter`() {
        put("Rødgrød med fløde", "Ærø TV", "Åben kanal", "Señor-Ñandú", "D'Artagnan")
        assertEquals(listOf("Rødgrød med fløde"), find("rodgrod"))
        assertEquals(listOf("Rødgrød med fløde"), find("RØDGRØD FLØDE"))
        assertEquals(listOf("Ærø TV"), find("aero"))
        assertEquals(listOf("Åben kanal"), find("aben"))
        assertEquals(listOf("Señor-Ñandú"), find("senor nandu"))
        assertEquals(listOf("D'Artagnan"), find("dartagnan"))
    }

    @Test
    fun `the closest names come first`() {
        put("My Sporting life", "Best of Sport", "Transport", "Sport", "Sport 1", "News")
        assertEquals(
            listOf("Sport", "Sport 1", "My Sporting life", "Best of Sport", "Transport"),
            find("sport"),
        )
        assertEquals(listOf("Best of Sport"), find("sport best"))
    }

    @Test
    fun `a number finds the channel with it first`() {
        put("One", "Two", "Channel 101", "Three")
        assertEquals(listOf("Two", "Channel 101"), find("101"))
        assertEquals(listOf("Channel 101", "One", "Two", "Three"), find("10"))
    }

    @Test
    fun `blank, unknown and unloaded find nothing`() {
        put("News")
        assertEquals(0, index.find(Section.Live, " ?! ").total)
        assertEquals(0, index.find(Section.Live, "xyz").total)
        assertEquals(0, index.find(Section.Films, "news").total)
    }

    @Test
    fun `a hundred thousand names are searched quickly, and only some shown`() {
        index.put(Section.Films, List(100_000) { Item("$it", "Ørkenens film number $it") })
        index.find(Section.Films, "orkenens")
        val start = System.nanoTime()
        val found = index.find(Section.Films, "orkenens numb")
        val millis = (System.nanoTime() - start) / 1_000_000
        assertEquals(100_000, found.total)
        assertEquals(SearchIndex.MOST, found.items.size)
        assertTrue("took $millis ms", millis < 1_000)
    }
}
