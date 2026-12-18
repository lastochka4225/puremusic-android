package dev.puremusic.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

const val EQ_BAND_COUNT = 10
const val EQ_MIN_DB = -12f
const val EQ_MAX_DB = 12f
const val EQ_PREAMP_MIN_DB = -12f
const val EQ_PREAMP_MAX_DB = 6f
val EQ_BAND_FREQUENCIES = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

data class EqPreset(val name: String, val preampDb: Float, val gainsDb: List<Float>)

val EQ_PRESETS = listOf(
    EqPreset("Плоский", 0f, List(EQ_BAND_COUNT) { 0f }),
    EqPreset("Басы", -4f, listOf(6f, 5.5f, 4.5f, 2.5f, 0f, 0f, 0f, 0f, 0f, 0f)),
    EqPreset("Тёплый", -2f, listOf(2f, 1.5f, 1f, 0f, -0.5f, 0f, 0.5f, 1f, 1.5f, 1.5f)),
    EqPreset("Вокал", -2f, listOf(0f, 0f, -1f, -2f, -1f, 2f, 4f, 3f, 1f, 0f)),
    EqPreset("Рок", -3f, listOf(4f, 3.5f, 2f, 0f, -1f, -1f, 0.5f, 2f, 3f, 4f)),
    EqPreset("Электроника", -3f, listOf(5f, 4f, 2f, 0f, 0f, 1f, 2f, 3f, 4f, 3f)),
)

const val EQ_TASTE_COUNT = 5
const val EQ_TASTE_MIN_DB = -6f
const val EQ_TASTE_MAX_DB = 6f
val EQ_TASTE_LABELS = listOf("Басы", "Теплота", "Присутствие", "Высокие", "Воздух")

/** Maps the 5 taste axes onto the 10 graphic EQ bands. */
fun tasteCurveGains(taste: List<Float>): List<Float> {
    val bass = taste.getOrElse(0) { 0f }
    val warmth = taste.getOrElse(1) { 0f }
    val presence = taste.getOrElse(2) { 0f }
    val high = taste.getOrElse(3) { 0f }
    val air = taste.getOrElse(4) { 0f }
    return listOf(
        0.9f * bass,
        0.9f * bass,
        0.6f * warmth,
        0.6f * warmth,
        0.4f * presence,
        0.5f * presence,
        0.5f * presence,
        0.6f * high + 0.4f * air,
        0.6f * high + 0.6f * air,
        0.8f * air,
    )
}

fun effectiveGains(base: List<Float>, taste: List<Float>): List<Float> {
    val curve = tasteCurveGains(taste)
    return List(EQ_BAND_COUNT) { index ->
        ((base.getOrElse(index) { 0f }) + curve[index]).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
    }
}

data class EqProfile(
    val id: String,
    val name: String,
    val enabled: Boolean = false,
    val preampDb: Float = 0f,
    val gainsDb: List<Float> = List(EQ_BAND_COUNT) { 0f },
    val presetIndex: Int = 0,
    val limiterEnabled: Boolean = true,
    val crossfeedEnabled: Boolean = false,
    val maximizerEnabled: Boolean = false,
    val loudnessCompEnabled: Boolean = false,
    val taste: List<Float> = List(5) { 0f },
)

val DEFAULT_EQ_PROFILES = listOf(
    EqProfile("headphones", "Наушники"),
    EqProfile("speaker", "Колонка"),
    EqProfile("car", "Машина"),
    EqProfile("custom", "Пользовательский"),
)

data class DspEqState(
    val enabled: Boolean = false,
    val preampDb: Float = 0f,
    val gainsDb: List<Float> = List(EQ_BAND_COUNT) { 0f },
    val presetIndex: Int = 0,
    val limiterEnabled: Boolean = true,
    val crossfeedEnabled: Boolean = false,
    val maximizerEnabled: Boolean = false,
    val loudnessCompEnabled: Boolean = false,
    val taste: List<Float> = List(5) { 0f },
    val profiles: List<EqProfile> = DEFAULT_EQ_PROFILES,
    val activeProfileId: String = DEFAULT_EQ_PROFILES.first().id,
    val autoSwitch: Boolean = true,
)

