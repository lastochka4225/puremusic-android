package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.dailyPlaylist
import dev.puremusic.android.domain.myWave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecommendationsTest {
    private val tracks = listOf(
        TrackEntity("1", "Creep", "Radiohead", liked = true),
        TrackEntity("2", "No Surprises", "Radiohead"),
        TrackEntity("3", "Звезда по имени Солнце", "Кино"),
        TrackEntity("4", "Группа крови", "Кино"),
        TrackEntity("5", "Bohemian Rhapsody", "Queen"),
    )

    @Test
    fun `my wave prioritizes current artist then liked artists and is deterministic`() {
        val wave = myWave(tracks, seedArtist = "Кино", seed = 42L, limit = 5)
        assertEquals("Кино", wave[0].artist)
        assertEquals("Кино", wave[1].artist)
        assertEquals("Radiohead", wave[2].artist)
        assertEquals(wave, myWave(tracks, seedArtist = "Кино", seed = 42L, limit = 5))
    }

    @Test
    fun `daily playlist is stable for the same day and puts liked tracks first`() {
        val day = LocalDate.of(2026, 12, 17)
        val daily = dailyPlaylist(tracks, day, limit = 20)
        assertEquals(5, daily.size)
        assertEquals("Creep", daily.first().title)
        assertEquals(daily, dailyPlaylist(tracks, day, limit = 20))
        assertEquals(listOf("Creep"), dailyPlaylist(tracks, day, limit = 1).map { it.title })
        assertTrue(dailyPlaylist(emptyList(), day).isEmpty())
    }
}
