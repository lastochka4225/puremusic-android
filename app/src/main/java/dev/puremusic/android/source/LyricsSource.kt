package dev.puremusic.android.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LyricsResult(
    val plain: String?,
    val synced: String?,
    val instrumental: Boolean = false,
)

data class LyricsUiState(
    val loading: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val text: String = "",
    val error: String? = null,
    val mediaId: String? = null,
    val lines: List<dev.puremusic.android.domain.LyricLine> = emptyList(),
    val cached: Boolean = false,
    val instrumental: Boolean = false,
)

/**
 * LRCLIB public API client: https://lrclib.net/docs
 * First tries exact /api/get, then falls back to /api/search.
 */
object LyricsSource {
    private const val USER_AGENT = "PureMusicAndroid/0.1 (https://github.com/lastochka4225/puremusic-android)"

    suspend fun fetch(title: String, artist: String, album: String, durationSec: Int): LyricsResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim().ifBlank { "Unknown Artist" }
        val exactUrl = buildString {
            append("https://lrclib.net/api/get?artist_name=").append(enc(cleanArtist))
            append("&track_name=").append(enc(cleanTitle))
            if (album.isNotBlank()) append("&album_name=").append(enc(album.trim()))
            if (durationSec > 0) append("&duration=").append(durationSec)
        }
        val exact = runCatching { httpGet(exactUrl) }.getOrNull()
        if (exact != null) {
            parseGetResponse(exact)?.let { return it }
        }
        val query = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
        val searchUrl = "https://lrclib.net/api/search?q=${enc(query)}"
        val search = httpGet(searchUrl)
        return parseSearchResponse(search, cleanTitle, cleanArtist, durationSec)
    }

    private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun JSONObject.lyricString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

    fun parseGetResponse(json: String): LyricsResult? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val plain = obj.lyricString("plainLyrics")
        val synced = obj.lyricString("syncedLyrics")
        val instrumental = obj.optBoolean("instrumental", false)
        if (plain == null && synced == null && !instrumental) return null
        return LyricsResult(plain, synced, instrumental)
    }

    fun parseSearchResponse(json: String, title: String = "", artist: String = "", durationSec: Int = 0): LyricsResult? {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return null
        fun normalized(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val candidates = (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val result = parseGetResponse(obj.toString()) ?: return@mapNotNull null
            if (title.isNotBlank() && normalized(obj.optString("trackName")) != normalized(title)) return@mapNotNull null
            if (artist.isNotBlank() && normalized(obj.optString("artistName")) != normalized(artist)) return@mapNotNull null
            val delta = kotlin.math.abs(obj.optDouble("duration", durationSec.toDouble()) - durationSec)
            if (durationSec > 0 && delta > 15) return@mapNotNull null
            val score = if (title.isBlank() && artist.isBlank()) -index.toDouble() else (if (result.synced != null) 5.0 else 0.0) - delta
            result to score
        }
        return candidates.maxByOrNull { it.second }?.first
    }

    /** Plain lyrics when present, otherwise timestamp tags are stripped from synced lyrics. */
    fun displayLyrics(result: LyricsResult): String {
        result.plain?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        val synced = result.synced ?: return ""
        val timestamp = Regex("""\[[0-9]{1,2}:[0-9]{2}(?:[.:][0-9]{1,3})?]""")
        val metadata = Regex("""^\[[a-zA-Z]+:.*\]$""")
        return synced.lines()
            .map { line -> line.replace(timestamp, "").trim() }
            .filter { it.isNotEmpty() && !metadata.matches(it) }
            .joinToString("\n")
    }
}