/**
 * Process-wide DSP equalizer state + processor instance. The service attaches
 * [processor] to ExoPlayer; the UI edits the state through this object.
 */
object DspEqualizer {
    val processor = BiquadEqAudioProcessor()
    private val _state = MutableStateFlow(DspEqState())
    val state: StateFlow<DspEqState> = _state.asStateFlow()
    @Volatile private var systemVolumeRatio = 1f

    init {
        processor.update(false, 0f, List(EQ_BAND_COUNT) { 0f }, true)
    }

    private fun applyState(state: DspEqState) {
        _state.value = state
        processor.update(
            state.enabled, state.preampDb, effectiveGains(state.gainsDb, state.taste),
            state.limiterEnabled, state.crossfeedEnabled, state.maximizerEnabled, state.loudnessCompEnabled,
        )
    }

    private fun push(state: DspEqState) {
        val active = state.profiles.firstOrNull { it.id == state.activeProfileId }
        val profiles = if (active == null) {
            state.profiles
        } else {
            state.profiles.map { profile ->
                if (profile.id == state.activeProfileId) {
                    profile.copy(
                        enabled = state.enabled,
                        preampDb = state.preampDb,
                        gainsDb = state.gainsDb,
                        presetIndex = state.presetIndex,
                        limiterEnabled = state.limiterEnabled,
                        crossfeedEnabled = state.crossfeedEnabled,
                        maximizerEnabled = state.maximizerEnabled,
                        loudnessCompEnabled = state.loudnessCompEnabled,
                        taste = state.taste,
                    )
                } else {
                    profile
                }
            }
        }
        applyState(state.copy(profiles = profiles))
    }

    fun setEnabled(enabled: Boolean) = push(_state.value.copy(enabled = enabled))

    fun setLimiterEnabled(enabled: Boolean) = push(_state.value.copy(limiterEnabled = enabled))

    fun setCrossfeedEnabled(enabled: Boolean) = push(_state.value.copy(crossfeedEnabled = enabled))

    fun setMaximizerEnabled(enabled: Boolean) = push(_state.value.copy(maximizerEnabled = enabled))

    fun setLoudnessCompEnabled(enabled: Boolean) = push(_state.value.copy(loudnessCompEnabled = enabled))

    fun setTaste(index: Int, db: Float) {
        if (index !in 0 until EQ_TASTE_COUNT) return
        val taste = _state.value.taste.toMutableList()
        taste[index] = db.coerceIn(EQ_TASTE_MIN_DB, EQ_TASTE_MAX_DB)
        push(_state.value.copy(taste = taste))
    }

    fun setTasteAll(taste: List<Float>) {
        if (taste.size != EQ_TASTE_COUNT) return
        push(
            _state.value.copy(
                taste = taste.map { it.coerceIn(EQ_TASTE_MIN_DB, EQ_TASTE_MAX_DB) },
            ),
        )
    }

    fun resetProfile() = push(
        _state.value.copy(
            preampDb = 0f,
            gainsDb = List(EQ_BAND_COUNT) { 0f },
            presetIndex = 0,
            limiterEnabled = true,
            crossfeedEnabled = false,
            maximizerEnabled = false,
            loudnessCompEnabled = false,
            taste = List(EQ_TASTE_COUNT) { 0f },
        ),
    )

    fun autoPreamp() {
        val maxGain = _state.value.gainsDb.maxOrNull() ?: 0f
        push(
            _state.value.copy(
                preampDb = (-maxOf(0f, maxGain)).coerceIn(EQ_PREAMP_MIN_DB, 0f),
                presetIndex = -1,
            ),
        )
    }

