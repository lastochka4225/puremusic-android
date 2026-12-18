package dev.puremusic.android

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.TrackSort
import dev.puremusic.android.domain.camelotCompatible
import dev.puremusic.android.domain.myWave
import dev.puremusic.android.domain.parseCamelot
import dev.puremusic.android.domain.sortTracks
import dev.puremusic.android.domain.tempoCompatible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CamelotTest {
    @Test
    fun `camelot compatibility follows same adjacent and relative rules`() {
        assertEquals(8 to 'B', parseCamelot("8B"))
        assertTrue(camelotCompatible("8B", "8B"))
        assertTrue(camelotCompatible("8B", "8A"))
        assertTrue(camelotCompatible("8B", "9B"))
        assertTrue(camelotCompatible("8B", "7B"))
        assertTrue(camelotCompatible("12A", "1A"))
        assertFalse(camelotCompatible("8B", "10B"))
        assertFalse(camelotCompatible("8B", "9A"))
        assertFalse(camelotCompatible("bad", "8B"))
    }

    @Test
    fun `tempo compatibility uses percent tolerance`() {
        assertTrue(tempoCompatible(120, 126))
        assertFalse(tempoCompatible(120, 130))
        assertFalse(tempoCompatible(null, 120))
        assertFalse(tempoCompatible(0, 120))
    }

    @Test
    fun `my wave boosts tracks compatible by tempo and camelot`() {
        val tracks = listOf(
            TrackEntity("seed", "Seed", "A"),
            TrackEntity("compatible", "Compatible", "B"),
            TrackEntity("slow", "Incompatible", "C"),
            TrackEntity("plain", "Plain", "D"),
        )
        val analyses = mapOf(
            "seed" to AnalysisEntity(uri = "seed", bpm = 120, keyName = "C maj", camelot = "8B"),
            "compatible" to AnalysisEntity(uri = "compatible", bpm = 121, keyName = "G maj", camelot = "9B"),
            "slow" to AnalysisEntity(uri = "slow", bpm = 80, keyName = "A min", camelot = "8A"),
        )
        val wave = myWave(tracks, seedArtist = null, seed = 7L, analyses = analyses, seedTrackUri = "seed")
        assertEquals("compatible", wave.first().uri)
    }

    @Test
    fun `tempo sort places analysed tracks first by bpm`() {
        val tracks = listOf(
            TrackEntity("a", "A"),
            TrackEntity("b", "B"),
            TrackEntity("c", "C"),
        )
        val analyses = mapOf(
            "a" to AnalysisEntity(uri = "a", bpm = 90),
            "b" to AnalysisEntity(uri = "b", bpm = 128),
        )
        assertEquals(listOf("b", "a", "c"), sortTracks(tracks, TrackSort.TEMPO, analyses).map { it.uri })
    }
}
