package dev.puremusic.android

import dev.puremusic.android.domain.Stem
import dev.puremusic.android.domain.StemKeys
import dev.puremusic.android.domain.StemManifest
import dev.puremusic.android.domain.StemMix
import dev.puremusic.android.domain.TrackStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StemsTest {
    @Test
    fun stemsAreInModelOutputOrder() {
        assertEquals(listOf("drums", "bass", "other", "vocals"), Stem.entries.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), Stem.entries.map { it.index })
        assertEquals("vocals.wav", Stem.VOCALS.fileName)
        assertTrue(Stem.entries.all { it.title.isNotBlank() })
    }

    @Test
    fun cacheKeyIsStableHashOfFileVersion() {
        val a = StemKeys.forTrack("file:///music/song.mp3", 5_000_000L, 180_000L)
        val b = StemKeys.forTrack("file:///music/song.mp3", 5_000_000L, 180_000L)
        val c = StemKeys.forTrack("file:///music/song.mp3", 5_000_001L, 180_000L)
        assertEquals(a, b)
        assertTrue(StemKeys.isValid(a))
        assertTrue(a != c)
        assertTrue(!StemKeys.isValid(".."))
    }

    @Test
    fun manifestRoundTripsThroughJson() {
        val manifest = StemManifest(key = "0123456789abcdef01234567", sampleRate = 44_100, frames = 123_456, codec = "pcm16", createdAt = 1_700_000_000_000L)
        val decoded = StemManifest.decode(manifest.toJson())
        assertNotNull(decoded)
        assertEquals(manifest, decoded)
    }

    @Test
    fun manifestRejectsGarbage() {
        assertNull(StemManifest.decode(null))
        assertNull(StemManifest.decode(""))
        assertNull(StemManifest.decode("{\"key\":\"x\"}"))
        assertNull(StemManifest.decode("{\"key\":\"x\",\"sampleRate\":44100,\"frames\":0}"))
    }

    @Test
    fun minusFadesVocalsAndAcapellaFadesMusic() {
        val minusOff = StemMix.gains(TrackStyle.MINUS, 0f)!!
        assertEquals(1f, minusOff.vocals, 1e-6f)
        assertEquals(1f, minusOff.music, 1e-6f)

        val minusFull = StemMix.gains(TrackStyle.MINUS, 1f)!!
        assertEquals(0f, minusFull.vocals, 1e-6f)
        assertEquals(1f, minusFull.music, 1e-6f)

        val minusHalf = StemMix.gains(TrackStyle.MINUS, 0.5f)!!
        assertEquals(0.5f, minusHalf.vocals, 1e-6f)
        assertEquals(1f, minusHalf.music, 1e-6f)

        val acapellaFull = StemMix.gains(TrackStyle.ACAPELLA, 1f)!!
        assertEquals(1f, acapellaFull.vocals, 1e-6f)
        assertEquals(0f, acapellaFull.music, 1e-6f)

        val acapellaHalf = StemMix.gains(TrackStyle.ACAPELLA, 0.5f)!!
        assertEquals(0.5f, acapellaHalf.music, 1e-6f)
        assertEquals(1f, acapellaHalf.vocals, 1e-6f)
        assertNull(StemMix.gains(TrackStyle.NIGHTCORE, 0.5f))
        assertNull(StemMix.gains(TrackStyle.CHOPPED_SCREWED, 0.5f))
    }

    @Test
    fun musicGainAppliesToNonVocalStems() {
        val gains = StemMix.gains(TrackStyle.ACAPELLA, 0.75f)!!
        assertEquals(1f, StemMix.gainFor(gains, Stem.VOCALS), 1e-6f)
        assertEquals(0.25f, StemMix.gainFor(gains, Stem.DRUMS), 1e-6f)
        assertEquals(0.25f, StemMix.gainFor(gains, Stem.BASS), 1e-6f)
        assertEquals(0.25f, StemMix.gainFor(gains, Stem.OTHER), 1e-6f)
    }

    @Test
    fun stemStylesRequireStems() {
        assertTrue(TrackStyle.MINUS.needsStems)
        assertTrue(TrackStyle.ACAPELLA.needsStems)
        assertTrue(TrackStyle.MINUS.supported && TrackStyle.ACAPELLA.supported)
        assertTrue(!TrackStyle.NIGHTCORE.needsStems)
    }
}
