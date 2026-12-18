package dev.puremusic.android

import dev.puremusic.android.domain.decodeSearchHistory
import dev.puremusic.android.domain.encodeSearchHistory
import dev.puremusic.android.domain.resumePositionMs
import dev.puremusic.android.domain.updateSearchHistory
import dev.puremusic.android.playback.nextPlaybackSpeed
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test
    fun `history deduplicates case-insensitively and caps length`() {
        var history = emptyList<String>()
        history = updateSearchHistory(history, "  Кино   Северный ")
        history = updateSearchHistory(history, "Radiohead")
        history = updateSearchHistory(history, "кино северный")
        assertEquals(listOf("кино северный", "Radiohead"), history)
        val capped = updateSearchHistory((1..12).map { "q$it" }, "new", limit = 12)
        assertEquals(12, capped.size)
        assertEquals("new", capped.first())
        assertEquals(emptyList<String>(), updateSearchHistory(emptyList(), "   "))
    }

    @Test
    fun `history round trips unicode and spaces through encoding`() {
        val queries = listOf("Кино - Звезда по имени Солнце", "radio head", "100% & more")
        assertEquals(queries, decodeSearchHistory(encodeSearchHistory(queries)))
        assertEquals(emptyList<String>(), decodeSearchHistory(null))
    }

    @Test
    fun `resume position ignores start and near-end positions`() {
        assertEquals(0L, resumePositionMs(1_000L, 200_000L))
        assertEquals(0L, resumePositionMs(198_000L, 200_000L))
        assertEquals(50_000L, resumePositionMs(50_000L, 200_000L))
        assertEquals(50_000L, resumePositionMs(50_000L, 0L))
    }

    @Test
    fun `podcast speed cycles through presets and wraps to normal`() {
        assertEquals(1.25f, nextPlaybackSpeed(1f), 0.001f)
        assertEquals(1.5f, nextPlaybackSpeed(1.25f), 0.001f)
        assertEquals(2f, nextPlaybackSpeed(1.75f), 0.001f)
        assertEquals(1f, nextPlaybackSpeed(2f), 0.001f)
    }
}
