package dev.puremusic.android.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.puremusic.android.domain.CoverMeter
import dev.puremusic.android.domain.CoverMeterFrame
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Separate decoded-media histories for the two crossfade decks, read against player clocks. */
object LiveCoverSignal {
    data class Clock(val positionMs: Long = 0, val sampledMs: Long = 0, val speed: Float = 1f, val playing: Boolean = false, val gain: Float = 0f) {
        fun position(now: Long) = positionMs + if (playing) ((now - sampledMs).coerceAtLeast(0) * speed).toLong() else 0L
    }
    data class Frame(val positionMs: Long, val levels: CoverMeterFrame)
    @Volatile var enabled = false
        private set
    private var owners = 0
    private val clocks = arrayOf(Clock(), Clock())
    private val frames = arrayOf(ArrayDeque<Frame>(), ArrayDeque<Frame>())
    @Synchronized fun clock(deck: Int, positionMs: Long, speed: Float, playing: Boolean, gain: Float) {
        clocks[deck] = Clock(positionMs, SystemClock.elapsedRealtime(), speed, playing, gain)
    }
    @Synchronized fun position(deck: Int): Long = clocks[deck].position(SystemClock.elapsedRealtime())
    @Synchronized fun push(deck: Int, frame: Frame) {
        frames[deck].addLast(frame)
        while (frames[deck].size > 500) frames[deck].removeFirst()
    }
    @Synchronized fun clear(deck: Int) { frames[deck].clear() }
    @Synchronized fun clear() { frames.forEach { it.clear() } }
    @Synchronized fun retain() { owners++; enabled = true }
    @Synchronized fun release() {
        owners = (owners - 1).coerceAtLeast(0)
        if (owners == 0) {
            enabled = false
            frames.forEach { it.clear() }
        }
    }
    @Synchronized fun current(): CoverMeterFrame {
        val now = SystemClock.elapsedRealtime()
        var bass = 0f; var low = 0f; var mid = 0f; var high = 0f
        for (deck in 0..1) {
            val clock = clocks[deck]
            if (!clock.playing || clock.gain <= 0f) continue
            val position = clock.position(now)
            val frame = frames[deck].lastOrNull { it.positionMs <= position && position - it.positionMs < 300 } ?: continue
            bass += frame.levels.bass * clock.gain
            low += frame.levels.low * clock.gain
            mid += frame.levels.mid * clock.gain
            high += frame.levels.high * clock.gain
        }
        return CoverMeterFrame(bass.coerceIn(0f, 1f), low.coerceIn(0f, 1f), mid.coerceIn(0f, 1f), high.coerceIn(0f, 1f))
    }
}

@OptIn(UnstableApi::class)
class LiveCoverAudioProcessor(private val deck: Int = 0) : BaseAudioProcessor() {
    private var meter: CoverMeter? = null
    private var channels = 2
    private var rate = 48000
    private var encoding = C.ENCODING_PCM_16BIT
    private var anchorMs: Long? = null
    private var samples = 0L
    private var wasEnabled = false
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        rate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        meter = CoverMeter(rate)
        return inputAudioFormat
    }
    override fun onFlush() { meter = CoverMeter(rate); anchorMs = null; samples = 0; LiveCoverSignal.clear(deck) }
    override fun onReset() { meter = null; anchorMs = null; LiveCoverSignal.clear(deck) }
    override fun queueInput(inputBuffer: ByteBuffer) {
        // Media3 drains with the shared EMPTY_BUFFER; putting it into itself throws.
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining())
        val enabled = LiveCoverSignal.enabled
        if (enabled) {
            if (!wasEnabled) { anchorMs = null; samples = 0; meter = CoverMeter(rate); LiveCoverSignal.clear(deck) }
            if (anchorMs == null) anchorMs = LiveCoverSignal.position(deck)
            val pcm = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            val bytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
            while (pcm.remaining() >= channels * bytes) {
                var mono = 0.0
                repeat(channels) { mono += if (bytes == 4) pcm.float.toDouble() else pcm.short / 32768.0 }
                samples++
                meter?.sample(mono / channels)?.let {
                    LiveCoverSignal.push(deck, LiveCoverSignal.Frame(anchorMs!! + samples * 1000 / rate, it))
                }
            }
        }
        wasEnabled = enabled
        output.put(inputBuffer).flip()
    }
}
