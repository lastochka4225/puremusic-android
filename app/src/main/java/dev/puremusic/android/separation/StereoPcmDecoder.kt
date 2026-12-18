package dev.puremusic.android.separation

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Декодирует трек в сырой float32-стерео 44,1 кГц (`L,R` подряд, little-endian) для HTDemucs:
 * MediaExtractor/MediaCodec → sinc-ресемлер → временный файл. Целиком в память трек не грузится.
 */
class StereoPcmDecoder(private val context: Context) {
    class Decoded(val file: File, val frames: Long)

    suspend fun decode(
        uri: Uri,
        outFile: File,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Decoded = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val writer = RawFloatPcm.Writer(outFile)
        var closed = false
        try {
            try {
                extractor.setDataSource(context, uri, null)
            } catch (first: Exception) {
                val path = uri.path ?: throw first
                extractor.setDataSource(path)
            }
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = candidate
                    break
                }
            }
            require(trackIndex >= 0 && format != null) { "В файле нет аудиодорожки" }
            extractor.selectTrack(trackIndex)
            val inputFormat = format!!
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Неизвестный формат аудио")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                0L
            }
            var lastProgress = -1f
            fun reportProgress(positionUs: Long) {
                if (durationUs > 0L) {
                    val fraction = (positionUs / durationUs.toFloat()).coerceIn(0f, 1f)
                    if (fraction - lastProgress >= 0.01f || fraction >= 1f) {
                        lastProgress = fraction
                        onProgress(fraction)
                    }
                }
            }
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            var sourceRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var pcmFloat = false
            var resampler = StereoResampler(sourceRate)
            val blockL = FloatArray(8_192)
            val blockR = FloatArray(8_192)
            var blockFrames = 0

            fun emit(left: FloatArray, right: FloatArray, frames: Int) {
                writer.write(left, right, frames)
            }
            fun flushBlock() {
                if (blockFrames > 0) {
                    resampler.process(blockL, blockR, blockFrames) { l, r, n -> emit(l, r, n) }
                    blockFrames = 0
                }
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var guard = 0
            while (!outputDone && guard++ < 20_000_000) {
                if (isCancelled()) throw CancellationException("Декодирование отменено")
                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inputIndex)!!
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                            reportProgress(extractor.sampleTime)
                            extractor.advance()
                        }
                    }
                }
                val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = decoder.outputFormat
                        val newRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                        channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        if (newRate != sourceRate) {
                            flushBlock()
                            sourceRate = newRate
                            resampler = StereoResampler(sourceRate)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            val encoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            if (encoding == AudioFormat.ENCODING_PCM_FLOAT || encoding == AudioFormat.ENCODING_PCM_16BIT) {
                                pcmFloat = encoding == AudioFormat.ENCODING_PCM_FLOAT
                            }
                        }
                    }
                    outputIndex >= 0 -> {
                        val buffer = decoder.getOutputBuffer(outputIndex)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            if (pcmFloat) {
                                val floats = buffer.asFloatBuffer()
                                while (floats.hasRemaining()) {
                                    val l: Float
                                    var r: Float
                                    if (channels == 1) {
                                        if (!floats.hasRemaining()) break
                                        l = floats.get()
                                        r = l
                                    } else {
                                        if (floats.remaining() < channels) break
                                        l = floats.get()
                                        r = floats.get()
                                        var extra = channels - 2
                                        while (extra > 0 && floats.hasRemaining()) {
                                            floats.get()
                                            extra--
                                        }
                                    }
                                    blockL[blockFrames] = l
                                    blockR[blockFrames] = r
                                    blockFrames++
                                    if (blockFrames == blockL.size) flushBlock()
                                }
                            } else {
                                val shorts = buffer.asShortBuffer()
                                while (shorts.hasRemaining()) {
                                    val l: Float
                                    var r: Float
                                    if (channels == 1) {
                                        if (!shorts.hasRemaining()) break
                                        l = shorts.get() / 32_768f
                                        r = l
                                    } else {
                                        if (shorts.remaining() < channels) break
                                        l = shorts.get() / 32_768f
                                        r = shorts.get() / 32_768f
                                        var extra = channels - 2
                                        while (extra > 0 && shorts.hasRemaining()) {
                                            shorts.get()
                                            extra--
                                        }
                                    }
                                    blockL[blockFrames] = l
                                    blockR[blockFrames] = r
                                    blockFrames++
                                    if (blockFrames == blockL.size) flushBlock()
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            flushBlock()
            resampler.flush { l, r, n -> emit(l, r, n) }
            decoder.stop()
            decoder.release()
            codec = null
            writer.close()
            closed = true
            onProgress(1f)
            require(writer.frames > 0L) { "Не удалось декодировать аудио" }
            Decoded(outFile, writer.frames)
        } catch (error: Throwable) {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (!closed) runCatching { writer.close() }
            outFile.delete()
            throw error
        } finally {
            runCatching { extractor.release() }
        }
    }
}
