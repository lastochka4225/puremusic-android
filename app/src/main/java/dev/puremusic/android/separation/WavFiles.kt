package dev.puremusic.android.separation

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * WAV PCM16 (стерео или моно) для стемов: запись с замером длины в конце,
 * чтение с потоковым доступом. Только java.io — годится для JVM-тестов.
 */
class Pcm16WavWriter(file: File, private val sampleRate: Int, private val channels: Int = 2) : Closeable {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val bytes = ByteArray(FRAMES_PER_WRITE * channels * 2)
    private val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    private var bufferedFrames = 0
    private var dataBytes = 0L

    init {
        raf.write(header(0L))
    }

    /** Пишет один стерео-кадр (при моно берётся левый канал). */
    fun writeFrame(left: Float, right: Float) {
        view.putShort(toPcm16(left))
        if (channels == 2) view.putShort(toPcm16(right))
        bufferedFrames++
        if (bufferedFrames >= FRAMES_PER_WRITE) flush()
    }

    fun writeBlock(left: FloatArray, right: FloatArray, frames: Int, offset: Int = 0) {
        for (i in 0 until frames) writeFrame(left[offset + i], right[offset + i])
    }

    private fun flush() {
        if (bufferedFrames == 0) return
        val byteCount = bufferedFrames * channels * 2
        raf.write(bytes, 0, byteCount)
        dataBytes += byteCount
        view.clear()
        bufferedFrames = 0
    }

    override fun close() {
        flush()
        val end = raf.length()
        raf.seek(0)
        raf.write(header(dataBytes))
        raf.seek(end)
        raf.close()
    }

    private fun header(dataBytes: Long): ByteArray {
        val blockAlign = channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36 + dataBytes).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * blockAlign)
        header.putShort(blockAlign.toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes.toInt())
        return header.array()
    }

    private companion object {
        const val FRAMES_PER_WRITE = 4_096

        fun toPcm16(value: Float): Short {
            val clamped = value.coerceIn(-1f, 1f)
            return (clamped * 32_767f).roundToInt().coerceIn(-32_768, 32_767).toShort()
        }
    }
}

/** Читатель WAV PCM16 (моно/стерео): отдаёт кадры как float пары L/R. */
class Pcm16WavReader(file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    val sampleRate: Int
    val channels: Int
    val frames: Long
    private var dataOffset = 0L
    private val buffer: ByteArray
    private val view: ByteBuffer
    private var bufferFrames = 0
    private var bufferPos = 0
    private var eof = false

    init {
        val header = ByteArray(12)
        raf.readFully(header)
        require(String(header, 0, 4, Charsets.US_ASCII) == "RIFF" && String(header, 8, 4, Charsets.US_ASCII) == "WAVE") {
            "не WAV: ${file.name}"
        }
        var rate = 0
        var chans = 0
        var bits = 0
        var format = 0
        var dataBytes = 0L
        var foundData = false
        val chunkHeader = ByteArray(8)
        while (true) {
            raf.readFully(chunkHeader)
            val id = String(chunkHeader, 0, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL
            if (id == "fmt ") {
                val fmt = ByteArray(size.toInt())
                raf.readFully(fmt)
                val v = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                format = v.short.toInt()
                chans = v.short.toInt()
                rate = v.int
                v.int // byteRate
                v.short // blockAlign
                bits = v.short.toInt()
            } else if (id == "data") {
                dataOffset = raf.filePointer
                dataBytes = minOf(size, raf.length() - dataOffset).coerceAtLeast(0L)
                foundData = true
                break
            } else {
                raf.seek(raf.filePointer + size + (size and 1L))
            }
        }
        require(foundData) { "в WAV нет блока data" }
        require(format == 1 && bits == 16) { "поддерживается только WAV PCM16" }
        require(chans == 1 || chans == 2) { "поддерживается моно или стерео" }
        sampleRate = rate
        channels = chans
        val bytesPerFrame = chans * 2
        frames = dataBytes / bytesPerFrame
        buffer = ByteArray(BUFFER_FRAMES * bytesPerFrame)
        view = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
        raf.seek(dataOffset)
    }

    /** Читает не больше [maxFrames] кадров в [left]/[right] с индекса 0; возвращает число кадров (0 — конец). */
    fun read(left: FloatArray, right: FloatArray, maxFrames: Int): Int {
        var written = 0
        while (written < maxFrames) {
            if (bufferPos >= bufferFrames) {
                if (eof) break
                val byteCount = buffer.size
                val read = raf.read(buffer, 0, byteCount).coerceAtLeast(0)
                bufferFrames = read / (channels * 2)
                bufferPos = 0
                view.clear()
                if (bufferFrames == 0) eof = true
                if (bufferFrames == 0) break
            }
            val n = minOf(maxFrames - written, bufferFrames - bufferPos)
            val bytesPerFrame = channels * 2
            var pos = bufferPos * bytesPerFrame
            for (i in 0 until n) {
                val l = view.getShort(pos) / 32_768f
                val r = if (channels == 2) view.getShort(pos + 2) / 32_768f else l
                left[written + i] = l
                right[written + i] = r
                pos += bytesPerFrame
            }
            bufferPos += n
            written += n
        }
        return written
    }

    override fun close() = raf.close()

    private companion object {
        const val BUFFER_FRAMES = 8_192
    }
}

/** Временный сырой файл: float32 little-endian, стерео (L,R подряд), 44,1 кГц. */
object RawFloatPcm {
    class Writer(file: File) : Closeable {
        private val out: OutputStream = BufferedOutputStream(file.outputStream(), 1 shl 16)
        private val buffer = ByteBuffer.allocate(FRAMES_PER_FLUSH * 8).order(ByteOrder.LITTLE_ENDIAN)
        private var pendingFrames = 0
        private var totalFrames = 0L

        val frames: Long get() = totalFrames

        fun write(left: FloatArray, right: FloatArray, count: Int, offset: Int = 0) {
            for (i in 0 until count) {
                buffer.putFloat(left[offset + i])
                buffer.putFloat(right[offset + i])
                pendingFrames++
                if (pendingFrames >= FRAMES_PER_FLUSH) flush()
            }
        }

        private fun flush() {
            if (pendingFrames == 0) return
            out.write(buffer.array(), 0, pendingFrames * 8)
            buffer.clear()
            totalFrames += pendingFrames
            pendingFrames = 0
        }

        override fun close() {
            flush()
            out.flush()
            out.close()
        }

        private companion object {
            const val FRAMES_PER_FLUSH = 2_048
        }
    }

    class Reader(file: File) : StereoPcmSource, Closeable {
        private val raf = RandomAccessFile(file, "r")
        override val frames: Long = raf.length() / 8
        private val buffer = ByteBuffer.allocate(8_192 * 8).order(ByteOrder.LITTLE_ENDIAN)

        override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray): Int {
            if (start >= frames) return 0
            val available = minOf(count.toLong(), frames - start).toInt()
            raf.seek(start * 8)
            val bytesLeft = available * 8
            var produced = 0
            while (produced < available) {
                val want = minOf(available - produced, 8_192) * 8
                val readBytes = raf.read(buffer.array(), 0, minOf(want, bytesLeft - produced * 8))
                if (readBytes <= 0) break
                val framesRead = readBytes / 8
                buffer.clear()
                for (i in 0 until framesRead) {
                    left[produced + i] = buffer.float
                    right[produced + i] = buffer.float
                }
                produced += framesRead
            }
            return produced
        }

        override fun close() = raf.close()
    }
}
