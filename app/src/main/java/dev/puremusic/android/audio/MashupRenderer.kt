package dev.puremusic.android.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import dev.puremusic.android.domain.MashupConstants
import dev.puremusic.android.domain.MashupLayerPlan
import dev.puremusic.android.domain.MashupPlan
import dev.puremusic.android.domain.MashupTimelineEditor
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Рендер «свести два трека»: два потока декодируются независимо, каждый
 * пересэмплируется в 48 кГц с нужной скоростью (varispeed), затем складываются
 * слоями с гейнами, коротким input-фейдом 20 мс и общим фейдом-аутом 2 с;
 * мягкий лимитер и WAV PCM16 в files/renders.
 */
object MashupRenderer {
    const val TARGET_SR = 48_000

    data class Rendered(val file: File, val durationMs: Long)

    fun render(
        context: Context,
        plan: MashupPlan,
        outputDir: File,
        onProgress: (Float) -> Unit = {},
        rangeStartMs: Long = 0L,
        rangeDurationMs: Long? = null,
        fileNamePrefix: String = "mashup",
    ): Rendered {
        require(plan.layers.size == 2) { "Для миксапа нужно два трека" }
        require(plan.lengthMs > 0L) { "Слишком короткий микс" }
        val rangeStart = rangeStartMs.coerceIn(0L, maxOf(0L, plan.lengthMs - 1L))
        val totalMs = minOf(plan.lengthMs - rangeStart, rangeDurationMs?.coerceAtLeast(1L) ?: Long.MAX_VALUE)
            .coerceAtLeast(1L)
        val rangeStartFrame = (rangeStart / 1000.0 * TARGET_SR).roundToLong().coerceAtLeast(0L)
        val totalFrames = (totalMs / 1000.0 * TARGET_SR).roundToLong().coerceAtLeast(1L)
        val layerA = TimedLayer(context, plan.layers[0], plan.bpm, totalFrames, rangeStartFrame)
        val layerB = TimedLayer(context, plan.layers[1], plan.bpm, totalFrames, rangeStartFrame)
        outputDir.mkdirs()
        val file = File(outputDir, "${fileNamePrefix}_${System.currentTimeMillis()}.wav")
        val raf = RandomAccessFile(file, "rw")
        var ok = false
        try {
            raf.setLength(0)
            writeHeader(raf, TARGET_SR, 0L)
            val writer = Pcm16Writer(raf)
            val chunk = 8_192
            val outL = FloatArray(chunk)
            val outR = FloatArray(chunk)
            val mixL = FloatArray(chunk)
            val mixR = FloatArray(chunk)
            val tempL = FloatArray(chunk)
            val tempR = FloatArray(chunk)
            val fadeIn = (MashupConstants.EDGE_RAMP_SECONDS * TARGET_SR).toInt().coerceAtLeast(1)
            val fadeOut = (MashupConstants.FADE_OUT_SECONDS * TARGET_SR).toInt().coerceAtLeast(1)
            var written = 0L
            while (written < totalFrames) {
                val want = minOf(chunk.toLong(), totalFrames - written).toInt()
                java.util.Arrays.fill(mixL, 0, want, 0f)
                java.util.Arrays.fill(mixR, 0, want, 0f)
                layerA.mixInto(mixL, mixR, written, want, tempL, tempR)
                layerB.mixInto(mixL, mixR, written, want, tempL, tempR)
                for (i in 0 until want) {
                    val frame = written + i
                    var env = 1f
                    if (frame < fadeIn) env *= frame.toFloat() / fadeIn
                    val fromEnd = totalFrames - frame
                    if (fromEnd < fadeOut) {
                        val t = (fromEnd.toDouble() / fadeOut).coerceIn(0.0, 1.0)
                        env *= (0.5 - 0.5 * cos(PI * t)).toFloat()
                    }
                    outL[i] = softLimit(mixL[i] * env)
                    outR[i] = softLimit(mixR[i] * env)
                }
                writer.write(outL, outR, want)
                written += want
                onProgress((written.toFloat() / totalFrames).coerceIn(0f, 0.99f))
            }
            raf.seek(0)
            writeHeader(raf, TARGET_SR, written * 4)
            raf.close()
            ok = true
            onProgress(1f)
            return Rendered(file, written * 1000L / TARGET_SR)
        } finally {
            layerA.release()
            layerB.release()
            if (!ok) runCatching { raf.close() }
        }
    }

