package dev.puremusic.android.data

/**
 * Pure metadata helpers used both during import and in JVM tests.
 * Nothing here touches Android or provider APIs.
 */
private val NOISE_PHRASES = listOf(
    "official video", "official audio", "official music video", "lyric video", "lyrics",
    "visualizer", "audio", "hd", "hq", "4k", "1080p", "720p", "клип", "премьера",
    "live session", "official", "video", "topic", "m/v", "pv",
)
private val BRACKET = Regex("""\s*[\(\[\{]([^()\[\]{}]+)[\)\]\}]\s*""")

fun displayTitle(name: String): String {
    val leaf = name.substringAfterLast('/').substringBeforeLast('.', name)
    return leaf.trim().ifBlank { "Без названия" }
}

fun cleanTrackTitle(value: String): String {
    var result = value
    while (true) {
        val match = BRACKET.find(result) ?: break
        val content = match.groupValues[1].lowercase().trim()
        if (content.isNotEmpty() && NOISE_PHRASES.any { content == it || content == "$it remastered" }) {
            result = result.removeRange(match.range)
        } else {
            // Keep meaningful parentheticals such as "Судно (Борис Рыжий)".
            break
        }
    }
    return result.replace(Regex("\\s+"), " ").trim().ifBlank { "Без названия" }
}

/** Splits a file stem like "Artist - Title" when artist metadata is absent. */
fun parseArtistAndTitle(fileStem: String): Pair<String?, String> {
    val cleaned = cleanTrackTitle(fileStem)
    val separator = cleaned.indexOf(" - ")
    if (separator > 0) {
        val artist = cleaned.substring(0, separator).trim()
        val title = cleaned.substring(separator + 3).trim()
        if (artist.isNotBlank() && title.isNotBlank()) return artist to cleanTrackTitle(title)
    }
    return null to cleaned
}

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0) / 1000)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}
