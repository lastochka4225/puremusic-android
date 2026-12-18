package dev.puremusic.android.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import dev.puremusic.android.domain.StyleGrid
import dev.puremusic.android.domain.StylePresets
import dev.puremusic.android.domain.TrackStyle
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Рендер версии трека в стиле (Nightcore, Slowed + reverb, 8D, …):
 * MediaExtractor/MediaCodec → varispeed (пересэмплирование) → цепочка DSP →
 * хвост реверба с затуханием → WAV PCM16 стерео в files/renders.
 * Декодирование и запись потоковые, в памяти держится только чанк.
 */
object StyleRenderer {
    data class Rendered(val file: File, val durationMs: Long)

    private const val CHUNK_FRAMES = 8_192

    fun render(
        context: Context,
        sourceUri: Uri,
        style: TrackStyle,
        intensity: Float,
        outputDir: File,
        grid: StyleGrid? = null,
        onProgress: (Float) -> Unit = {},
    ): Rendered {
        check(style.supported) { "${style.title}: ${style.hint ?: "стиль пока не поддерживается"}" }
        val params = StylePresets.params(style, intensity)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var out: RandomAccessFile? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            var audioTrack = -1
            var mime = ""
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val m = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (m.startsWith("audio/")) {
                    audioTrack = i
                    mime = m
                    break
                }
            }
            require(audioTrack >= 0) { "В файле нет аудиодорожки" }
            extractor.selectTrack(audioTrack)
            val inputFormat = extractor.getTrackFormat(audioTrack)
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var pcmFloat = false
            val expectedInputFrames = if (durationUs > 0L) durationUs / 1_000_000.0 * sampleRate else 0.0

            outputDir.mkdirs()
            val file = File(outputDir, "render_${style.id}_${System.currentTimeMillis()}.wav")
            val raf = RandomAccessFile(file, "rw")
            out = raf
            raf.setLength(0)
            writeWavHeader(raf, sampleRate, channels = 2, dataBytes = 0L)

            var resampler = VarispeedResampler(params.speed)
            var chain = StyleChain(params, sampleRate)
            val pcmWriter = Pcm16Writer(raf)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var decodedFrames = 0L
            var totalOutFrames = 0L
            var pipelineReady = false
            val scratchL = FloatArray(16_384)
            val scratchR = FloatArray(16_384)

            fun ensurePipeline(rate: Int) {
                if (pipelineReady) return
                pipelineReady = true
                sampleRate = rate
                resampler = VarispeedResampler(params.speed)
                val chopPlan = params.chop?.let { chop ->
                    val sourceGrid = grid ?: return@let null
                    val speed = params.speed.coerceAtLeast(0.01)
                    val downbeatFrames = sourceGrid.downbeatsMs
                        .map { ms -> ((ms / 1000.0) / speed * rate).roundToInt() }
                        .distinct()
                        .sorted()
                    ChopPlan.make(downbeatFrames, sourceGrid.meter, chop.everyBars, chop.stutter, rate)
                }
                chain = StyleChain(params, rate, chopPlan)
            }

