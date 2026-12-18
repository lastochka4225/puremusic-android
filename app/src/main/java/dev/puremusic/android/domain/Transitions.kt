package dev.puremusic.android.domain

import kotlin.math.abs
import kotlin.math.roundToInt

val CROSSFADE_OPTIONS = listOf(0, 2, 4, 6, 8)

fun nextCrossfadeSeconds(current: Int): Int {
    val index = CROSSFADE_OPTIONS.indexOf(current)
    return CROSSFADE_OPTIONS[(index + 1).mod(CROSSFADE_OPTIONS.size)]
}

fun crossfadeLabel(seconds: Int): String = if (seconds <= 0) "Выкл" else "$seconds с"

/**
 * Aligns the transition duration to a whole number of beats of the current track
 * when its beat grid is known; clamps to 1.5–15 s. Falls back to the base duration.
 */
fun beatAlignedFadeMs(baseMs: Long, beatPeriodMs: Long?): Long {
    if (baseMs <= 0L) return 0L
    if (beatPeriodMs == null || beatPeriodMs <= 0L) return baseMs
    val beats = (baseMs.toDouble() / beatPeriodMs).roundToInt().coerceAtLeast(1)
    return (beats * beatPeriodMs).coerceIn(1_500L, 15_000L)
}

private const val MIN_FADE_MS = 1_500L
private const val MAX_FADE_MS = 15_000L
private const val MIN_DOWNBEAT_CONFIDENCE = 0.15f

/** Сильные доли из полной сетки трека: индексы phase, phase + meter, … */
fun downbeatsFromBeats(beatsMs: List<Long>, downbeatPhase: Int, meter: Int): List<Long> {
    val m = meter.coerceIn(1, 12)
    val phase = ((downbeatPhase % m) + m) % m
    if (beatsMs.size < 2) return emptyList()
    return beatsMs.filterIndexed { index, _ -> index >= phase && (index - phase) % m == 0 }
}

/**
 * Громкость текущего трека: короткий подъём в начале и плавное затухание в конце.
 * В середине трека множитель ровно 1 — без провалов после ручного/авто-перехода.
 */
fun trackVolumeFactor(
    positionMs: Long,
    durationMs: Long,
    fadeMs: Long,
    sinceTrackStartMs: Long,
    startFadeMs: Long = 180L,
): Float {
    var factor = 1f
    if (fadeMs > 0L && durationMs > 0L) {
        val remaining = durationMs - positionMs
        if (remaining > 0L && remaining <= fadeMs) {
            val linear = (remaining.toDouble() / fadeMs).coerceIn(0.0, 1.0).toFloat()
            factor *= linear * linear * (3f - 2f * linear)
        }
    }
    if (startFadeMs > 0L && sinceTrackStartMs in 0L until startFadeMs) {
        factor *= (sinceTrackStartMs.toFloat() / startFadeMs).coerceIn(0f, 1f)
    }
    return factor.coerceIn(0f, 1f)
}

/**
 * Длина перехода по сохранённой сетке долей: выбираем ближайшую к `duration - baseMs`
 * долю (или сильную долю, если она уверенная), чтобы кроссфейд начался ровно на ней,
 * а закончился вместе с треком. Без сетки — прежняя привязка по среднему периоду.
 */
fun gridAlignedFadeMs(
    baseMs: Long,
    trackDurationMs: Long,
    beatTimesMs: List<Long>,
    downbeatPhase: Int = 0,
    meter: Int = 4,
    downbeatConfidence: Float = 0f,
    beatPeriodMs: Long? = null,
): Long {
    if (baseMs <= 0L) return 0L
    if (trackDurationMs <= 0L || beatTimesMs.size < 2) return beatAlignedFadeMs(baseMs, beatPeriodMs)
    val downbeats = if (downbeatConfidence >= MIN_DOWNBEAT_CONFIDENCE) {
        downbeatsFromBeats(beatTimesMs, downbeatPhase, meter)
    } else {
        emptyList()
    }
    val marks = if (downbeats.size >= 2) downbeats else beatTimesMs
    val target = trackDurationMs - baseMs
    val chosen = marks
        .filter { mark ->
            if (mark <= 0L || mark >= trackDurationMs) return@filter false
            val fade = trackDurationMs - mark
            fade in MIN_FADE_MS..MAX_FADE_MS
        }
        .minByOrNull { abs(it - target) }
        ?: return beatAlignedFadeMs(baseMs, beatPeriodMs)
    return (trackDurationMs - chosen).coerceIn(MIN_FADE_MS, MAX_FADE_MS)
}
