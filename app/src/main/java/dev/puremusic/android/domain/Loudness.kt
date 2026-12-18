package dev.puremusic.android.domain

import kotlin.math.pow

enum class NormalizationMode(val label: String, val targetDb: Float?) {
    OFF("Выкл", null),
    STANDARD("-14 дБ", -14f),
    LOUD("-11 дБ", -11f),
}

/**
 * Computes an attenuation-only correction from the analysed RMS level to a target.
 * Positive boosts are clamped to 0 because ExoPlayer volume cannot safely exceed 1.
 */
fun normalizationGainDb(loudnessDb: Float?, targetDb: Float?): Float {
    if (loudnessDb == null || targetDb == null || loudnessDb <= -100f) return 0f
    return (targetDb - loudnessDb).coerceIn(-18f, 0f)
}

fun normalizationVolume(loudnessDb: Float?, targetDb: Float?): Float {
    val gainDb = normalizationGainDb(loudnessDb, targetDb)
    return 10.0.pow(gainDb / 20.0).toFloat().coerceIn(0.05f, 1f)
}