    fun copyActiveToCustom() {
        val state = _state.value
        val active = state.profiles.firstOrNull { it.id == state.activeProfileId } ?: return
        val updatedProfiles = state.profiles.map { profile ->
            if (profile.id == "custom") {
                profile.copy(
                    enabled = active.enabled,
                    preampDb = active.preampDb,
                    gainsDb = active.gainsDb,
                    presetIndex = active.presetIndex,
                    limiterEnabled = active.limiterEnabled,
                    crossfeedEnabled = active.crossfeedEnabled,
                    maximizerEnabled = active.maximizerEnabled,
                    loudnessCompEnabled = active.loudnessCompEnabled,
                    taste = active.taste,
                )
            } else {
                profile
            }
        }
        applyState(state.copy(profiles = updatedProfiles))
    }

    fun createSecondaryProcessor(): BiquadEqAudioProcessor {
        val state = _state.value
        return BiquadEqAudioProcessor().apply {
            update(
                state.enabled, state.preampDb, effectiveGains(state.gainsDb, state.taste),
                state.limiterEnabled, state.crossfeedEnabled, state.maximizerEnabled, state.loudnessCompEnabled,
            )
            updateVolumeRatio(systemVolumeRatio)
        }
    }

    fun setSystemVolumeRatio(ratio: Float) {
        systemVolumeRatio = ratio.coerceIn(0f, 1f)
        processor.updateVolumeRatio(systemVolumeRatio)
    }

    fun setPreamp(db: Float) = push(
        _state.value.copy(preampDb = db.coerceIn(EQ_PREAMP_MIN_DB, EQ_PREAMP_MAX_DB), presetIndex = -1),
    )

    fun setBand(index: Int, db: Float) {
        if (index !in 0 until EQ_BAND_COUNT) return
        val gains = _state.value.gainsDb.toMutableList()
        gains[index] = db.coerceIn(EQ_MIN_DB, EQ_MAX_DB)
        push(_state.value.copy(gainsDb = gains, presetIndex = -1))
    }

    fun setPreset(index: Int) {
        val preset = EQ_PRESETS.getOrNull(index) ?: return
        push(
            _state.value.copy(
                preampDb = preset.preampDb,
                gainsDb = preset.gainsDb,
                presetIndex = index,
            ),
        )
    }

    fun selectProfile(id: String) {
        val state = _state.value
        val profile = state.profiles.firstOrNull { it.id == id } ?: return
        applyState(
            state.copy(
                activeProfileId = id,
                enabled = profile.enabled,
                preampDb = profile.preampDb,
                gainsDb = profile.gainsDb,
                presetIndex = profile.presetIndex,
                limiterEnabled = profile.limiterEnabled,
                crossfeedEnabled = profile.crossfeedEnabled,
                maximizerEnabled = profile.maximizerEnabled,
                loudnessCompEnabled = profile.loudnessCompEnabled,
                taste = profile.taste,
            ),
        )
    }

    fun setAutoSwitch(enabled: Boolean) = applyState(_state.value.copy(autoSwitch = enabled))

    fun applyCurve(gainsDb: List<Float>, preampDb: Float) {
        if (gainsDb.size != EQ_BAND_COUNT) return
        push(
            _state.value.copy(
                gainsDb = gainsDb.map { it.coerceIn(EQ_MIN_DB, EQ_MAX_DB) },
                preampDb = preampDb.coerceIn(EQ_PREAMP_MIN_DB, EQ_PREAMP_MAX_DB),
                presetIndex = -1,
                taste = List(EQ_TASTE_COUNT) { 0f },
            ),
        )
    }

    fun restoreAll(profiles: List<EqProfile>, activeProfileId: String, autoSwitch: Boolean) {
        val safeProfiles = if (profiles.isEmpty()) DEFAULT_EQ_PROFILES else profiles
        val active = safeProfiles.firstOrNull { it.id == activeProfileId } ?: safeProfiles.first()
        applyState(
            DspEqState(
                enabled = active.enabled,
                preampDb = active.preampDb,
                gainsDb = active.gainsDb,
                presetIndex = active.presetIndex,
                limiterEnabled = active.limiterEnabled,
                crossfeedEnabled = active.crossfeedEnabled,
                maximizerEnabled = active.maximizerEnabled,
                loudnessCompEnabled = active.loudnessCompEnabled,
                taste = active.taste,
                profiles = safeProfiles,
                activeProfileId = active.id,
                autoSwitch = autoSwitch,
            ),
        )
    }