    /** Один клип на таймлайне: выходной сдвиг, длина, срез источника и независимый питч. */
    private class TimedLayer(
        context: Context,
        layer: MashupLayerPlan,
        bpm: Double,
        totalFrames: Long,
        rangeStartFrame: Long,
    ) {
        private val outputStart = (MashupTimelineEditor.layerProjectStartMs(layer, bpm) / 1000.0 * TARGET_SR)
            .roundToLong().coerceAtLeast(0L)
        private val outputEnd = outputStart + (MashupTimelineEditor.layerOutputDurationMs(layer, bpm) / 1000.0 * TARGET_SR)
            .roundToLong().coerceAtLeast(0L)
        private val skipOutputFrames = (rangeStartFrame - outputStart).coerceAtLeast(0L)
        private val sourceStartMs = MashupTimelineEditor.layerSourceStartMs(layer, bpm) +
            (skipOutputFrames / TARGET_SR.toDouble() * 1000.0 * layer.rate).roundToLong().coerceAtLeast(0L)
        private val baseReader = LayerReader(context, Uri.parse(layer.uri), sourceStartMs, layer.rate)
        private val reader: PcmFrameSource = if (layer.pitchSemitones != 0) {
            GranularPitchShifter(baseReader, layer.pitchSemitones)
        } else {
            baseReader
        }
        private val gain = layer.gain.toFloat()
        private val startFrame = (outputStart - rangeStartFrame).coerceAtLeast(0L)
        private val endFrame = minOf(totalFrames, outputEnd - rangeStartFrame).coerceAtLeast(0L)

        fun mixInto(
            outputL: FloatArray,
            outputR: FloatArray,
            chunkStart: Long,
            want: Int,
            tempL: FloatArray,
            tempR: FloatArray,
        ) {
            val overlapStart = maxOf(startFrame, chunkStart)
            val overlapEnd = minOf(endFrame, chunkStart + want)
            if (overlapStart >= overlapEnd) return
            val count = (overlapEnd - overlapStart).toInt().coerceAtMost(want)
            val got = reader.read(count, tempL, tempR)
            val offset = (overlapStart - chunkStart).toInt()
            for (i in 0 until got) {
                outputL[offset + i] += tempL[i] * gain
                outputR[offset + i] += tempR[i] * gain
            }
        }

        fun release() = baseReader.release()
    }

