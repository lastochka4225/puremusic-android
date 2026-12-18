package dev.puremusic.android

import dev.puremusic.android.separation.StereoResampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SincResamplerTest {
    private class Collected {
        val left = ArrayList<Float>()
        val right = ArrayList<Float>()
        val sink: (FloatArray, FloatArray, Int) -> Unit = { l, r, n ->
            for (i in 0 until n) {
                left.add(l[i])
                right.add(r[i])
            }
        }
    }

    @Test
    fun sameRateIsTransparent() {
        val resampler = StereoResampler(44_100)
        val collected = Collected()
        val l = floatArrayOf(0.1f, -0.2f, 0.3f)
        val r = floatArrayOf(0.4f, 0.5f, -0.6f)
        resampler.process(l, r, 3, collected.sink)
        resampler.flush(collected.sink)
        assertEquals(3, collected.left.size)
        for (i in 0 until 3) {
            assertEquals(l[i], collected.left[i], 1e-6f)
            assertEquals(r[i], collected.right[i], 1e-6f)
        }
    }

    @Test
    fun downsamplingScalesFrameCount() {
        val inRate = 48_000
        val seconds = 1.0
        val frames = (inRate * seconds).toInt()
        val resampler = StereoResampler(inRate)
        val collected = Collected()
        val l = FloatArray(4_096) { 0f }
        val r = FloatArray(4_096) { 0f }
        var pos = 0
        while (pos < frames) {
            val n = minOf(4_096, frames - pos)
            resampler.process(l, r, n, collected.sink)
            pos += n
        }
        resampler.flush(collected.sink)
        val expected = (frames.toDouble() * 44_100.0 / inRate).toInt()
        assertTrue("got ${collected.left.size}, expected ~$expected", abs(collected.left.size - expected) <= 8)
    }

    @Test
    fun sineKeepsAmplitudeAndFrequencyAfterResampling() {
        val inRate = 48_000
        val freq = 1_000.0
        val seconds = 1.0
        val frames = (inRate * seconds).toInt()
        val resampler = StereoResampler(inRate)
        val collected = Collected()
        var pos = 0
        while (pos < frames) {
            val n = minOf(2_048, frames - pos)
            val l = FloatArray(n) { 0.5f * sin(2.0 * PI * freq * (pos + it) / inRate).toFloat() }
            val r = FloatArray(n) { -0.25f }
            resampler.process(l, r, n, collected.sink)
            pos += n
        }
        resampler.flush(collected.sink)
        // Середина сигнала: амплитуда 0.5, правая — постоянные -0.25.
        val start = 5_000
        val end = 35_000
        var sumSquares = 0.0
        var sumRight = 0.0
        var count = 0
        for (i in start until minOf(end, collected.left.size)) {
            val v = collected.left[i].toDouble()
            sumSquares += v * v
            sumRight += collected.right[i].toDouble()
            count++
        }
        val rms = sqrt(sumSquares / count)
        assertEquals(0.5 / sqrt(2.0), rms, 0.01)
        assertEquals(-0.25, sumRight / count, 0.01)
        // Проверка частоты по переходам через ноль.
        var zeroCrossings = 0
        for (i in start + 1 until minOf(end, collected.left.size)) {
            if (collected.left[i - 1] <= 0f && collected.left[i] > 0f) zeroCrossings++
        }
        val durationSec = (minOf(end, collected.left.size) - start) / 44_100.0
        assertEquals(freq * durationSec, zeroCrossings.toDouble(), 2.0)
    }

    @Test
    fun upsamplingFromMonoRateDoublesFrames() {
        val inRate = 22_050
        val frames = 1_050
        val resampler = StereoResampler(inRate)
        val collected = Collected()
        val l = FloatArray(frames) { 0.5f }
        val r = FloatArray(frames) { -0.5f }
        resampler.process(l, r, frames, collected.sink)
        resampler.flush(collected.sink)
        val expected = (frames.toDouble() * 44_100.0 / inRate).toInt()
        assertTrue(abs(collected.left.size - expected) <= 8)
        // Постоянный сигнал проходит с единичным усилением (середина).
        for (i in 200 until 1800) {
            assertEquals(0.5f, collected.left[i], 0.01f)
            assertEquals(-0.5f, collected.right[i], 0.01f)
        }
    }
}