    fun restore(enabled: Boolean, preampDb: Float, gainsDb: List<Float>?) {
        val gains = if (gainsDb != null && gainsDb.size == EQ_BAND_COUNT) {
            gainsDb.map { it.coerceIn(EQ_MIN_DB, EQ_MAX_DB) }
        } else {
            List(EQ_BAND_COUNT) { 0f }
        }
        val clampedPreamp = preampDb.coerceIn(EQ_PREAMP_MIN_DB, EQ_PREAMP_MAX_DB)
        val matchingPreset = EQ_PRESETS.indexOfFirst { preset ->
            preset.gainsDb == gains && abs(preset.preampDb - clampedPreamp) < 0.01f
        }
        push(
            DspEqState(
                enabled = enabled,
                preampDb = clampedPreamp,
                gainsDb = gains,
                presetIndex = if (matchingPreset >= 0) matchingPreset else -1,
                limiterEnabled = _state.value.limiterEnabled,
                crossfeedEnabled = _state.value.crossfeedEnabled,
                maximizerEnabled = _state.value.maximizerEnabled,
                loudnessCompEnabled = _state.value.loudnessCompEnabled,
                taste = _state.value.taste,
            ),
        )
    }
}

/** Maps currently connected outputs to one of the built-in EQ profile ids. */
fun autoProfileId(
    hasWiredHeadphones: Boolean,
    hasBluetooth: Boolean,
    hasUsbAudio: Boolean,
    bluetoothName: String = "",
): String {
    val name = bluetoothName.lowercase()
    if (hasBluetooth && listOf("car", "авто", "auto", "carplay").any { name.contains(it) }) return "car"
    if (hasBluetooth && listOf("speaker", "колонк", "tv", "телевизор", "soundbar").any { name.contains(it) }) return "speaker"
    if (hasWiredHeadphones || hasBluetooth || hasUsbAudio) return "headphones"
    return "speaker"
}

/**
 * Real-time 10-band peaking EQ implemented as a Media3 [AudioProcessor].
 * Supports PCM 16-bit and float; any other encoding passes through untouched.
 */
@OptIn(UnstableApi::class)
class BiquadEqAudioProcessor : BaseAudioProcessor() {
    @Volatile private var configEnabled = false
    @Volatile private var configPreampDb = 0f
    @Volatile private var configGains: List<Float> = List(EQ_BAND_COUNT) { 0f }
    @Volatile private var configLimiter = true
    @Volatile private var configCrossfeed = false
    @Volatile private var configMaximizer = false
    @Volatile private var configLoudnessComp = false
    @Volatile private var systemVolumeRatio = 1f
    @Volatile private var configVersion = 0L

    private var appliedVersion = -1L
    private var sampleRate = 0
    private var channelCount = 0
    private var encoding = C.ENCODING_INVALID

    private val b0 = DoubleArray(EQ_BAND_COUNT)
    private val b1 = DoubleArray(EQ_BAND_COUNT)
    private val b2 = DoubleArray(EQ_BAND_COUNT)
    private val a1 = DoubleArray(EQ_BAND_COUNT)
    private val a2 = DoubleArray(EQ_BAND_COUNT)
    private var z1 = Array(1) { DoubleArray(EQ_BAND_COUNT) }
    private var z2 = Array(1) { DoubleArray(EQ_BAND_COUNT) }
    private var limiterEnvelope = DoubleArray(1)
    private var limiterReleaseCoeff = 0.0
    private var crossPrevLeft = 0.0
    private var crossPrevRight = 0.0
    private var maximizerLow = DoubleArray(1)
    private var maximizerHighState = DoubleArray(1)
    private var compLow = DoubleArray(1)
    private var compHighState = DoubleArray(1)
    private var maximizerLowCoeff = 0.0
    private var maximizerHighCoeff = 0.0
    private val limiterThreshold = 10.0.pow(-1.0 / 20.0)
    private var preampLinear = 1.0

