package dev.puremusic.android.domain

/** Повторы в «Моей волне»: трек не повторяется сутки после проигрывания и хранится в истории неделю. */
const val WAVE_COOLDOWN_MS: Long = 24L * 60L * 60L * 1000L
const val WAVE_HISTORY_KEEP_MS: Long = 7L * 24L * 60L * 60L * 1000L

/** История проигрывания «Моей волны»: uri → время последнего проигрывания (epoch ms). */
fun encodeWaveHistory(history: Map<String, Long>): String =
    history.entries.joinToString("\n") { "${it.key}\t${it.value}" }

fun decodeWaveHistory(text: String?): Map<String, Long> {
    if (text.isNullOrBlank()) return emptyMap()
    val result = LinkedHashMap<String, Long>()
    for (line in text.split('\n')) {
        val tab = line.lastIndexOf('\t')
        if (tab <= 0 || tab >= line.lastIndex) continue
        val uri = line.substring(0, tab)
        val time = line.substring(tab + 1).toLongOrNull() ?: continue
        if (uri.isNotBlank() && time > 0L) {
            val previous = result[uri]
            if (previous == null || time > previous) result[uri] = time
        }
    }
    return result
}

fun pruneWaveHistory(
    history: Map<String, Long>,
    nowMs: Long,
    keepMs: Long = WAVE_HISTORY_KEEP_MS,
): Map<String, Long> =
    history.filterValues { time -> nowMs - time <= keepMs && time <= nowMs + 60_000L }

/** Треки, которые проигрывались в «Моей волне» меньше суток назад. */
fun waveCooldownSet(
    history: Map<String, Long>,
    nowMs: Long,
    cooldownMs: Long = WAVE_COOLDOWN_MS,
): Set<String> =
    history.filterValues { time -> nowMs - time < cooldownMs && time <= nowMs + 60_000L }.keys
