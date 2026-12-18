package dev.puremusic.android.domain

import java.net.URLDecoder
import java.net.URLEncoder

fun updateSearchHistory(current: List<String>, query: String, limit: Int = 12): List<String> {
    val normalized = query.trim().replace(Regex("\\s+"), " ").take(80)
    if (normalized.isEmpty()) return current
    return (listOf(normalized) + current.filterNot { it.equals(normalized, ignoreCase = true) }).take(limit)
}

fun encodeSearchHistory(queries: List<String>): String =
    queries.joinToString("\n") { URLEncoder.encode(it, "UTF-8") }

fun decodeSearchHistory(raw: String?): List<String> =
    raw.orEmpty().split('\n').mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        runCatching { URLDecoder.decode(line, "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() }
    }
