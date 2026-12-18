package dev.puremusic.android.source

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

data class AutoEqEntry(
    val name: String,
    val source: String,
    val rig: String,
    val url: String,
)

/**
 * Online catalog of AutoEq recommended results from the MIT-licensed
 * jaakkopasanen/AutoEq repository. The app downloads the recommended list once,
 * caches it locally and fetches ParametricEQ.txt on demand; no dataset is bundled.
 */
class AutoEqCatalog(private val context: Context) {
    private val cacheFile = File(context.filesDir, "autoeq_recommended.md")

    suspend fun search(query: String, limit: Int = 8): List<AutoEqEntry> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val text = loadCatalog()
        filterEntries(parseRecommended(text), trimmed, limit)
    }

    suspend fun fetchProfileText(entry: AutoEqEntry): String = withContext(Dispatchers.IO) {
        httpGet(entry.url)
    }

    private suspend fun loadCatalog(): String = withContext(Dispatchers.IO) {
        val cached = if (cacheFile.exists() && cacheFile.length() > 10_000) cacheFile.readText() else null
        if (cached != null) return@withContext cached
        val text = httpGet(BASE_URL + "README.md")
        runCatching { cacheFile.writeText(text) }
        text
    }

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PureMusicAndroid/0.1 (open-source music player)")
            setRequestProperty("Accept", "text/plain")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val BASE_URL = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
        private val ENTRY = Regex("""^- \[(.+?)]\(\./(.+)\)$""")

        fun parseRecommended(markdown: String): List<AutoEqEntry> = buildList {
            for (line in markdown.lineSequence()) {
                val match = ENTRY.matchEntire(line.trim()) ?: continue
                val name = match.groupValues[1].trim()
                val encodedPath = match.groupValues[2].trim().trimStart('.', '/')
                val segments = encodedPath.split('/').filter { it.isNotBlank() }.map(::decodeSegment)
                if (segments.isEmpty()) continue
                val leaf = segments.last()
                val source = segments.first()
                val rig = if (segments.size >= 3) segments.subList(1, segments.size - 1).joinToString(" / ") else ""
                val file = encodeSegment("$leaf ParametricEQ.txt")
                add(
                    AutoEqEntry(
                        name = name,
                        source = source,
                        rig = rig,
                        url = BASE_URL + encodedPath + "/" + file,
                    ),
                )
            }
        }

        fun filterEntries(entries: List<AutoEqEntry>, query: String, limit: Int = 8): List<AutoEqEntry> {
            if (query.trim().length < 2) return emptyList()
            val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return emptyList()
            val normalizedQuery = query.trim().lowercase()
            return entries.asSequence()
                .filter { entry ->
                    val haystack = "${entry.name} ${entry.source} ${entry.rig}".lowercase()
                    tokens.all { haystack.contains(it) }
                }
                .sortedWith(
                    compareByDescending<AutoEqEntry> { it.name.lowercase().startsWith(normalizedQuery) }
                        .thenBy { it.name.lowercase() },
                )
                .take(limit)
                .toList()
        }

        private fun decodeSegment(segment: String): String =
            runCatching { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment)

        private fun encodeSegment(segment: String): String =
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }
}

private val GENERIC_AUDIO_NAMES = setOf(
    "speaker", "phone", "built-in speaker", "wired headset", "wired headphones",
    "headphones", "headset", "usb audio", "usb headset", "bluetooth",
)

/** Cleans an output device product name into a usable AutoEq catalog search query. */
fun deviceAutoEqQuery(productName: String?): String? {
    val name = productName?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
    if (name.length < 2) return null
    if (name.lowercase() in GENERIC_AUDIO_NAMES) return null
    return name
}
