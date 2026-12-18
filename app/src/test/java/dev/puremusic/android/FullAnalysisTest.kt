package dev.puremusic.android

import dev.puremusic.android.analysis.AudioAnalysis
import dev.puremusic.android.analysis.BeatGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class FullAnalysisTest {
    private fun clickTrack(
        seconds: Int,
        sampleRate: Int = 11_025,
        accentPhase: Int = 0,
    ): FloatArray {
        val samples = FloatArray(seconds * sampleRate)
        val interval = sampleRate / 2 // 120 BPM
        var click = 0
        var beatIndex = 0
        while (click < samples.size) {
            val strong = beatIndex % 4 == accentPhase
            val frequency = if (strong) 80.0 else 1000.0
            val amplitude = if (strong) 1.0 else 0.5
            val length = minOf(sampleRate / 20, samples.size - click)
            for (i in 0 until length) {
                val envelope = exp(-i / (sampleRate / 250.0))
                samples[click + i] =
                    (amplitude * envelope * sin(2 * PI * frequency * i / sampleRate)).toFloat()
            }
            click += interval
            beatIndex++
        }
        return samples
    }

    @Test
    fun `full analysis builds beat timestamps downbeats and duration for the whole track`() {
        val sampleRate = 11_025
        val samples = clickTrack(seconds = 14, sampleRate = sampleRate, accentPhase = 2)
        val result = AudioAnalysis.analyze(samples, sampleRate)
        assertNotNull(result.bpm)
        assertTrue(result.beatTimesMs.size >= 24)
        assertTrue("last beat=${result.beatTimesMs.last()}", result.beatTimesMs.last() > 13_000L)
        assertEquals(4, result.meter)
        assertTrue(result.downbeatPhase in 0..3)
        assertTrue("confidence=${result.downbeatConfidence}", result.downbeatConfidence > 0.05f)
        assertEquals(14_000L, result.energySections.last().endMs)
        assertTrue(kotlin.math.abs(result.analyzedDurationMs - 14_000L) <= 50L)

        val grid = AudioAnalysis.estimateBeatGrid(samples, sampleRate, result.bpm)
        assertNotNull(grid)
        assertEquals(result.beatTimesMs, grid!!.beatsMs)
        assertEquals(result.downbeatPhase, grid.downbeatPhase)
        assertEquals(4, grid.meter)
        val firstDownbeat = grid.beatsMs[grid.downbeatPhase]
        assertTrue("first downbeat=$firstDownbeat", firstDownbeat in 850L..1_150L)
        assertEquals(firstDownbeat, grid.downbeatsMs.first())
        assertTrue("downbeat interval=${grid.downbeatsMs[1] - grid.downbeatsMs[0]}", kotlin.math.abs(grid.downbeatsMs[1] - grid.downbeatsMs[0] - 2_000L) <= 60L)
        assertTrue(grid.downbeatsMs.last() > 12_000L)
        assertTrue("interval=${grid.beatsMs[1] - grid.beatsMs[0]}", kotlin.math.abs(grid.beatsMs[1] - grid.beatsMs[0] - 500L) <= 30L)
    }

    @Test
    fun `beat grid helpers find nearest beat downbeat and index`() {
        val grid = BeatGrid(
            periodMs = 500,
            offsetMs = 100,
            beatsMs = listOf(100, 600, 1100, 1600, 2100, 2600),
            downbeatPhase = 1,
            meter = 4,
            downbeatConfidence = 0.4f,
        )
        assertEquals(listOf(600L, 2600L), grid.downbeatsMs)
        assertEquals(1100L, grid.nearestBeatMs(1050))
        assertEquals(2600L, grid.nearestDownbeatMs(1900))
        assertEquals(2, grid.beatIndexAt(1200))
        assertEquals(0, grid.beatIndexAt(50))
        assertEquals(5, grid.beatIndexAt(9999))
        assertEquals(BeatGrid(500, 100, emptyList()), BeatGrid(500, 100, emptyList()))
    }

    @Test
    fun `beat timestamps encode and decode compactly`() {
        assertEquals("", AudioAnalysis.encodeBeatTimes(emptyList()))
        val beats = listOf(0L, 500L, 1000L, 123456L)
        assertEquals(beats, AudioAnalysis.decodeBeatTimes(AudioAnalysis.encodeBeatTimes(beats)))
        assertEquals(emptyList<Long>(), AudioAnalysis.decodeBeatTimes(""))
        assertEquals(listOf(500L, 1000L), AudioAnalysis.decodeBeatTimes("500, bad, -4, 1000"))
    }

    @Test
    fun `chromagram samples the whole recording beyond the first thirty seconds`() {
        val sampleRate = 11_025
        val total = sampleRate * 36
        val samples = FloatArray(total)
        val start = sampleRate * 30
        for (i in start until total) {
            val t = (i - start).toDouble() / sampleRate
            samples[i] = (
                0.25 * sin(2 * PI * 261.63 * t) +
                    0.2 * sin(2 * PI * 329.63 * t) +
                    0.2 * sin(2 * PI * 392.0 * t)
                ).toFloat()
        }
        val chroma = AudioAnalysis.computeChroma(samples, sampleRate)
        assertTrue("chroma must not be limited to first 30 seconds", chroma.sum() > 0.0)
        assertEquals("C maj" to "8B", AudioAnalysis.detectKey(chroma))
    }
}
