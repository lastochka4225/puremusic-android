package dev.puremusic.android

import dev.puremusic.android.analysis.AudioAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class AudioAnalysisTest {
    @Test
    fun `click track at 120 bpm is detected within tolerance`() {
        val sampleRate = 11025
        val samples = FloatArray(sampleRate * 8)
        val interval = sampleRate / 2 // 120 BPM
        var click = 0
        while (click < samples.size) {
            val length = minOf(sampleRate / 20, samples.size - click)
            for (i in 0 until length) {
                val envelope = exp(-i / (sampleRate / 400.0))
                samples[click + i] = (0.8 * envelope * sin(2 * PI * 1000.0 * i / sampleRate)).toFloat()
            }
            click += interval
        }
        val bpm = AudioAnalysis.estimateBpm(samples, sampleRate)
        assertNotNull(bpm)
        assertTrue("expected ~120, got $bpm", abs(bpm!! - 120) <= 4)
    }

    @Test
    fun `key profile matching returns C major and its camelot code`() {
        val chroma = doubleArrayOf(10.0, 0.2, 0.3, 0.2, 8.0, 0.4, 0.3, 7.0, 0.2, 0.3, 0.4, 0.2)
        val key = AudioAnalysis.detectKey(chroma)
        assertEquals("C maj" to "8B", key)
        assertNull(AudioAnalysis.detectKey(DoubleArray(12)))
    }

    @Test
    fun `levels report rms and peak in decibels`() {
        val sampleRate = 8000
        val samples = FloatArray(sampleRate) { i -> (0.5 * sin(2 * PI * 440.0 * i / sampleRate)).toFloat() }
        val (rmsDb, peakDb) = AudioAnalysis.measureLevels(samples)
        assertEquals(-9.03f, rmsDb, 0.3f)
        assertEquals(-6.02f, peakDb, 0.2f)
        val (silentRms, silentPeak) = AudioAnalysis.measureLevels(FloatArray(100))
        assertEquals(-120f, silentRms, 0.01f)
        assertEquals(-120f, silentPeak, 0.01f)
    }

    @Test
    fun `chromagram of a C major chord matches C major key`() {
        val sampleRate = 11025
        val samples = FloatArray(sampleRate * 3) { i ->
            val t = i.toDouble() / sampleRate
            (0.25 * sin(2 * PI * 261.63 * t) + 0.2 * sin(2 * PI * 329.63 * t) + 0.2 * sin(2 * PI * 392.0 * t)).toFloat()
        }
        val chroma = AudioAnalysis.computeChroma(samples, sampleRate)
        assertEquals("C maj" to "8B", AudioAnalysis.detectKey(chroma))
    }

    @Test
    fun `beat grid finds phase and period for a 120 bpm click track`() {
        val sampleRate = 11025
        val samples = FloatArray(sampleRate * 8)
        val interval = sampleRate / 2
        var click = 0
        while (click < samples.size) {
            val length = minOf(sampleRate / 20, samples.size - click)
            for (i in 0 until length) {
                val envelope = exp(-i / (sampleRate / 400.0))
                samples[click + i] = (0.8 * envelope * sin(2 * PI * 1000.0 * i / sampleRate)).toFloat()
            }
            click += interval
        }
        val grid = AudioAnalysis.estimateBeatGrid(samples, sampleRate, 120)
        assertNotNull(grid)
        assertEquals(500L, grid!!.periodMs)
        assertTrue("offset=${grid.offsetMs}", grid.offsetMs in 0L..500L)
        val distanceToBeat = minOf(grid.offsetMs, abs(500L - grid.offsetMs))
        assertTrue("phase distance=$distanceToBeat", distanceToBeat <= 120L)
        assertTrue(grid.beatsMs.size >= 10)
        assertTrue(abs((grid.beatsMs[1] - grid.beatsMs[0]) - 500L) <= 20L)
        assertNull(AudioAnalysis.estimateBeatGrid(samples, sampleRate, null))
    }

    @Test
    fun `energy sections split audio and round trip encoding`() {
        val sampleRate = 8000
        val quiet = FloatArray(sampleRate * 10) { i -> (0.1 * sin(2 * PI * 220.0 * i / sampleRate)).toFloat() }
        val loud = FloatArray(sampleRate * 10) { i -> (0.5 * sin(2 * PI * 220.0 * i / sampleRate)).toFloat() }
        val sections = AudioAnalysis.computeEnergySections(quiet + loud, sampleRate, sectionSeconds = 10)
        assertEquals(2, sections.size)
        assertEquals(0L, sections[0].startMs)
        assertEquals(10_000L, sections[0].endMs)
        assertEquals(10_000L, sections[1].startMs)
        assertEquals(20_000L, sections[1].endMs)
        assertTrue("expected louder second section", sections[1].levelDb > sections[0].levelDb + 10f)
        val encoded = AudioAnalysis.encodeEnergySections(sections)
        assertEquals(sections, AudioAnalysis.decodeEnergySections(encoded))
        assertTrue(AudioAnalysis.decodeEnergySections("").isEmpty())
        assertEquals(emptyList<Any>(), AudioAnalysis.decodeEnergySections("bad"))
        assertTrue(AudioAnalysis.computeEnergySections(FloatArray(0), sampleRate).isEmpty())
    }

    @Test
    fun `lufs follows rms for 1k tone and true peak tracks amplitude`() {
        val sampleRate = 48000
        val loud = FloatArray(sampleRate * 5) { i -> (0.5 * sin(2 * PI * 1000.0 * i / sampleRate)).toFloat() }
        val quiet = FloatArray(sampleRate * 5) { i -> (0.05 * sin(2 * PI * 1000.0 * i / sampleRate)).toFloat() }
        val rmsLoud = AudioAnalysis.measureLevels(loud).first
        val lufsLoud = AudioAnalysis.integratedLufs(loud, sampleRate)
        val lufsQuiet = AudioAnalysis.integratedLufs(quiet, sampleRate)
        assertTrue("rms=$rmsLoud lufs=$lufsLoud", abs(lufsLoud - rmsLoud) < 2.5f)
        assertTrue("quiet=$lufsQuiet loud=$lufsLoud", abs((lufsLoud - lufsQuiet) - 20f) < 2f)
        assertEquals(-120f, AudioAnalysis.integratedLufs(FloatArray(1000), sampleRate), 0.01f)
        val peak = AudioAnalysis.truePeakDb(loud)
        assertTrue("peak=$peak", peak in -6.6f..-5.5f)
        assertEquals(-120f, AudioAnalysis.truePeakDb(FloatArray(0)), 0.01f)
    }
}
