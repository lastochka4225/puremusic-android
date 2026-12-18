package dev.puremusic.android

import dev.puremusic.android.audio.BiquadEffect
import dev.puremusic.android.audio.BitcrusherEffect
import dev.puremusic.android.audio.CrackleBedEffect
import dev.puremusic.android.audio.Panner8DEffect
import dev.puremusic.android.audio.SaturatorEffect
import dev.puremusic.android.audio.StyleChain
import dev.puremusic.android.audio.VarispeedResampler
import dev.puremusic.android.audio.softLimit
import dev.puremusic.android.domain.CrackleSpec
import dev.puremusic.android.domain.CrushSpec
import dev.puremusic.android.domain.Pan8DSpec
import dev.puremusic.android.domain.ReverbSpec
import dev.puremusic.android.domain.StylePresets
import dev.puremusic.android.domain.TrackStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class StyleDspTest {
    private val sr = 48_000

    private fun sine(freq: Double, seconds: Double, sampleRate: Int = sr, chunks: Int = 1): Pair<FloatArray, FloatArray> {
        val frames = (seconds * sampleRate).roundToInt()
        val l = FloatArray(frames)
        val r = FloatArray(frames)
        for (i in 0 until frames) {
            val v = sin(2 * PI * freq * i / sampleRate).toFloat() * 0.5f
            l[i] = v
            r[i] = v
        }
        return l to r
    }

    private fun rms(data: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += data[i] * data[i]
        return sqrt(sum / max(1, to - from))
    }

    @Test
    fun `style preset parameters scale with intensity`() {
        assertEquals(1.0, StylePresets.scale(1.0, 2.0, 3.0, 0.0), 1e-9)
        assertEquals(2.0, StylePresets.scale(1.0, 2.0, 3.0, 0.5), 1e-9)
        assertEquals(3.0, StylePresets.scale(1.0, 2.0, 3.0, 1.0), 1e-9)
        assertEquals(1.5, StylePresets.scale(1.0, 2.0, 3.0, 0.25), 1e-9)

        val nightcore = StylePresets.params(TrackStyle.NIGHTCORE, 0.5f)
        assertEquals(1.25, nightcore.speed, 1e-9)
        assertEquals(2.5, nightcore.highShelfDb, 1e-9)

        val slowed = StylePresets.params(TrackStyle.SLOWED_REVERB, 0.5f)
        assertEquals(0.85, slowed.speed, 1e-9)
        assertEquals(9_000.0, slowed.lowPassHz!!, 1e-9)
        assertEquals(ReverbSpec.Room.LARGE_HALL, slowed.reverb!!.room)
        assertEquals(35.0, slowed.reverb!!.wetPercent, 1e-9)
        assertEquals(3.0, slowed.tailSeconds, 1e-9)

        val eightD = StylePresets.params(TrackStyle.EIGHT_D, 0.5f)
        assertEquals(1.0, eightD.speed, 1e-9)
        assertEquals(0.8, eightD.pan8D!!.width, 1e-9)
        assertEquals(4_000.0, eightD.pan8D!!.shadowHz, 1e-9)
        assertEquals(10.0, eightD.pan8D!!.periodSeconds, 1e-9)
        assertEquals(ReverbSpec.Room.SMALL_ROOM, eightD.reverb!!.room)
        assertEquals(12.0, eightD.reverb!!.wetPercent, 1e-9)

        val lofi = StylePresets.params(TrackStyle.LOFI, 0.5f)
        assertEquals(4_500.0, lofi.lowPassHz!!, 1e-9)
        assertEquals(12, lofi.crush!!.bits)
        assertEquals(2, lofi.crush!!.hold)
        assertNotNull(lofi.crackle)

        assertEquals(10.0, StylePresets.params(TrackStyle.EIGHT_D, 0f).pan8D!!.periodSeconds, 1e-9)
        assertEquals("Песня (nightcore)", TrackStyle.titleOf("Песня", TrackStyle.NIGHTCORE))
        assertTrue(TrackStyle.MINUS.needsStems && TrackStyle.MINUS.supported && TrackStyle.MINUS.hint != null)
    }

    @Test
    fun `biquad low pass shelf and saturation behave as designed`() {
        val lp = BiquadEffect(BiquadEffect.Kind.LOW_PASS, 1_000.0, sr, q = 0.7071)
        assertTrue("passband near 0 dB", abs(lp.magnitudeDb(100.0)) < 0.5)
        assertTrue("10 kHz strongly attenuated", lp.magnitudeDb(10_000.0) < -25.0)

        val high = BiquadEffect(BiquadEffect.Kind.HIGH_SHELF, 6_000.0, sr, db = 6.0)
        assertTrue(abs(high.magnitudeDb(100.0)) < 0.6)
        assertEquals(6.0, high.magnitudeDb(20_000.0), 1.0)

        val low = BiquadEffect(BiquadEffect.Kind.LOW_SHELF, 80.0, sr, db = 9.0)
        assertEquals(9.0, low.magnitudeDb(20.0), 1.0)
        assertTrue(abs(low.magnitudeDb(5_000.0)) < 0.6)

        val l = floatArrayOf(0.5f)
        val r = floatArrayOf(0.5f)
        SaturatorEffect(2.0).process(l, r, 1, 0)
        assertEquals((kotlin.math.tanh(1.0) / kotlin.math.tanh(2.0)), l[0].toDouble(), 1e-4)

        val clamp = softLimit(3.0f)
        assertTrue(clamp > 0.89f && clamp <= 1.0f)
        assertEquals(0.5f, softLimit(0.5f))
    }

    @Test
    fun `varispeed streams chunks and keeps tempo pitch ratio`() {
        val (l, r) = sine(1_000.0, 1.0)
        val resampler = VarispeedResampler(1.25)
        val outL = ArrayList<Float>()
        var i = 0
        while (i < l.size) {
            val n = minOf(1_001, l.size - i)
            val chunk = resampler.process(l.copyOfRange(i, i + n), r.copyOfRange(i, i + n), n)
            if (chunk != null) for (k in 0 until chunk.frames) outL.add(chunk.left[k])
            i += n
        }
        assertEquals(38_400.0, outL.size.toDouble(), 40.0)
        var crossings = 0
        for (k in 1 until outL.size) if ((outL[k - 1] < 0) != (outL[k] < 0)) crossings++
        val measuredHz = crossings / 2.0 / (outL.size / sr.toDouble())
        assertEquals(1_250.0, measuredHz, 40.0)
    }

    @Test
    fun `panner 8d moves sound from side to side`() {
        val spec = Pan8DSpec(width = 0.8, shadowHz = 4_000.0, periodSeconds = 10.0)
        val panner = Panner8DEffect(spec, sr)
        val frames = sr * 10
        val l = FloatArray(frames)
        val r = FloatArray(frames)
        for (i in 0 until frames) {
            val v = sin(2 * PI * 440.0 * i / sr).toFloat() * 0.5f
            l[i] = v
            r[i] = v
        }
        val start = 0L
        val block = sr / 2
        var pos = 0
        while (pos < frames) {
            val n = minOf(block, frames - pos)
            val cl = l.copyOfRange(pos, pos + n)
            val cr = r.copyOfRange(pos, pos + n)
            panner.process(cl, cr, n, start + pos)
            System.arraycopy(cl, 0, l, pos, n)
            System.arraycopy(cr, 0, r, pos, n)
            pos += n
        }
        // Период 10 с: на 2.5 с источник справа, на 7.5 с — слева.
        val rightL = rms(l, (sr * 2.3).toInt(), (sr * 2.7).toInt())
        val rightR = rms(r, (sr * 2.3).toInt(), (sr * 2.7).toInt())
        assertTrue("at 2.5s right is louder ($rightR vs $rightL)", rightR > rightL * 1.2)
        val leftL = rms(l, (sr * 7.3).toInt(), (sr * 7.7).toInt())
        val leftR = rms(r, (sr * 7.3).toInt(), (sr * 7.7).toInt())
        assertTrue("at 7.5s left is louder ($leftL vs $leftR)", leftL > leftR * 1.2)
    }

    @Test
    fun `bit crusher holds and quantizes samples`() {
        val crush = BitcrusherEffect(CrushSpec(bits = 4, hold = 2))
        val l = floatArrayOf(0.33f, 0.2f, -0.4f, 0.1f)
        val r = floatArrayOf(0.33f, 0.2f, -0.4f, 0.1f)
        crush.process(l, r, 4, 0L)
        assertEquals(0.375f, l[0], 1e-6f)
        assertEquals(0.375f, l[1], 1e-6f)
        assertEquals(-0.375f, l[2], 1e-6f)
        assertEquals(-0.375f, l[3], 1e-6f)
    }

    @Test
    fun `slowed reverb chain renders a decaying tail within limits`() {
        val params = StylePresets.params(TrackStyle.SLOWED_REVERB, 0.5f)
        val chain = StyleChain(params, sr)
        val resampler = VarispeedResampler(params.speed)
        val (l, r) = sine(500.0, 0.5)
        val out = ArrayList<Float>()
        var pos = 0
        while (pos < l.size) {
            val n = minOf(4_000, l.size - pos)
            val chunk = resampler.process(l.copyOfRange(pos, pos + n), r.copyOfRange(pos, pos + n), n) ?: continue
            chain.process(chunk.left, chunk.right, chunk.frames)
            for (k in 0 until chunk.frames) out.add(chunk.left[k])
            pos += n
        }
        // 3 секунды хвоста, как просит пресет.
        val tailFrames = (params.tailSeconds * sr).roundToInt()
        val endFrames = out.size + tailFrames
        val zero = FloatArray(4_000)
        val zeroR = FloatArray(4_000)
        var remaining = tailFrames
        while (remaining > 0) {
            val n = minOf(zero.size, remaining)
            java.util.Arrays.fill(zero, 0, n, 0f)
            java.util.Arrays.fill(zeroR, 0, n, 0f)
            chain.process(zero, zeroR, n, endFrames.toLong())
            for (k in 0 until n) out.add(zero[k])
            remaining -= n
        }
        val totalSeconds = out.size / sr.toDouble()
        assertEquals(0.5 / params.speed + params.tailSeconds, totalSeconds, 0.05)
        val arr = out.toFloatArray()
        for (v in arr) assertTrue("finite sample", !v.isNaN() && !v.isInfinite())
        var peak = 0f
        for (v in arr) peak = max(peak, abs(v))
        assertTrue("peak within full scale: $peak", peak <= 1.0f)

        val contentEnd = (0.5 / params.speed * sr).toInt()
        val early = rms(arr, contentEnd + sr / 10, contentEnd + sr / 3)
        val mid = rms(arr, contentEnd + sr, contentEnd + sr * 6 / 5)
        val late = rms(arr, contentEnd + sr * 2, minOf(arr.size, contentEnd + sr * 5 / 2))
        assertTrue("reverb tail exists: $early", early > 0.005)
        assertTrue("tail decays: early=$early mid=$mid late=$late", early > mid && mid >= late)
        // Последние 100 мс затухают почти в ноль.
        val veryEnd = rms(arr, arr.size - sr / 50, arr.size)
        assertTrue("tail fades out: $veryEnd", veryEnd < early * 0.2)
    }

    @Test
    fun `crackle bed adds a low noise floor and fades out`() {
        val bed = CrackleBedEffect(CrackleSpec(levelDb = -38.0, clicksPerSecond = 6.0), sr)
        val frames = sr
        val l = FloatArray(frames)
        val r = FloatArray(frames)
        bed.add(l, r, frames, 0L, fadeOutEnd = frames.toLong())
        val level = rms(l, 0, sr / 2)
        assertTrue("noise floor is audible but low: $level", level > 0.001 && level < 0.05)
        val endLevel = rms(l, sr - sr / 50, sr)
        assertTrue("bed fades out: $endLevel", endLevel < level * 0.3)
    }
}
