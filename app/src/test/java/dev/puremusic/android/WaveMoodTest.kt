package dev.puremusic.android

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.WaveMood
import dev.puremusic.android.domain.WaveMoodPresets
import dev.puremusic.android.domain.decodeWaveMood
import dev.puremusic.android.domain.encodeWaveMood
import dev.puremusic.android.domain.myWave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveMoodTest {
    private val calm = TrackEntity(uri = "file:///calm", title = "Calm", artist = "A")
    private val fast = TrackEntity(uri = "file:///fast", title = "Fast", artist = "B")
    private val bright = TrackEntity(uri = "file:///bright", title = "Bright", artist = "C")
    private val analyses = mapOf(
        calm.uri to AnalysisEntity(
            uri = calm.uri,
            bpm = 70,
            keyName = "A min",
            camelot = "8A",
            loudnessDb = -22f,
            lufs = -22f,
        ),
        fast.uri to AnalysisEntity(
            uri = fast.uri,
            bpm = 165,
            keyName = "C maj",
            camelot = "8B",
            loudnessDb = -6f,
            lufs = -7f,
        ),
        bright.uri to AnalysisEntity(
            uri = bright.uri,
            bpm = 110,
            keyName = "D maj",
            camelot = "10B",
            loudnessDb = -14f,
            lufs = -14f,
        ),
    )

    @Test
    fun `mood encoding sanitizes clamps and round trips`() {
        val mood = WaveMood(0.2f, 0.8f, 0.1f, 0.9f)
        assertEquals(mood, decodeWaveMood(encodeWaveMood(mood)))
        assertEquals(WaveMood(1f, 0f, 0.5f, 0.5f), decodeWaveMood("2,-1,0.5,0.5"))
        assertTrue(decodeWaveMood("bad").isNeutral)
        assertTrue(decodeWaveMood(null).isNeutral)
        assertTrue(decodeWaveMood("0.5,0.5,0.5,0.5").isNeutral)
    }

    @Test
    fun `presets and summary describe the selected mood`() {
        assertTrue(WaveMoodPresets.presets.size >= 5)
        val energetic = WaveMoodPresets.presets.first { it.id == "energetic" }
        assertTrue(energetic.mood.energy > 0.8f)
        assertEquals("Настроение волны: Энергичное", energetic.mood.summary())
        assertEquals("Подобрано по лайкам и недавнему", WaveMood().summary())
        val custom = WaveMood(tempo = 0.9f, energy = 0.85f, valence = 0.5f, novelty = 0.5f)
        assertEquals("Волна: быстрее, энергичнее", custom.summary())
    }

    @Test
    fun `energetic mood picks fast loud major track while calm mood picks slow quiet one`() {
        val energetic = myWave(
            tracks = listOf(calm, fast, bright),
            seedArtist = null,
            seed = 7L,
            analyses = analyses,
            mood = WaveMood(tempo = 1f, energy = 1f, valence = 1f, novelty = 0.5f),
        )
        assertEquals("Fast", energetic.first().title)
        val calmWave = myWave(
            tracks = listOf(calm, fast, bright),
            seedArtist = null,
            seed = 7L,
            analyses = analyses,
            mood = WaveMood(tempo = 0f, energy = 0f, valence = 0f, novelty = 0.5f),
        )
        assertEquals("Calm", calmWave.first().title)
        assertEquals(3, calmWave.size)
    }

    @Test
    fun `dark mood prefers minor key and novelty favours unplayed tracks`() {
        val minor = TrackEntity(uri = "file:///minor", title = "Minor", artist = "Same")
        val major = TrackEntity(uri = "file:///major", title = "Major", artist = "Same")
        val minorAnalysis = AnalysisEntity(uri = minor.uri, bpm = 110, keyName = "A min", camelot = "8A", loudnessDb = -14f, lufs = -14f)
        val majorAnalysis = AnalysisEntity(uri = major.uri, bpm = 110, keyName = "C maj", camelot = "8B", loudnessDb = -14f, lufs = -14f)
        val dark = myWave(
            tracks = listOf(major, minor),
            seedArtist = null,
            seed = 3L,
            analyses = mapOf(minor.uri to minorAnalysis, major.uri to majorAnalysis),
            mood = WaveMood(tempo = 0.5f, energy = 0.5f, valence = 0f, novelty = 0.5f),
        )
        assertEquals("Minor", dark.first().title)

        val familiar = TrackEntity(uri = "file:///familiar", title = "Familiar", artist = "X", liked = true, playCount = 6)
        val fresh = TrackEntity(uri = "file:///fresh", title = "Fresh", artist = "X")
        val sameAnalysis = majAnalysis(uri = familiar.uri)
        val sameForFresh = majAnalysis(uri = fresh.uri)
        val noveltyWave = myWave(
            tracks = listOf(familiar, fresh),
            seedArtist = null,
            seed = 3L,
            analyses = mapOf(familiar.uri to sameAnalysis, fresh.uri to sameForFresh),
            mood = WaveMood(tempo = 0.5f, energy = 0.5f, valence = 0.5f, novelty = 1f),
        )
        assertEquals("Fresh", noveltyWave.first().title)
        val familiarWave = myWave(
            tracks = listOf(fresh, familiar),
            seedArtist = null,
            seed = 3L,
            analyses = mapOf(familiar.uri to sameAnalysis, fresh.uri to sameForFresh),
            mood = WaveMood(tempo = 0.5f, energy = 0.5f, valence = 0.5f, novelty = 0f),
        )
        assertEquals("Familiar", familiarWave.first().title)
    }

    private fun majAnalysis(uri: String) = AnalysisEntity(
        uri = uri,
        bpm = 110,
        keyName = "C maj",
        camelot = "8B",
        loudnessDb = -14f,
        lufs = -14f,
    )
}
