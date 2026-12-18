package dev.puremusic.android

import dev.puremusic.android.audio.StemStyleRenderer
import dev.puremusic.android.domain.Stem
import dev.puremusic.android.domain.StemSet
import dev.puremusic.android.domain.TrackStyle
import dev.puremusic.android.separation.Pcm16WavReader
import dev.puremusic.android.separation.Pcm16WavWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StemStyleRendererTest {
    private val sampleRate = 44_100
    private val frames = 20_000

    private fun tempDir(): File =
        File("build/tmp/stems-render-${System.nanoTime()}-${(0..9999).random()}").apply { mkdirs() }

    /** Стемы-константы: drums 0.05, bass 0.10, other 0.15 (музыка 0.30), vocals 0.20. */
    private fun makeStems(): StemSet {
        val dir = tempDir()
        val values = mapOf(
            Stem.DRUMS to 0.05f,
            Stem.BASS to 0.10f,
            Stem.OTHER to 0.15f,
            Stem.VOCALS to 0.20f,
        )
        for ((stem, value) in values) {
            val l = FloatArray(frames) { value }
            val r = FloatArray(frames) { value }
            Pcm16WavWriter(File(dir, stem.fileName), sampleRate, channels = 2).use { w ->
                w.writeBlock(l, r, frames)
            }
        }
        return StemSet(key = "test", directoryPath = dir.absolutePath, sampleRate = sampleRate, frames = frames.toLong())
    }

    private fun render(stems: StemSet, style: TrackStyle, intensity: Float): Pair<Float, Long> {
        val dir = tempDir()
        val rendered = StemStyleRenderer.render(stems, style, intensity, dir)
        var sample = 0f
        Pcm16WavReader(rendered.file).use { reader ->
            assertEquals(sampleRate, reader.sampleRate)
            assertEquals(2, reader.channels)
            assertEquals(frames.toLong(), reader.frames)
            val l = FloatArray(10)
            val r = FloatArray(10)
            // Пропускаем начало и берём середину.
            reader.read(FloatArray(frames / 2), FloatArray(frames / 2), frames / 2)
            reader.read(l, r, 10)
            sample = l[0]
            assertEquals(l[0], r[0], 1e-4f)
        }
        return sample to rendered.durationMs
    }

    @Test
    fun minusRemovesVocalsAtFullIntensity() {
        val stems = makeStems()
        val (sample, duration) = render(stems, TrackStyle.MINUS, 1f)
        assertEquals(0.30f, sample, 2e-3f)
        assertEquals(frames * 1000L / sampleRate, duration)
    }

    @Test
    fun minusAtZeroIntensityKeepsEverything() {
        val stems = makeStems()
        val (sample, _) = render(stems, TrackStyle.MINUS, 0f)
        assertEquals(0.50f, sample, 2e-3f)
    }

    @Test
    fun minusAtHalfIntensityKeepsHalfVocals() {
        val stems = makeStems()
        val (sample, _) = render(stems, TrackStyle.MINUS, 0.5f)
        assertEquals(0.40f, sample, 2e-3f)
    }

    @Test
    fun acapellaKeepsOnlyVocalsAtFullIntensity() {
        val stems = makeStems()
        val (sample, _) = render(stems, TrackStyle.ACAPELLA, 1f)
        assertEquals(0.20f, sample, 2e-3f)
    }

    @Test
    fun acapellaAtHalfIntensityKeepsHalfMusic() {
        val stems = makeStems()
        val (sample, _) = render(stems, TrackStyle.ACAPELLA, 0.5f)
        assertEquals(0.35f, sample, 2e-3f)
    }

    @Test
    fun nonStemStyleIsRejected() {
        val stems = makeStems()
        val error = runCatching {
            StemStyleRenderer.render(stems, TrackStyle.NIGHTCORE, 0.5f, tempDir())
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }
}
