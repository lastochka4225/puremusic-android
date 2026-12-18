package dev.puremusic.android

import dev.puremusic.android.audio.GranularPitchShifter
import dev.puremusic.android.audio.PcmFrameSource
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.MashupPlanner
import dev.puremusic.android.domain.MashupProjectCodec
import dev.puremusic.android.domain.MashupTimelineEditor
import dev.puremusic.android.domain.MashupTrimAction
import dev.puremusic.android.domain.SavedMashupProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PitchShifterTest {
    private class ArraySource(private val left: FloatArray, private val right: FloatArray) : PcmFrameSource {
        private var index = 0
        override fun read(frames: Int, outL: FloatArray, outR: FloatArray): Int {
            if (index >= left.size) return 0
            val n = minOf(frames, left.size - index)
            System.arraycopy(left, index, outL, 0, n)
            System.arraycopy(right, index, outR, 0, n)
            index += n
            return n
        }
    }

    private fun sineInput(frequency: Double, sampleRate: Int = 48_000, seconds: Double = 1.0): FloatArray {
        val n = (sampleRate * seconds).toInt()
        return FloatArray(n) { i -> (0.5 * sin(2 * PI * frequency * i / sampleRate)).toFloat() }
    }

    private fun measureFrequency(samples: FloatArray, sampleRate: Int): Double {
        val from = samples.size / 4
        val to = samples.size * 3 / 4
        var crossings = 0
        for (i in from + 1 until to) {
            if ((samples[i - 1] <= 0f && samples[i] > 0f) || (samples[i - 1] >= 0f && samples[i] < 0f)) crossings++
        }
        return crossings / 2.0 * sampleRate / (to - from)
    }

    private fun shifted(semitones: Int): FloatArray {
        val input = sineInput(440.0)
        val shifter = GranularPitchShifter(ArraySource(input, input), semitones)
        val outL = FloatArray(input.size)
        val outR = FloatArray(input.size)
        var produced = 0
        while (produced < input.size) {
            val chunk = minOf(4096, input.size - produced)
            val tempL = FloatArray(chunk)
            val tempR = FloatArray(chunk)
            val got = shifter.read(chunk, tempL, tempR)
            if (got <= 0) break
            for (i in 0 until got) {
                outL[produced + i] = tempL[i]
                outR[produced + i] = tempR[i]
            }
            produced += got
        }
        return outL
    }

    @Test
    fun `pitch shift raises and lowers a sine without changing length`() {
        val up = shifted(12)
        assertEquals(48_000, up.size)
        assertTrue(up.all { it.isFinite() })
        val upFreq = measureFrequency(up, 48_000)
        assertTrue("expected ~880 Hz, got $upFreq", abs(upFreq - 880.0) < 70.0)

        val down = shifted(-12)
        val downFreq = measureFrequency(down, 48_000)
        assertTrue("expected ~220 Hz, got $downFreq", abs(downFreq - 220.0) < 25.0)
    }

    @Test
    fun `zero semitones is an exact bypass and short source pads with silence`() {
        val input = sineInput(440.0, seconds = 0.1)
        val bypass = GranularPitchShifter(ArraySource(input, input), 0)
        val outL = FloatArray(input.size)
        val outR = FloatArray(input.size)
        assertEquals(input.size, bypass.read(input.size, outL, outR))
        assertEquals(input.toList(), outL.toList())

        val shortInput = FloatArray(1000) { 0.25f }
        val shift = GranularPitchShifter(ArraySource(shortInput, shortInput), 2)
        val outL2 = FloatArray(6000)
        val outR2 = FloatArray(6000)
        assertEquals(6000, shift.read(6000, outL2, outR2))
        assertTrue(outL2.all { it.isFinite() })
        assertEquals(0f, outL2.last(), 0.0001f)
    }

    @Test
    fun `pitch and left edge editing keep plan invariants`() {
        val a = TrackEntity(uri = "file:///a", title = "Alpha", artist = "A", durationMs = 120_000L)
        val b = TrackEntity(uri = "file:///b", title = "Beta", artist = "B", durationMs = 90_000L)
        val base = MashupPlanner.plan(
            a,
            AnalysisEntity(uri = "file:///a", bpm = 120, beatOffsetMs = 100L, meter = 4),
            b,
            AnalysisEntity(uri = "file:///b", bpm = 120, beatOffsetMs = 0L, meter = 4),
        )
        val pitched = MashupTimelineEditor.adjustPitch(base, 1, 2)
        assertEquals(2, pitched.layers[1].pitchSemitones)
        assertEquals(base.lengthMs, pitched.lengthMs)
        assertEquals(base.layers[1].lengthBeats, pitched.layers[1].lengthBeats, 1e-9)
        assertEquals(3, MashupTimelineEditor.adjustPitch(pitched, 1, 100).layers[1].pitchSemitones)
        assertEquals(-3, MashupTimelineEditor.adjustPitch(pitched, 1, -100).layers[1].pitchSemitones)
        assertEquals(2.0, MashupTimelineEditor.pitchFactor(12), 1e-9)

        val trimmedLeft = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.LEFT_EDGE, 1)
        assertEquals(4.0, trimmedLeft.layers[1].atBeats, 1e-9)
        assertEquals(4.0, trimmedLeft.layers[1].trimStartBeats, 1e-9)
        assertEquals(176.0, trimmedLeft.layers[1].lengthBeats, 1e-9)
        assertEquals(180.0, trimmedLeft.layers[1].atBeats + trimmedLeft.layers[1].lengthBeats, 1e-9)
        val restored = MashupTimelineEditor.adjust(trimmedLeft, 1, MashupTrimAction.LEFT_EDGE, -1)
        assertEquals(base.layers[1], restored.layers[1])

        val rightEdge = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.LENGTH, -1)
        assertEquals(176.0, rightEdge.layers[1].lengthBeats, 1e-9)
        assertEquals(0.0, rightEdge.layers[1].trimStartBeats, 1e-9)
    }

    @Test
    fun `saved mashup projects round trip including pitch and trims`() {
        val a = TrackEntity(uri = "file:///a", title = "Alpha", artist = "A", durationMs = 120_000L)
        val b = TrackEntity(uri = "file:///b", title = "Beta", artist = "B", durationMs = 90_000L)
        var plan = MashupPlanner.plan(
            a,
            AnalysisEntity(uri = "file:///a", bpm = 120, beatOffsetMs = 100L, meter = 4),
            b,
            AnalysisEntity(uri = "file:///b", bpm = 120, beatOffsetMs = 0L, meter = 4),
        )
        plan = MashupTimelineEditor.adjust(plan, 1, MashupTrimAction.TRIM_START, 1)
        plan = MashupTimelineEditor.adjust(plan, 0, MashupTrimAction.POSITION, 2)
        plan = MashupTimelineEditor.adjustPitch(plan, 0, -2)
        val project = SavedMashupProject(id = "p1", name = "Тест", plan = plan, savedAt = 123L)
        val raw = MashupProjectCodec.encodeList(listOf(project))
        val decoded = MashupProjectCodec.decodeList(raw)
        assertEquals(1, decoded.size)
        assertEquals(project, decoded[0])
        assertTrue(MashupProjectCodec.decodeList("bad json").isEmpty())
        assertEquals(project, MashupProjectCodec.decode(raw))
    }
}
