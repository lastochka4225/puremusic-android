package dev.puremusic.android

import dev.puremusic.android.domain.Lrc
import dev.puremusic.android.data.LyricsCache
import dev.puremusic.android.source.LyricsResult
import dev.puremusic.android.source.LyricsSource
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LyricsTest {
    @Test fun `multiple tags fractions offset metadata and stable sorting`() {
        val lines = Lrc.parse("[ar:Artist]\n[offset:-200]\n[01:02.345][00:02.5] Chorus\n[00:01:25] First\n[00:03.00]\n[00:99]bad")
        assertEquals(listOf(1050L, 2300L, 2800L, 62145L), lines.map { it.timeMs })
        assertEquals(listOf("First", "Chorus", "", "Chorus"), lines.map { it.text })
        assertEquals(-1, Lrc.activeIndex(lines, 0))
        assertEquals(1, Lrc.activeIndex(lines, 2300))
        assertEquals(2, Lrc.activeIndex(lines, 4000))
        assertEquals(3, Lrc.activeIndex(lines, 100000))
    }
    @Test fun `plain text has no timestamps and repeated verses remain`() {
        assertTrue(Lrc.parse("Just words").isEmpty())
        assertEquals("Again\nAgain", LyricsSource.displayLyrics(LyricsResult(null, "[00:01]Again\n[00:02]Again")))
        assertNull(LyricsSource.parseGetResponse("""{"plainLyrics":null,"syncedLyrics":null}"""))
        assertTrue(LyricsSource.parseGetResponse("""{"instrumental":true}""")!!.instrumental)
    }
    @Test fun `search prefers matching artist title duration and synchronized text`() {
        val json = """[{"trackName":"Other","artistName":"Wrong","plainLyrics":"wrong"},{"trackName":"Song","artistName":"Artist","duration":180,"syncedLyrics":"[00:01]Right"}]"""
        assertEquals("[00:01]Right", LyricsSource.parseSearchResponse(json, "Song", "Artist", 180)?.synced)
        assertNull(LyricsSource.parseSearchResponse(json, "Unrelated", "Nobody", 200))
    }
    @Test fun `cache persists and separates metadata keys`() {
        val dir = File("build/tmp/lyrics-test-${System.nanoTime()}").apply { check(mkdirs()) }
        try {
            val cache = LyricsCache(dir)
            val key = cache.key("Song", "Artist", "Album", 180)
            assertNull(cache.read(key))
            val result = LyricsResult("Words", "[00:01]Words")
            cache.write(key, result)
            assertEquals(result, LyricsCache(dir).read(key))
            assertNull(cache.read(cache.key("Song", "Other", "Album", 180)))
            dir.listFiles()!!.first().writeText("broken")
            assertNull(cache.read(key))
        } finally { dir.deleteRecursively() }
    }
}