    fun update(
        enabled: Boolean,
        preampDb: Float,
        gainsDb: List<Float>,
        limiterEnabled: Boolean = true,
        crossfeedEnabled: Boolean = false,
        maximizerEnabled: Boolean = false,
        loudnessCompEnabled: Boolean = false,
    ) {
        configEnabled = enabled
        configPreampDb = preampDb
        configGains = if (gainsDb.size == EQ_BAND_COUNT) gainsDb.toList() else List(EQ_BAND_COUNT) { 0f }
        configLimiter = limiterEnabled
        configCrossfeed = crossfeedEnabled
        configMaximizer = maximizerEnabled
        configLoudnessComp = loudnessCompEnabled
        configVersion++
    }

    fun updateVolumeRatio(ratio: Float) {
        systemVolumeRatio = ratio.coerceIn(0f, 1f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        encoding = inputAudioFormat.encoding
        z1 = Array(channelCount) { DoubleArray(EQ_BAND_COUNT) }
        z2 = Array(channelCount) { DoubleArray(EQ_BAND_COUNT) }
        limiterEnvelope = DoubleArray(channelCount)
        limiterReleaseCoeff = exp(-1.0 / (0.12 * sampleRate.coerceAtLeast(1)))
        crossPrevLeft = 0.0
        crossPrevRight = 0.0
        maximizerLow = DoubleArray(channelCount)
        maximizerHighState = DoubleArray(channelCount)
        compLow = DoubleArray(channelCount)
        compHighState = DoubleArray(channelCount)
        maximizerLowCoeff = 1.0 - exp(-2.0 * PI * 150.0 / sampleRate.coerceAtLeast(1))
        maximizerHighCoeff = 1.0 - exp(-2.0 * PI * 4000.0 / sampleRate.coerceAtLeast(1))
        appliedVersion = -1L
        return inputAudioFormat
    }

    override fun onFlush() {
        z1 = Array(channelCount.coerceAtLeast(1)) { DoubleArray(EQ_BAND_COUNT) }
        z2 = Array(channelCount.coerceAtLeast(1)) { DoubleArray(EQ_BAND_COUNT) }
        limiterEnvelope = DoubleArray(channelCount.coerceAtLeast(1))
        crossPrevLeft = 0.0
        crossPrevRight = 0.0
        maximizerLow = DoubleArray(channelCount.coerceAtLeast(1))
        maximizerHighState = DoubleArray(channelCount.coerceAtLeast(1))
        compLow = DoubleArray(channelCount.coerceAtLeast(1))
        compHighState = DoubleArray(channelCount.coerceAtLeast(1))
    }

    override fun onReset() {
        sampleRate = 0
        channelCount = 0
        encoding = C.ENCODING_INVALID
        appliedVersion = -1L
    }

    private fun rebuildFilters() {
        val gains = configGains
        preampLinear = 10.0.pow(configPreampDb / 20.0)
        for (band in 0 until EQ_BAND_COUNT) {
            val frequency = EQ_BAND_FREQUENCIES[band].toDouble()
            val gain = gains.getOrElse(band) { 0f }.toDouble()
            if (sampleRate <= 0 || frequency >= sampleRate * 0.45 || abs(gain) < 0.001) {
                b0[band] = 1.0; b1[band] = 0.0; b2[band] = 0.0; a1[band] = 0.0; a2[band] = 0.0
                continue
            }
            val a = 10.0.pow(gain / 40.0)
            val w0 = 2.0 * PI * frequency / sampleRate
            val alpha = sin(w0) / (2.0 * 1.4)
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha / a
            b0[band] = (1.0 + alpha * a) / a0
            b1[band] = (-2.0 * cosW0) / a0
            b2[band] = (1.0 - alpha * a) / a0
            a1[band] = (-2.0 * cosW0) / a0
            a2[band] = (1.0 - alpha / a) / a0
        }
        appliedVersion = configVersion
    }

    private fun processSample(channel: Int, input: Double): Double {
        var x = input
        for (band in 0 until EQ_BAND_COUNT) {
            val y = b0[band] * x + z1[channel][band]
            z1[channel][band] = b1[band] * x - a1[band] * y + z2[channel][band]
            z2[channel][band] = b2[band] * x - a2[band] * y
            x = y
        }
        x *= preampLinear
        if (configLoudnessComp) {
            val boostDb = (1f - systemVolumeRatio).coerceIn(0f, 1f) * 6.0
            if (boostDb > 0.05) {
                val gain = 10.0.pow(boostDb / 20.0)
                val lowPrev = compLow[channel]
                val low = lowPrev + maximizerLowCoeff * (x - lowPrev)
                compLow[channel] = low
                val hpPrev = compHighState[channel]
                val hpState = hpPrev + maximizerHighCoeff * (x - hpPrev)
                compHighState[channel] = hpState
                val high = x - hpState
                val mid = x - low - high
                x = low * gain + mid + high * gain
            }
        }
        if (configMaximizer) {
            val lowPrev = maximizerLow[channel]
            val low = lowPrev + maximizerLowCoeff * (x - lowPrev)
            maximizerLow[channel] = low
            val hpPrev = maximizerHighState[channel]
            val hpState = hpPrev + maximizerHighCoeff * (x - hpPrev)
            maximizerHighState[channel] = hpState
            val high = x - hpState
            val mid = x - low - high
            x = low * 1.6 + mid * 1.1 + high * 1.4
        }
        if (configLimiter) {
            val peak = abs(x)
            val previous = limiterEnvelope[channel]
            val envelope = if (peak > previous) {
                peak
            } else {
                previous * limiterReleaseCoeff + peak * (1.0 - limiterReleaseCoeff)
            }
            limiterEnvelope[channel] = envelope
            if (envelope > limiterThreshold) {
                x *= limiterThreshold / envelope
            }
        }
        return x.coerceIn(-1.0, 1.0)
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        inputBuffer.order(ByteOrder.nativeOrder())
        val enabled = configEnabled
        val channels = channelCount.coerceAtLeast(1)
        val sampleBytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frameBytes = channels * sampleBytes
        if (!enabled || sampleRate <= 0 || frameBytes <= 0) {
            output.put(inputBuffer)
            output.flip()
            inputBuffer.position(inputBuffer.limit())
            return
        }
        if (appliedVersion != configVersion) rebuildFilters()
        val frames = remaining / frameBytes
        val crossfeedActive = configCrossfeed && channels == 2
        val values = DoubleArray(channels)
        if (encoding == C.ENCODING_PCM_FLOAT) {
            for (frame in 0 until frames) {
                for (channel in 0 until channels) values[channel] = inputBuffer.float.toDouble()
                if (crossfeedActive) {
                    val left = processSample(0, values[0])
                    val right = processSample(1, values[1])
                    val outLeft = left * 0.75 + crossPrevRight * 0.25
                    val outRight = right * 0.75 + crossPrevLeft * 0.25
                    crossPrevLeft = left
                    crossPrevRight = right
                    output.putFloat(outLeft.toFloat())
                    output.putFloat(outRight.toFloat())
                } else {
                    for (channel in 0 until channels) {
                        output.putFloat(processSample(channel, values[channel]).toFloat())
                    }
                }
            }
        } else {
            for (frame in 0 until frames) {
                for (channel in 0 until channels) values[channel] = inputBuffer.short / 32768.0
                if (crossfeedActive) {
                    val left = processSample(0, values[0])
                    val right = processSample(1, values[1])
                    val outLeft = left * 0.75 + crossPrevRight * 0.25
                    val outRight = right * 0.75 + crossPrevLeft * 0.25
                    crossPrevLeft = left
                    crossPrevRight = right
                    output.putShort((outLeft * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                    output.putShort((outRight * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                } else {
                    for (channel in 0 until channels) {
                        val processed = processSample(channel, values[channel])
                        output.putShort((processed * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                    }
                }
            }
        }
        while (inputBuffer.hasRemaining()) output.put(inputBuffer.get())
        output.flip()
        inputBuffer.position(inputBuffer.limit())
    }
}
