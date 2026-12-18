package dev.puremusic.android.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Настройка «Моей волны» по настроению треков.
 * Все оси — 0…1, где 0.5 — нейтрально (прежний подбор без влияния настроения).
 */
data class WaveMood(
    /** Медленно ↔ быстро (BPM из анализа). */
    val tempo: Float = 0.5f,
    /** Тихо ↔ мощно (интегральная громкость/громкость из анализа). */
    val energy: Float = 0.5f,
    /** Минор ↔ мажор (лад из тональности/Camelot). */
    val valence: Float = 0.5f,
    /** Любимое/частое ↔ новое/непроигранное. */
    val novelty: Float = 0.5f,
) {
    fun sanitized(): WaveMood = WaveMood(
        tempo = tempo.finiteOr(0.5f),
        energy = energy.finiteOr(0.5f),
        valence = valence.finiteOr(0.5f),
        novelty = novelty.finiteOr(0.5f),
    )

    val isNeutral: Boolean
        get() = listOf(tempo, energy, valence, novelty).all { abs(it - 0.5f) < 0.03f }

    /** Короткое описание для карточки на главной. */
    fun summary(): String {
        val preset = WaveMoodPresets.presets.firstOrNull { it.mood == sanitized() && !it.mood.isNeutral }
        if (preset != null) return "Настроение волны: ${preset.title}"
        if (isNeutral) return "Подобрано по лайкам и недавнему"
        val parts = buildList {
            if (tempo - 0.5f > 0.08f) add("быстрее") else if (tempo - 0.5f < -0.08f) add("медленнее")
            if (energy - 0.5f > 0.08f) add("энергичнее") else if (energy - 0.5f < -0.08f) add("спокойнее")
            if (valence - 0.5f > 0.08f) add("светлее") else if (valence - 0.5f < -0.08f) add("темнее")
            if (novelty - 0.5f > 0.08f) add("новое") else if (novelty - 0.5f < -0.08f) add("знакомое")
        }
        return if (parts.isEmpty()) "Подобрано по лайкам и недавнему" else "Волна: ${parts.joinToString(", ")}"
    }

    private fun Float.finiteOr(default: Float): Float = if (isFinite()) coerceIn(0f, 1f) else default
}

data class WaveMoodPreset(val id: String, val title: String, val mood: WaveMood, val description: String = "")

object WaveMoodPresets {
    val presets: List<WaveMoodPreset> = listOf(
        WaveMoodPreset("balanced", "Сбалансированное", WaveMood(), "Прежний подбор без настроения"),
        WaveMoodPreset("calm", "Спокойное", WaveMood(tempo = 0.25f, energy = 0.25f, valence = 0.5f, novelty = 0.4f), "Медленнее и тише"),
        WaveMoodPreset("bright", "Светлое", WaveMood(tempo = 0.55f, energy = 0.6f, valence = 0.9f, novelty = 0.45f), "Мажорные и светлые треки"),
        WaveMoodPreset("energetic", "Энергичное", WaveMood(tempo = 0.85f, energy = 0.9f, valence = 0.6f, novelty = 0.35f), "Быстрые и громкие"),
        WaveMoodPreset("sad", "Грустное", WaveMood(tempo = 0.35f, energy = 0.3f, valence = 0.1f, novelty = 0.45f), "Медленные и минорные"),
        WaveMoodPreset("night", "Ночное", WaveMood(tempo = 0.45f, energy = 0.4f, valence = 0.2f, novelty = 0.6f), "Тёмные, умеренный темп"),
        WaveMoodPreset("new", "Новое", WaveMood(tempo = 0.5f, energy = 0.5f, valence = 0.5f, novelty = 0.95f), "Непрослушанные треки"),
        WaveMoodPreset("familiar", "Знакомое", WaveMood(tempo = 0.5f, energy = 0.5f, valence = 0.5f, novelty = 0.05f), "Любимые и частые"),
    )
}

fun encodeWaveMood(mood: WaveMood): String {
    val clean = mood.sanitized()
    return listOf(clean.tempo, clean.energy, clean.valence, clean.novelty).joinToString(",")
}

fun decodeWaveMood(raw: String?): WaveMood {
    if (raw.isNullOrBlank()) return WaveMood()
    val parts = raw.split(',').mapNotNull { it.trim().toFloatOrNull() }
    if (parts.size != 4) return WaveMood()
    return WaveMood(parts[0], parts[1], parts[2], parts[3]).sanitized()
}

/** Проценты для подписи слайдера. */
fun moodPercent(value: Float): Int = (value.coerceIn(0f, 1f) * 100f).roundToInt()
