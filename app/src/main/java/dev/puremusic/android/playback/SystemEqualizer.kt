package dev.puremusic.android.playback

import android.media.audiofx.Equalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqBand(
    val index: Int,
    val centerHz: Int,
    val levelDb: Float,
)

data class EqState(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val bands: List<EqBand> = emptyList(),
    val presets: List<String> = emptyList(),
    val currentPreset: Int = 0,
    val minDb: Float = -15f,
    val maxDb: Float = 15f,
    val error: String? = null,
)

/**
 * Thin wrapper around Android's system Equalizer.
 * Device support and band count vary by vendor, so every call is guarded by callers.
 */
class SystemEqualizer(audioSessionId: Int) : AutoCloseable {
    private val equalizer = Equalizer(0, audioSessionId)

    init {
        equalizer.enabled = true
    }

    val bandCount: Int get() = equalizer.numberOfBands.toInt()
    private val range: ShortArray get() = equalizer.bandLevelRange
    private val minMb: Int get() = range[0].toInt()
    private val maxMb: Int get() = range[1].toInt()

    fun snapshot(): EqState {
        val bands = (0 until bandCount).map { index ->
            val band = index.toShort()
            EqBand(
                index = index,
                centerHz = (equalizer.getCenterFreq(band) / 1000).coerceAtLeast(0),
                levelDb = equalizer.getBandLevel(band) / 100f,
            )
        }
        val presets = (0 until equalizer.numberOfPresets.toInt()).map { index ->
            equalizer.getPresetName(index.toShort()).toString()
        }
        return EqState(
            available = true,
            enabled = equalizer.enabled,
            bands = bands,
            presets = presets,
            currentPreset = equalizer.currentPreset.toInt(),
            minDb = minMb / 100f,
            maxDb = maxMb / 100f,
        )
    }

    fun setEnabled(enabled: Boolean) {
        equalizer.enabled = enabled
    }

    fun setBandLevelDb(index: Int, db: Float) {
        if (index !in 0 until bandCount) return
        val millibels = (db * 100f).toInt().coerceIn(minMb, maxMb).toShort()
        equalizer.setBandLevel(index.toShort(), millibels)
    }

    fun usePreset(index: Int) {
        if (index !in 0 until equalizer.numberOfPresets.toInt()) return
        equalizer.usePreset(index.toShort())
    }

    override fun close() {
        runCatching { equalizer.release() }
    }
}

/**
 * Process-wide bridge between the playback service (which owns the real audio session id)
 * and the UI ViewModel. Both live in the same app process.
 */
object EqualizerHost {
    private val _state = MutableStateFlow(
        EqState(error = "Эквалайзер станет доступен после начала воспроизведения."),
    )
    val state: StateFlow<EqState> = _state.asStateFlow()

    private var equalizer: SystemEqualizer? = null
    private var attachedSessionId: Int = -1

    @Synchronized
    fun attach(sessionId: Int) {
        if (sessionId <= 0) return
        if (sessionId == attachedSessionId && equalizer != null) return
        runCatching { equalizer?.close() }
        equalizer = null
        attachedSessionId = sessionId
        runCatching {
            val created = SystemEqualizer(sessionId)
            val snapshot = created.snapshot()
            equalizer = created
            _state.value = snapshot
        }.onFailure {
            attachedSessionId = -1
            _state.value = EqState(available = false, error = "Эквалайзер недоступен на этом устройстве")
        }
    }

    private fun update(action: (SystemEqualizer) -> Unit) {
        val eq = equalizer
        if (eq == null) {
            _state.value = _state.value.copy(error = "Эквалайзер станет доступен после начала воспроизведения.")
            return
        }
        runCatching {
            action(eq)
            _state.value = eq.snapshot()
        }.onFailure {
            _state.value = _state.value.copy(error = it.message ?: "Ошибка эквалайзера")
        }
    }

    fun setEnabled(enabled: Boolean) = update { it.setEnabled(enabled) }
    fun setPreset(index: Int) = update { it.usePreset(index) }
    fun setBandLevelDb(index: Int, db: Float) = update { it.setBandLevelDb(index, db) }

    @Synchronized
    fun release() {
        runCatching { equalizer?.close() }
        equalizer = null
        attachedSessionId = -1
        _state.value = EqState()
    }
}
