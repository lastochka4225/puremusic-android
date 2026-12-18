package dev.puremusic.android.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PcmData(val samples: FloatArray, val sampleRate: Int)

private const val TARGET_SAMPLE_RATE = 11_025

/** Long recordings (podcasts, mixes) are capped so the float buffer stays within a reasonable heap budget. */
const val MAX_ANALYSIS_SECONDS = 20 * 60

/**
 * Decodes the whole audio file (up to [MAX_ANALYSIS_SECONDS]) with MediaExtractor/MediaCodec,
 * mixes channels to mono and downsamples to about 11 kHz on the fly, so a full song
 * does not need a second full-rate buffer in memory.
 */
class PcmDecoder(private val context: Context) {
    suspend fun decode(
        uri: Uri,
        maxSeconds: Int = MAX_ANALYSIS_SECONDS,
        onProgress: (Float?) -> Unit = {},
    ): PcmData = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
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
            val inputFormat = format!!
            extractor.selectTrack(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Неизвестный формат аудио")
            val declaredDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                0L
            }
            var lastProgress = -1f
            fun reportProgress(positionUs: Long) {
                if (declaredDurationUs > 0L) {
                    val fraction = (positionUs / declaredDurationUs.toFloat()).coerceIn(0f, 1f)
                    if (fraction - lastProgress >= 0.01f || fraction >= 1f) {
                        lastProgress = fraction
                        onProgress(fraction)
                    }
                }
            }
            val codec = MediaCodec.createDecoderByType(mime)
            var outputRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            val resampler = StreamingResampler().apply { configure(outputRate) }
            var maxFrames = if (maxSeconds > 0) outputRate.toLong() * maxSeconds else Long.MAX_VALUE
            var decodedFrames = 0L
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            codec.configure(inputFormat, null, null, 0)
            codec.start()
            try {
                var guard = 0
                while (!outputDone && guard++ < 5_000_000) {
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(10_000)
                        if (inputIndex >= 0) {
                            val buffer = codec.getInputBuffer(inputIndex)!!
                            val sampleSize = extractor.readSampleData(buffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                                reportProgress(extractor.sampleTime)
                                extractor.advance()
                            }
                        }
                    }
                    val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFormat = codec.outputFormat
                            outputRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            resampler.configure(outputRate)
                            maxFrames = if (maxSeconds > 0) outputRate.toLong() * maxSeconds else Long.MAX_VALUE
                            if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                val encoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                if (encoding == AudioFormat.ENCODING_PCM_FLOAT || encoding == AudioFormat.ENCODING_PCM_16BIT) {
                                    pcmEncoding = encoding
                                }
                            }
                        }
                        outputIndex >= 0 -> {
                            val buffer = codec.getOutputBuffer(outputIndex)
                            if (buffer != null && info.size > 0) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val floats = buffer.asFloatBuffer()
                                    while (floats.hasRemaining() && decodedFrames < maxFrames) {
                                        var sum = 0f
                                        var count = 0
                                        while (count < channels && floats.hasRemaining()) {
                                            sum += floats.get()
                                            count++
                                        }
                                        if (count > 0) {
                                            resampler.add(sum / count)
                                            decodedFrames++
                                        }
                                    }
                                } else {
                                    val shorts = buffer.asShortBuffer()
                                    while (shorts.hasRemaining() && decodedFrames < maxFrames) {
                                        var sum = 0f
                                        var count = 0
                                        while (count < channels && shorts.hasRemaining()) {
                                            sum += shorts.get() / 32768f
                                            count++
                                        }
                                        if (count > 0) {
                                            resampler.add(sum / count)
                                            decodedFrames++
                                        }
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || decodedFrames >= maxFrames) {
                                outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
            onProgress(1f)
            resampler.finish()
        } finally {
            runCatching { extractor.release() }
        }
    }

    /** Box-averaging resampler that keeps only the ~11 kHz analysis signal in memory. */
    private class StreamingResampler {
        private var sourceRate = 0
        private var step = 1
        private var sum = 0f
        private var count = 0
        private val output = FloatList()

        fun configure(rate: Int) {
            val nextStep = (rate / TARGET_SAMPLE_RATE).coerceAtLeast(1)
            if (nextStep != step) {
                flush()
                step = nextStep
            }
            sourceRate = rate
        }

        fun add(value: Float) {
            sum += value
            count++
            if (count >= step) {
                output.add(sum / count)
                sum = 0f
                count = 0
            }
        }

        fun flush() {
            if (count > 0) {
                output.add(sum / count)
                sum = 0f
                count = 0
            }
        }

        fun finish(): PcmData {
            flush()
            val samples = output.toArray()
            check(samples.isNotEmpty()) { "Не удалось декодировать аудио" }
            check(samples.size >= 2_000) { "Слишком короткая запись для анализа" }
            return PcmData(samples, (sourceRate / step).coerceAtLeast(4000))
        }
    }

    private class FloatList {
        private var data = FloatArray(1 shl 16)
        private var size = 0

        fun add(value: Float) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }
}

class AudioAnalyzer(context: Context) {
    private val decoder = PcmDecoder(context)

    suspend fun analyze(uri: Uri, onProgress: (Float?) -> Unit = {}): AudioAnalysisResult {
        val pcm = decoder.decode(uri) { fraction ->
            onProgress(fraction?.let { it * 0.85f })
        }
        onProgress(0.88f)
        val result = withContext(Dispatchers.Default) {
            AudioAnalysis.analyze(pcm.samples, pcm.sampleRate)
        }
        onProgress(1f)
        return result
    }
}