            fun pushThrough(inputL: FloatArray, inputR: FloatArray, frames: Int) {
                val chunk = resampler.process(inputL, inputR, frames) ?: return
                chain.process(chunk.left, chunk.right, chunk.frames)
                pcmWriter.write(chunk.left, chunk.right, chunk.frames)
                totalOutFrames += chunk.frames
            }

            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFormat = decoder.outputFormat
                    sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmFloat = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4
                    }
                    ensurePipeline(sampleRate)
                } else if (outIndex >= 0) {
                    ensurePipeline(sampleRate)
                    val buffer = decoder.getOutputBuffer(outIndex)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val bytesPerSample = if (pcmFloat) 4 else 2
                    val frameBytes = bytesPerSample * channels
                    val frames = if (frameBytes > 0) info.size / frameBytes else 0
                    if (frames > 0) {
                        val cap = minOf(frames, scratchL.size)
                        var done = 0
                        while (done < frames) {
                            val n = minOf(cap, frames - done)
                            readPcm(buffer, pcmFloat, channels, n, scratchL, scratchR)
                            pushThrough(scratchL, scratchR, n)
                            done += n
                        }
                        decodedFrames += frames
                        if (expectedInputFrames > 0.0) {
                            onProgress((decodedFrames / expectedInputFrames).toFloat().coerceIn(0f, 0.9f))
                        }
                    }
                    decoder.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }

            // Хвост реверба: тишина, пропущенная через цепочку с затуханием в последние 100 мс.
            val tailFrames = (params.tailSeconds * sampleRate).roundToLong().toInt()
            if (tailFrames > 0) {
                val fadeOutEnd = totalOutFrames + tailFrames
                val zerosL = FloatArray(minOf(CHUNK_FRAMES, tailFrames))
                val zerosR = FloatArray(zerosL.size)
                var remaining = tailFrames
                while (remaining > 0) {
                    val n = minOf(zerosL.size, remaining)
                    java.util.Arrays.fill(zerosL, 0, n, 0f)
                    java.util.Arrays.fill(zerosR, 0, n, 0f)
                    chain.process(zerosL, zerosR, n, fadeOutEnd)
                    pcmWriter.write(zerosL, zerosR, n)
                    totalOutFrames += n
                    remaining -= n
                    onProgress((0.9f + 0.1f * (1f - remaining.toFloat() / tailFrames)).coerceIn(0f, 1f))
                }
            }
            pcmWriter.flush()
            // Переписываем заголовок с настоящими размерами.
            raf.seek(0)
            writeWavHeader(raf, sampleRate, channels = 2, dataBytes = totalOutFrames * 4)
            raf.close()
            out = null
            onProgress(1f)
            val durationMs = if (sampleRate > 0) totalOutFrames * 1000L / sampleRate else 0L
            return Rendered(file, max(durationMs, 0L))
        } catch (t: Throwable) {
            runCatching { out?.close() }
            throw t
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun readPcm(
        buffer: java.nio.ByteBuffer,
        pcmFloat: Boolean,
        channels: Int,
        frames: Int,
        outL: FloatArray,
        outR: FloatArray,
    ) {
        buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
        if (pcmFloat) {
            for (i in 0 until frames) {
                val l = buffer.float
                if (channels == 1) {
                    outL[i] = l
                    outR[i] = l
                } else {
                    val r = buffer.float
                    outL[i] = l
                    outR[i] = r
                    if (channels > 2) buffer.position(buffer.position() + 4 * (channels - 2))
                }
            }
        } else {
            for (i in 0 until frames) {
                val l = buffer.short / 32_768f
                if (channels == 1) {
                    outL[i] = l
                    outR[i] = l
                } else {
                    val r = buffer.short / 32_768f
                    outL[i] = l
                    outR[i] = r
                    if (channels > 2) buffer.position(buffer.position() + 2 * (channels - 2))
                }
            }
        }
    }

    private fun writeWavHeader(raf: RandomAccessFile, sampleRate: Int, channels: Int, dataBytes: Long) {
        val byteRate = sampleRate * channels * 2
        val blockAlign = channels * 2
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36 + dataBytes).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(16) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes.toInt())
        raf.write(header.array())
    }

    /** Пишет PCM16 стерео малыми порциями через буфер 4 КБ. */
    private class Pcm16Writer(private val raf: RandomAccessFile) {
        private val bytes = ByteArray(CHUNK_FRAMES * 4)
        private val view = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)

        fun write(left: FloatArray, right: FloatArray, frames: Int) {
            var done = 0
            val cap = bytes.size / 4
            while (done < frames) {
                val n = minOf(cap, frames - done)
                view.clear()
                for (i in 0 until n) {
                    view.putShort(toPcm16(left[done + i]))
                    view.putShort(toPcm16(right[done + i]))
                }
                raf.write(bytes, 0, n * 4)
                done += n
            }
        }

        fun flush() = Unit

        private fun toPcm16(value: Float): Short {
            val clamped = value.coerceIn(-1f, 1f)
            return (clamped * 32_767f).roundToInt().coerceIn(-32_768, 32_767).toShort()
        }
    }
}
