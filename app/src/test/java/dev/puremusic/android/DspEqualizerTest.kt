package dev.puremusic.android

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.puremusic.android.playback.BiquadEqAudioProcessor
import dev.puremusic.android.playback.DEFAULT_EQ_PROFILES
import dev.puremusic.android.playback.DspEqualizer
import dev.puremusic.android.playback.EQ_BAND_COUNT
import dev.puremusic.android.playback.autoProfileId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@OptIn(UnstableApi::class)
class DspEqualizerTest {
    private val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)

    private fun stereoInput(frames: Int, amplitude: Double = 0.25, frequency: Double = 1000.0): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val sample = (amplitude * sin(2 * PI * frequency * i / 48_000.0) * 32767).toInt().toShort()
            buffer.putShort(sample)
            buffer.putShort(sample)
        }
        buffer.flip()
        return buffer
    }

    private fun readShorts(buffer: ByteBuffer): ShortArray {
        buffer.order(ByteOrder.nativeOrder())
        val out = ShortArray(buffer.remaining() / 2)
        for (i in out.indices) out[i] = buffer.short
        return out
    }

    private fun rms(shorts: ShortArray): Double {
        var sum = 0.0
        for (s in shorts) {
            val v = s / 32768.0
            sum += v * v
        }
        return kotlin.math.sqrt(sum / shorts.size.coerceAtLeast(1))
    }

    @Test
    fun `disabled processor passes pcm16 through unchanged`() {
        val processor = BiquadEqAudioProcessor()
        processor.update(false, 0f, List(EQ_BAND_COUNT) { 0f })
        processor.configure(format)
        val input = stereoInput(480)
        val expected = readShorts(input.duplicate())
        val output = processor.getOutput()
        // No output before queueing.
        assertEquals(0, output.remaining())
        processor.queueInput(input)
        val actual = readShorts(processor.getOutput())
        assertTrue(expected.contentEquals(actual))
    }

    @Test
    fun `negative 1khz band gain lowers matching sine level`() {
        val processor = BiquadEqAudioProcessor()
        val gains = MutableList(EQ_BAND_COUNT) { 0f }
        gains[5] = -12f // 1000 Hz
        processor.update(true, 0f, gains)
        processor.configure(format)
        val input = stereoInput(4800)
        val inputRms = rms(readShorts(input.duplicate()))
        processor.queueInput(input)
        val outputRms = rms(readShorts(processor.getOutput()))
        assertTrue("expected attenuated output, in=$inputRms out=$outputRms", outputRms < inputRms * 0.55)
        assertTrue(outputRms > inputRms * 0.1)
    }

    @Test
    fun `positive preamp raises flat response level`() {
        val processor = BiquadEqAudioProcessor()
        processor.update(true, 6f, List(EQ_BAND_COUNT) { 0f })
        processor.configure(format)
        val input = stereoInput(2400, amplitude = 0.25)
        val inputRms = rms(readShorts(input.duplicate()))
        processor.queueInput(input)
        val outputRms = rms(readShorts(processor.getOutput()))
        assertTrue("expected boost, in=$inputRms out=$outputRms", outputRms > inputRms * 1.5)
    }

    @Test
    fun `host state clamps values and applies presets`() {
        DspEqualizer.restore(true, 0f, List(EQ_BAND_COUNT) { 99f })
        assertEquals(EQ_BAND_COUNT, DspEqualizer.state.value.gainsDb.size)
        assertTrue(DspEqualizer.state.value.gainsDb.all { abs(it - 12f) < 0.001f })
        DspEqualizer.setPreset(0)
        assertTrue(DspEqualizer.state.value.gainsDb.all { abs(it) < 0.001f })
        assertEquals(0, DspEqualizer.state.value.presetIndex)
        DspEqualizer.setBand(0, 5f)
        assertEquals(-1, DspEqualizer.state.value.presetIndex)
        assertEquals(5f, DspEqualizer.state.value.gainsDb[0], 0.001f)
        DspEqualizer.setPreamp(99f)
        assertEquals(6f, DspEqualizer.state.value.preampDb, 0.001f)
        DspEqualizer.restore(false, 0f, null)
        assertTrue(DspEqualizer.state.value.gainsDb.all { it == 0f })
    }

    @Test
    fun `output profiles keep independent settings and map device types`() {
        DspEqualizer.restoreAll(DEFAULT_EQ_PROFILES, "headphones", true)
        DspEqualizer.setBand(0, 6f)
        DspEqualizer.selectProfile("car")
        assertEquals(0f, DspEqualizer.state.value.gainsDb[0], 0.001f)
        DspEqualizer.setBand(1, -3f)
        DspEqualizer.selectProfile("headphones")
        assertEquals(6f, DspEqualizer.state.value.gainsDb[0], 0.001f)
        val car = DspEqualizer.state.value.profiles.first { it.id == "car" }
        assertEquals(-3f, car.gainsDb[1], 0.001f)
        assertEquals("car", autoProfileId(false, true, false, "BMW Car Audio"))
        assertEquals("speaker", autoProfileId(false, true, false, "Living Room Speaker"))
        assertEquals("headphones", autoProfileId(true, false, false))
        assertEquals("speaker", autoProfileId(false, false, false))
        DspEqualizer.restoreAll(DEFAULT_EQ_PROFILES, "headphones", true)
    }

    @Test
    fun `peak limiter caps boosted output near minus one db`() {
        val limiterOn = BiquadEqAudioProcessor()
        limiterOn.update(true, 12f, List(EQ_BAND_COUNT) { 0f }, limiterEnabled = true)
        limiterOn.configure(format)
        val input = stereoInput(2400, amplitude = 0.5)
        limiterOn.queueInput(input)
        val limited = readShorts(limiterOn.getOutput())
        val peakLimited = limited.maxOf { kotlin.math.abs(it.toInt()) } / 32768.0

        val limiterOff = BiquadEqAudioProcessor()
        limiterOff.update(true, 12f, List(EQ_BAND_COUNT) { 0f }, limiterEnabled = false)
        limiterOff.configure(format)
        val input2 = stereoInput(2400, amplitude = 0.5)
        limiterOff.queueInput(input2)
        val unlimited = readShorts(limiterOff.getOutput())
        val peakUnlimited = unlimited.maxOf { kotlin.math.abs(it.toInt()) } / 32768.0

        assertTrue("limited peak=$peakLimited", peakLimited <= 0.9)
        assertTrue("unlimited peak=$peakUnlimited", peakUnlimited > 0.98)
    }

    @Test
    fun `crossfeed blends left channel into right channel`() {
        val processor = BiquadEqAudioProcessor()
        processor.update(true, 0f, List(EQ_BAND_COUNT) { 0f }, limiterEnabled = false, crossfeedEnabled = true)
        processor.configure(format)
        val frames = 2400
        val buffer = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            buffer.putShort((0.2 * sin(2 * PI * 1000.0 * i / 48_000.0) * 32767).toInt().toShort())
            buffer.putShort(0)
        }
        buffer.flip()
        processor.queueInput(buffer)
        val out = readShorts(processor.getOutput())
        val left = ShortArray(frames) { out[it * 2] }
        val right = ShortArray(frames) { out[it * 2 + 1] }
        val leftRms = rms(left)
        val rightRms = rms(right)
        assertTrue("left=$leftRms right=$rightRms", leftRms > 0.05)
        assertTrue("right=$rightRms left=$leftRms", rightRms > leftRms * 0.15)
        assertTrue("right=$rightRms left=$leftRms", rightRms < leftRms * 0.4)
    }

    @Test
    fun `maximizer raises bass level when enabled`() {
        val flat = BiquadEqAudioProcessor()
        flat.update(true, 0f, List(EQ_BAND_COUNT) { 0f }, limiterEnabled = false, maximizerEnabled = false)
        flat.configure(format)
        val input = stereoInput(4800, amplitude = 0.1, frequency = 100.0)
        val inputRms = rms(readShorts(input.duplicate()))
        flat.queueInput(input)
        val flatRms = rms(readShorts(flat.getOutput()))

        val loud = BiquadEqAudioProcessor()
        loud.update(true, 0f, List(EQ_BAND_COUNT) { 0f }, limiterEnabled = false, maximizerEnabled = true)
        loud.configure(format)
        val input2 = stereoInput(4800, amplitude = 0.1, frequency = 100.0)
        loud.queueInput(input2)
        val loudRms = rms(readShorts(loud.getOutput()))
        assertTrue("input=$inputRms flat=$flatRms loud=$loudRms", loudRms > flatRms * 1.3)
    }

    @Test
    fun `loudness compensation boosts bass at low system volume`() {
        fun run(volumeRatio: Float): Double {
            val processor = BiquadEqAudioProcessor()
            processor.update(true, 0f, List(EQ_BAND_COUNT) { 0f }, limiterEnabled = false, loudnessCompEnabled = true)
            processor.updateVolumeRatio(volumeRatio)
            processor.configure(format)
            val input = stereoInput(4800, amplitude = 0.1, frequency = 100.0)
            processor.queueInput(input)
            return rms(readShorts(processor.getOutput()))
        }
        val lowVolume = run(0.2f)
        val fullVolume = run(1f)
        assertTrue("low=$lowVolume full=$fullVolume", lowVolume > fullVolume * 1.2)
    }

    @Test
    fun `auto preamp copy to custom and reset profile behave as expected`() {
        DspEqualizer.restoreAll(DEFAULT_EQ_PROFILES, "headphones", true)
        DspEqualizer.setBand(0, 8f)
        DspEqualizer.autoPreamp()
        assertEquals(-8f, DspEqualizer.state.value.preampDb, 0.01f)
        assertEquals(-1, DspEqualizer.state.value.presetIndex)
        DspEqualizer.copyActiveToCustom()
        val custom = DspEqualizer.state.value.profiles.first { it.id == "custom" }
        assertEquals(8f, custom.gainsDb[0], 0.01f)
        assertEquals(-8f, custom.preampDb, 0.01f)
        DspEqualizer.resetProfile()
        assertTrue(DspEqualizer.state.value.gainsDb.all { it == 0f })
        assertEquals(0f, DspEqualizer.state.value.preampDb, 0.01f)
        DspEqualizer.restoreAll(DEFAULT_EQ_PROFILES, "headphones", true)
    }

    @Test
    fun `taste curve maps axes to bands and clamps effective gains`() {
        val bass = dev.puremusic.android.playback.tasteCurveGains(listOf(6f, 0f, 0f, 0f, 0f))
        assertEquals(5.4f, bass[0], 0.001f)
        assertEquals(5.4f, bass[1], 0.001f)
        assertEquals(0f, bass[5], 0.001f)
        val air = dev.puremusic.android.playback.tasteCurveGains(listOf(0f, 0f, 0f, 0f, 4f))
        assertEquals(3.2f, air[9], 0.001f)
        val merged = dev.puremusic.android.playback.effectiveGains(
            List(EQ_BAND_COUNT) { 10f },
            listOf(6f, 0f, 0f, 0f, 0f),
        )
        assertEquals(12f, merged[0], 0.001f)
        DspEqualizer.restoreAll(DEFAULT_EQ_PROFILES, "headphones", true)
        DspEqualizer.setTaste(0, 3f)
        assertEquals(3f, DspEqualizer.state.value.taste[0], 0.001f)
        DspEqualizer.resetProfile()
        assertEquals(0f, DspEqualizer.state.value.taste[0], 0.001f)
        DspEqualizer.restoreAll(DEFAULT_EQ_PROFILES, "headphones", true)
    }
}
