package dev.puremusic.android.domain

/**
 * Логика импорта папки: отбор аудиофайлов, пропуск уже импортированных и дубликатов,
 * сортировка и итоговое сообщение. Поиск по дереву SAF выполняется в data-слое.
 */
object FolderImport {
    data class Candidate(
        val uri: String,
        val name: String,
        val sizeBytes: Long = 0L,
        val mime: String? = null,
    )

    val AUDIO_EXTENSIONS: Set<String> = setOf(
        "mp3", "m4a", "m4b", "m4r", "aac", "flac", "wav", "wave", "opus", "ogg", "oga",
        "wma", "amr", "aiff", "aif", "mka", "mp4", "3gp", "mid", "midi", "dsf",
    )

    /** Файлы короче этого порога считаются отрывками/рингтонами и пропускаются при импорте. */
    const val MIN_IMPORT_DURATION_MS = 30_000L

    /** Короткий или пустой файл? Неизвестная длительность (0) не считается короткой. */
    fun isTooShort(durationMs: Long, minMs: Long = MIN_IMPORT_DURATION_MS): Boolean =
        durationMs in 1 until minMs

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

    /** Аудио, если провайдер отдал audio-тип или расширение из списка (бывает octet-stream). */
    fun isAudio(name: String?, mime: String?): Boolean {
        val m = mime?.trim()?.lowercase().orEmpty()
        if (m.startsWith("audio/")) return true
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return false
        return extensionOf(n) in AUDIO_EXTENSIONS
    }

    /** Убирает не-аудио, уже импортированное и дубликаты; сортирует по имени без учёта регистра. */
    fun select(candidates: List<Candidate>, existingUris: Set<String>): List<Candidate> {
        val seen = HashSet<String>(existingUris)
        val picked = ArrayList<Candidate>()
        for (candidate in candidates) {
            if (!isAudio(candidate.name, candidate.mime)) continue
            if (!seen.add(candidate.uri)) continue
            picked += candidate
        }
        return picked.sortedWith(compareBy({ it.name.lowercase() }, { it.uri }))
    }
}

data class FolderImportSummary(
    val added: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val total: Int = 0,
    val skippedShort: Int = 0,
) {
    fun message(): String {
        if (added == 0 && failed == 0 && skipped == 0 && skippedShort == 0) return "В папке не найдено аудиофайлов"
        if (added == 0 && failed == 0) {
            val parts = ArrayList<String>()
            if (skipped > 0) parts += "уже в библиотеке/дубли: $skipped"
            if (skippedShort > 0) parts += "коротких: $skippedShort"
            return "В папке нет новых аудиофайлов (" + parts.joinToString(" · ") + ")"
        }
        val parts = ArrayList<String>()
        parts += "Добавлено из папки: $added"
        if (skipped > 0) parts += "уже в библиотеке/дубли: $skipped"
        if (skippedShort > 0) parts += "коротких: $skippedShort"
        if (failed > 0) parts += "ошибок: $failed"
        return parts.joinToString(" · ")
    }
}

/** Итог импорта выбранных файлов (не папки). */
data class FileImportSummary(
    val added: Int = 0,
    val skippedShort: Int = 0,
    val failed: Int = 0,
    val skippedExisting: Int = 0,
) {
    fun message(minDurationMs: Long = FolderImport.MIN_IMPORT_DURATION_MS): String {
        val seconds = (minDurationMs / 1000).coerceAtLeast(1)
        if (added == 0 && failed == 0 && skippedShort == 0 && skippedExisting == 0) return "Не удалось импортировать файлы"
        if (added == 0 && failed == 0) {
            val parts = ArrayList<String>()
            if (skippedExisting > 0) parts += "уже в библиотеке: $skippedExisting"
            if (skippedShort > 0) parts += "короче $seconds с: $skippedShort"
            return "Файлы не добавлены (" + parts.joinToString(" · ") + ")"
        }
        val parts = ArrayList<String>()
        parts += "Импортировано треков: $added"
        if (skippedExisting > 0) parts += "уже в библиотеке: $skippedExisting"
        if (skippedShort > 0) parts += "коротких пропущено: $skippedShort"
        if (failed > 0) parts += "ошибок: $failed"
        return parts.joinToString(" · ")
    }
}
