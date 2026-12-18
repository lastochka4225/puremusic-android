package dev.puremusic.android.domain

import java.io.File
import java.security.MessageDigest

/**
 * Стем HTDemucs v4 — в порядке выходов модели.
 * Кэш стемов: `<files>/stems/<key>/{drums,bass,other,vocals}.wav` + `manifest.json`.
 * WAV — PCM16 стерео 44,1 кГц; сумма четырёх стемов ≈ исходный микс.
 */
enum class Stem(val index: Int, val id: String, val title: String) {
    DRUMS(0, "drums", "Ударные"),
    BASS(1, "bass", "Бас"),
    OTHER(2, "other", "Остальное"),
    VOCALS(3, "vocals", "Вокал");

    val fileName: String get() = "$id.wav"
}

/** Готовый набор стемов одного трека (из кэша). */
data class StemSet(
    val key: String,
    val directoryPath: String,
    val sampleRate: Int = StemMix.SAMPLE_RATE,
    val frames: Long,
    val codec: String = "pcm16",
) {
    val directory: File get() = File(directoryPath)
    fun file(stem: Stem): File = File(directoryPath, stem.fileName)
    val durationMs: Long get() = if (sampleRate > 0) frames * 1000L / sampleRate else 0L
}

/** Ключ кэша стемов для трека: стабильный хэш версии файла. */
object StemKeys {
    private val valid = Regex("^[0-9a-f]{24}$")

    fun forTrack(uri: String, sizeBytes: Long, durationMs: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$uri|$sizeBytes|$durationMs".toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    fun isValid(key: String): Boolean = valid.matches(key)
}

/** Манифест набора стемов в кэше (`manifest.json`). */
data class StemManifest(
    val key: String,
    val sampleRate: Int,
    val frames: Long,
    val codec: String = "pcm16",
    val createdAt: Long,
) {
    fun toJson(): String = buildString {
        append('{')
        append("\"key\":\"").append(key.replace("\"", "")).append("\",")
        append("\"sampleRate\":").append(sampleRate).append(',')
        append("\"frames\":").append(frames).append(',')
        append("\"codec\":\"").append(codec.replace("\"", "")).append("\",")
        append("\"createdAt\":").append(createdAt)
        append('}')
    }

    companion object {
        fun decode(text: String?): StemManifest? {
            if (text.isNullOrBlank()) return null
            fun string(name: String): String? =
                Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(text)?.groupValues?.getOrNull(1)
            fun long(name: String): Long? =
                Regex("\"$name\"\\s*:\\s*(-?\\d+)").find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()
            val key = string("key") ?: return null
            val sampleRate = long("sampleRate")?.toInt() ?: return null
            val frames = long("frames") ?: return null
            if (frames <= 0 || sampleRate <= 0) return null
            return StemManifest(
                key = key,
                sampleRate = sampleRate,
                frames = frames,
                codec = string("codec") ?: "pcm16",
                createdAt = long("createdAt") ?: 0L,
            )
        }
    }
}

/** Гейны стемов для стилей «Минус» / «Акапелла» (порт StylePreset из iOS). */
object StemMix {
    const val SAMPLE_RATE = 44_100

    data class Gains(val vocals: Float, val music: Float)

    /**
     * `intensity` 0…1: у «Минуса» вокал уходит от 1 к 0, у «Акапеллы» музыка уходит от 1 к 0.
     * Для остальных стилей стемы не нужны — null.
     */
    fun gains(style: TrackStyle, intensity: Float): Gains? {
        val t = intensity.coerceIn(0f, 1f)
        return when (style) {
            TrackStyle.MINUS -> Gains(vocals = 1f - t, music = 1f)
            TrackStyle.ACAPELLA -> Gains(vocals = 1f, music = 1f - t)
            else -> null
        }
    }

    fun gainFor(gains: Gains, stem: Stem): Float = if (stem == Stem.VOCALS) gains.vocals else gains.music
}
