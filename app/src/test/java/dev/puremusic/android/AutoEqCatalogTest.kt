package dev.puremusic.android

import dev.puremusic.android.source.AutoEqCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqCatalogTest {
    private val markdown = """
        # Recommended Results
        - [1Custom SA02](./crinacle/711%20in-ear/1Custom%20SA02)
        - [64 Audio A12t (CIEM)](./crinacle/711%20in-ear/64%20Audio%20A12t%20(CIEM))
        - [Sennheiser HD 650](./oratory1990/over-ear/Sennheiser%20HD%20650)
        not a link
    """.trimIndent()

    @Test
    fun `parses recommended markdown and builds raw autoeq urls`() {
        val entries = AutoEqCatalog.parseRecommended(markdown)
        assertEquals(3, entries.size)
        assertEquals("64 Audio A12t (CIEM)", entries[1].name)
        assertEquals("crinacle", entries[1].source)
        assertEquals("711 in-ear", entries[1].rig)
        assertEquals(
            "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/crinacle/711%20in-ear/64%20Audio%20A12t%20(CIEM)/64%20Audio%20A12t%20%28CIEM%29%20ParametricEQ.txt",
            entries[1].url,
        )
        assertEquals("Sennheiser HD 650", entries[2].name)
        assertEquals("over-ear", entries[2].rig)
    }

    @Test
    fun `filters by all query tokens and orders prefix matches first`() {
        val entries = AutoEqCatalog.parseRecommended(markdown)
        val hd = AutoEqCatalog.filterEntries(entries, "hd 650")
        assertEquals(listOf("Sennheiser HD 650"), hd.map { it.name })
        val audio = AutoEqCatalog.filterEntries(entries, "audio crinacle")
        assertEquals(listOf("64 Audio A12t (CIEM)"), audio.map { it.name })
        assertTrue(AutoEqCatalog.filterEntries(entries, "a").isEmpty())
        assertTrue(AutoEqCatalog.filterEntries(entries, "zzz").isEmpty())
    }

    @Test
    fun `device product names become catalog queries only when specific`() {
        assertEquals("Sony WH-1000XM4", dev.puremusic.android.source.deviceAutoEqQuery("  Sony   WH-1000XM4 "))
        assertEquals("Sennheiser HD 650", dev.puremusic.android.source.deviceAutoEqQuery("Sennheiser HD 650"))
        org.junit.Assert.assertNull(dev.puremusic.android.source.deviceAutoEqQuery("Wired Headset"))
        org.junit.Assert.assertNull(dev.puremusic.android.source.deviceAutoEqQuery(""))
        org.junit.Assert.assertNull(dev.puremusic.android.source.deviceAutoEqQuery(null))
    }
}