    private fun writeHeader(raf: RandomAccessFile, sampleRate: Int, dataBytes: Long) {
        val channels = 2
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36 + dataBytes).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * 2)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes.toInt())
        raf.write(header.array())
    }

    private class Pcm16Writer(private val raf: RandomAccessFile) {
        private val bytes = ByteArray(8_192 * 4)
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

        private fun toPcm16(value: Float): Short {
            val clamped = value.coerceIn(-1f, 1f)
            return (clamped * 32_767f).roundToInt().coerceIn(-32_768, 32_767).toShort()
        }
    }

    /** Потоковый PCM-декодер одного файла (MediaExtractor + MediaCodec), со срезом первых [startMs]. */
    private class PcmDecoder(context: Context, uri: Uri, startMs: Long) {
        private val extractor = MediaExtractor()
        private val codec: MediaCodec
        private val info = MediaCodec.BufferInfo()
        private var inputDone = false
        private var outputDone = false
        var sampleRate = 44_100
            private set
        private var channels = 2
        private var pcmFloat = false
        private var pendingL = FloatArray(32_768)
        private var pendingR = FloatArray(32_768)
        private var pendingFrames = 0
        private var skipFrames: Long

        init {
            extractor.setDataSource(context, uri, null)
            var track = -1
            var mime = ""
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val m = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (m.startsWith("audio/")) {
                    track = i
                    mime = m
                    break
                }
            }
            require(track >= 0) { "В файле нет аудиодорожки" }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            skipFrames = startMs.coerceAtLeast(0L) * sampleRate / 1000L
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
        }

        fun read(maxFrames: Int, outL: FloatArray, outR: FloatArray): Int {
            var produced = 0
            while (produced < maxFrames) {
                if (pendingFrames > 0) {
                    val n = minOf(pendingFrames, maxFrames - produced)
                    System.arraycopy(pendingL, 0, outL, produced, n)
                    System.arraycopy(pendingR, 0, outR, produced, n)
                    produced += n
                    if (n < pendingFrames) {
                        System.arraycopy(pendingL, n, pendingL, 0, pendingFrames - n)
                        System.arraycopy(pendingR, n, pendingR, 0, pendingFrames - n)
                    }
                    pendingFrames -= n
                    continue
                }
                if (outputDone) break
                feedInput()
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFormat = codec.outputFormat
                    sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmFloat = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4
                    }
                } else if (outIndex >= 0) {
                    val buffer = codec.getOutputBuffer(outIndex)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val bytesPerSample = if (pcmFloat) 4 else 2
                    val frameBytes = bytesPerSample * channels
                    val frames = if (frameBytes > 0) info.size / frameBytes else 0
                    if (frames > 0) {
                        ensureCapacity(pendingFrames + frames)
                        readPcm(buffer, frames, pendingL, pendingR, pendingFrames)
                        var total = pendingFrames + frames
                        if (skipFrames > 0) {
                            val s = minOf(skipFrames, total.toLong()).toInt()
                            System.arraycopy(pendingL, s, pendingL, 0, total - s)
                            System.arraycopy(pendingR, s, pendingR, 0, total - s)
                            total -= s
                            skipFrames -= s
                        }
                        pendingFrames = total
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            return produced
        }

        private fun feedInput() {
            if (inputDone) return
            val inIndex = codec.dequeueInputBuffer(10_000)
            if (inIndex < 0) return
            val buffer = codec.getInputBuffer(inIndex)!!
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) {
                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
            } else {
                codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                extractor.advance()
            }
        }

        private fun ensureCapacity(needed: Int) {
            if (pendingL.size >= needed) return
            var size = pendingL.size
            while (size < needed) size *= 2
            pendingL = pendingL.copyOf(size)
            pendingR = pendingR.copyOf(size)
        }

        private fun readPcm(
            buffer: java.nio.ByteBuffer,
            frames: Int,
            outL: FloatArray,
            outR: FloatArray,
            offset: Int,
        ) {
            buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
            if (pcmFloat) {
                for (i in 0 until frames) {
                    val l = buffer.float
                    if (channels == 1) {
                        outL[offset + i] = l
                        outR[offset + i] = l
                    } else {
                        val r = buffer.float
                        outL[offset + i] = l
                        outR[offset + i] = r
                        if (channels > 2) buffer.position(buffer.position() + 4 * (channels - 2))
                    }
                }
            } else {
                for (i in 0 until frames) {
                    val l = buffer.short / 32_768f
                    if (channels == 1) {
                        outL[offset + i] = l
                        outR[offset + i] = l
                    } else {
                        val r = buffer.short / 32_768f
                        outL[offset + i] = l
                        outR[offset + i] = r
                        if (channels > 2) buffer.position(buffer.position() + 2 * (channels - 2))
                    }
                }
            }
        }

        fun release() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }
    }

    /** Слой: декодер → пересэмплирование в 48 кГц со скоростью [rate]. */
    private class LayerReader(context: Context, uri: Uri, startMs: Long, private val rate: Double) : PcmFrameSource {
        private val decoder = PcmDecoder(context, uri, startMs)
        private var resampler: VarispeedResampler? = null
        private var pendL = FloatArray(16_384)
        private var pendR = FloatArray(16_384)
        private var pendingFrames = 0
        private var eos = false
        private val inL = FloatArray(8_192)
        private val inR = FloatArray(8_192)

        override fun read(frames: Int, outL: FloatArray, outR: FloatArray): Int {
            var produced = 0
            while (produced < frames) {
                if (pendingFrames > 0) {
                    val n = minOf(pendingFrames, frames - produced)
                    System.arraycopy(pendL, 0, outL, produced, n)
                    System.arraycopy(pendR, 0, outR, produced, n)
                    if (n < pendingFrames) {
                        System.arraycopy(pendL, n, pendL, 0, pendingFrames - n)
                        System.arraycopy(pendR, n, pendR, 0, pendingFrames - n)
                    }
                    pendingFrames -= n
                    produced += n
                    continue
                }
                if (eos) break
                val got = decoder.read(inL.size, inL, inR)
                if (got <= 0) {
                    eos = true
                    break
                }
                val r = resampler ?: VarispeedResampler(rate * decoder.sampleRate / TARGET_SR).also { resampler = it }
                val chunk = r.process(inL, inR, got) ?: continue
                if (pendL.size < chunk.frames) {
                    pendL = FloatArray(chunk.frames)
                    pendR = FloatArray(chunk.frames)
                }
                System.arraycopy(chunk.left, 0, pendL, 0, chunk.frames)
                System.arraycopy(chunk.right, 0, pendR, 0, chunk.frames)
                pendingFrames = chunk.frames
            }
            return produced
        }

        fun release() = decoder.release()
    }
}
