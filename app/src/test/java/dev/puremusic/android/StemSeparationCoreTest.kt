package dev.puremusic.android

import dev.puremusic.android.domain.Stem
import dev.puremusic.android.separation.ArrayPcmSource
import dev.puremusic.android.separation.ChunkPlan
import dev.puremusic.android.separation.Pcm16WavReader
import dev.puremusic.android.separation.Pcm16WavWriter
import dev.puremusic.android.separation.SegmentRunner
import dev.puremusic.android.separation.StemSeparationCore
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class StemSeparationCoreTest {
    private val segment = ChunkPlan.SEGMENT
    private val overlap = ChunkPlan.OVERLAP
    private val stride = ChunkPlan.STRIDE

    private fun tempDir(): File =
        File("build/tmp/stems-core-${System.nanoTime()}-${(0..9999).random()}")
            .apply { mkdirs() }

    /** Фейковый раннер: каждый стем = вход × свой коэффициент (плюс сдвиг канала). */
    private fun echoRunner(coeffs: FloatArray) = SegmentRunner { left, right ->
        val out = FloatArray(4 * 2 * segment)
        for (s in 0 until 4) {
            val c = coeffs[s]
            for (t in 0 until segment) {
                out[s * 2 * segment + t] = left[t] * c
                out[s * 2 * segment + segment + t] = right[t] * c
            }
        }
        out
    }

    private fun constantRunner(value: (Int) -> Float) = SegmentRunner { _, _ ->
        val out = FloatArray(4 * 2 * segment)
        for (s in 0 until 4) {
            val v = value(s)
            for (t in 0 until segment) {
                out[s * 2 * segment + t] = v
                out[s * 2 * segment + segment + t] = v
            }
        }
        out
    }

    private fun readAll(file: File): Pair<FloatArray, FloatArray> {
        Pcm16WavReader(file).use { reader ->
            val l = FloatArray(reader.frames.toInt())
            val r = FloatArray(reader.frames.toInt())
            var pos = 0
            while (true) {
                val want = minOf(4096, l.size - pos)
                if (want <= 0) break
                val tmpL = FloatArray(want)
                val tmpR = FloatArray(want)
                val n = reader.read(tmpL, tmpR, want)
                if (n == 0) break
                System.arraycopy(tmpL, 0, l, pos, n)
                System.arraycopy(tmpR, 0, r, pos, n)
                pos += n
            }
            return l to r
        }
    }

    @Test
    fun shortTrackIsSeparatedInOneChunk() {
        val frames = 60_000
        val left = FloatArray(frames) { 0.25f + 0.2f * sin(2.0 * PI * 440.0 * it / 44_100.0).toFloat() }
        val right = FloatArray(frames) { -0.1f }
        val dir = tempDir()
        var progressCalls = 0
        val result = StemSeparationCore.separate(
            source = ArrayPcmSource(left, right),
            runner = echoRunner(floatArrayOf(1f, 0.5f, 0.25f, 0f)),
            outDir = dir,
            onProgress = { progressCalls++ },
        )
        assertEquals(frames.toLong(), result.frames)
        assertEquals(1, progressCalls)
        val drums = readAll(result.stemFiles.getValue(Stem.DRUMS))
        assertEquals(frames.toLong(), Pcm16WavReader(result.stemFiles.getValue(Stem.DRUMS)).use { it.frames })
        // Первый кадр окна имеет вес 0 (как в референсе), дальше — исходный сигнал.
        assertEquals(0f, drums.first[0], 1e-3f)
        for (t in 1 until frames - 1 step 997) {
            assertEquals(left[t], drums.first[t], 2e-4f)
            assertEquals(right[t], drums.second[t], 2e-4f)
        }
        val bass = readAll(result.stemFiles.getValue(Stem.BASS))
        for (t in 1 until frames - 1 step 997) {
            assertEquals(left[t] * 0.5f, bass.first[t], 4e-4f)
        }
        val vocals = readAll(result.stemFiles.getValue(Stem.VOCALS))
        assertTrue(vocals.first.all { abs(it) < 1e-4f })
    }

    @Test
    fun overlapAddReconstructsSignalAcrossChunks() {
        val frames = stride + 120_000 // два куска, второй короче полного
        val left = FloatArray(frames) { 0.3f * sin(2.0 * PI * 220.0 * it / 44_100.0).toFloat() }
        val right = FloatArray(frames) { 0.3f * sin(2.0 * PI * 220.0 * it / 44_100.0 + 0.5).toFloat() }
        val dir = tempDir()
        val progress = mutableListOf<Float>()
        val result = StemSeparationCore.separate(
            source = ArrayPcmSource(left, right),
            runner = echoRunner(floatArrayOf(1f, 1f, 1f, 1f)),
            outDir = dir,
            onProgress = { progress += it },
        )
        assertEquals(2, progress.size)
        assertEquals(1f, progress.last(), 1e-6f)
        val out = readAll(result.stemFiles.getValue(Stem.OTHER))
        // В зоне перекрытия окна складываются в 1 — сигнал совпадает с исходным.
        for (t in overlap..(stride + overlap - 1) step 733) {
            assertEquals(left[t], out.first[t], 2e-4f)
            assertEquals(right[t], out.second[t], 2e-4f)
        }
        // Хвост второго куска идёт с весом 1 — последний кадр равен исходному.
        assertEquals(left[frames - 1], out.first[frames - 1], 2e-4f)
        assertEquals(right[frames - 1], out.second[frames - 1], 2e-4f)
    }

    @Test
    fun constantStemSurvivesOverlapBlending() {
        val frames = stride + 50_000
        val zeros = FloatArray(frames)
        val dir = tempDir()
        val result = StemSeparationCore.separate(
            source = ArrayPcmSource(zeros, zeros),
            runner = constantRunner { 0.1f * it },
            outDir = dir,
        )
        val vocals = readAll(result.stemFiles.getValue(Stem.VOCALS))
        for (t in 1 until frames - 1 step 997) {
            assertEquals(0.3f, vocals.first[t], 3e-4f)
            assertEquals(0.3f, vocals.second[t], 3e-4f)
        }
        val drums = readAll(result.stemFiles.getValue(Stem.DRUMS))
        for (t in 1 until frames - 1 step 997) {
            assertEquals(0f, drums.first[t], 1e-4f)
        }
    }

    @Test
    fun cancellationStopsAndLeavesClosedFiles() {
        val frames = segment * 3
        val zeros = FloatArray(frames)
        val dir = tempDir()
        var calls = 0
        val error = runCatching {
            StemSeparationCore.separate(
                source = ArrayPcmSource(zeros, zeros),
                runner = constantRunner { 0.1f },
                outDir = dir,
                isCancelled = { ++calls > 1 },
            )
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        // Файлы закрыты: читаются как валидный WAV.
        Pcm16WavReader(File(dir, Stem.DRUMS.fileName)).use { }
    }

    @Test
    fun wavWriterAndReaderRoundTripMonoAndStereo() {
        val dir = tempDir()
        val stereo = File(dir, "stereo.wav")
        val l = floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f)
        val r = floatArrayOf(0.25f, -0.25f, 0.75f, -0.75f, 0f)
        Pcm16WavWriter(stereo, 44_100, channels = 2).use { w -> w.writeBlock(l, r, l.size) }
        Pcm16WavReader(stereo).use { reader ->
            assertEquals(44_100, reader.sampleRate)
            assertEquals(2, reader.channels)
            assertEquals(5L, reader.frames)
            val outL = FloatArray(5)
            val outR = FloatArray(5)
            assertEquals(5, reader.read(outL, outR, 5))
            for (i in 0 until 5) {
                assertEquals(l[i], outL[i], 1e-4f)
                assertEquals(r[i], outR[i], 1e-4f)
            }
        }
        val mono = File(dir, "mono.wav")
        Pcm16WavWriter(mono, 48_000, channels = 1).use { w -> w.writeFrame(0.5f, -0.5f) }
        Pcm16WavReader(mono).use { reader ->
            assertEquals(1, reader.channels)
            val outL = FloatArray(1)
            val outR = FloatArray(1)
            assertEquals(1, reader.read(outL, outR, 1))
            assertEquals(0.5f, outL[0], 1e-3f)
            assertEquals(0.5f, outR[0], 1e-3f)
        }
    }
}
