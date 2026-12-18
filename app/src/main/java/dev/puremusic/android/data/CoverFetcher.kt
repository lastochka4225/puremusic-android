package dev.puremusic.android.data

import android.content.Context
import android.graphics.BitmapFactory
import dev.puremusic.android.domain.damerauLevenshtein
import dev.puremusic.android.domain.normalizeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.max

data class CoverCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val imageUrl: String,
)

/**
 * Finds missing album covers via public Deezer search (primary) and iTunes Search (fallback).
 * Matching is conservative: title/artist similarity must be high enough, otherwise no cover
 * is saved. The image itself is stored in files/covers and the track row is updated.
 */
class CoverFetcher(private val context: Context) {
    suspend fun fetch(track: TrackEntity): String? = withContext(Dispatchers.IO) {
        if (track.title.isBlank()) return@withContext null
        val query = listOf(track.artist, track.title)
            .filter { it.isNotBlank() && it != "Неизвестный исполнитель" }
            .joinToString(" ")
        if (query.isBlank()) return@withContext null
        val deezer = runCatching { getText("https://api.deezer.com/search?q=${enc(query)}&limit=10") }
            .getOrNull()?.let { parseDeezerSearch(it) }.orEmpty()
        val best = bestMatch(track, deezer)
            ?: runCatching {
                getText("https://itunes.apple.com/search?term=${enc(query)}&entity=song&media=music&limit=10")
            }.getOrNull()?.let { parseItunesSearch(it) }?.let { bestMatch(track, it) }
            ?: return@withContext null
        val bytes = downloadImage(best.imageUrl) ?: return@withContext null
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val file = File(dir, "auto_${Integer.toHexString(track.uri.hashCode())}.img")
        runCatching { file.writeBytes(bytes) }.getOrNull()?.let { file.absolutePath }
    }

    private fun getText(url: String): String {
        val connection = open(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadImage(url: String): ByteArray? {
        val connection = open(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) return null
            val type = connection.contentType.orEmpty().lowercase()
            if (type.isNotBlank() && !type.startsWith("image/")) return null
            val limit = 8 * 1024 * 1024
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > limit) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            if (bytes.size < 500) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            return bytes
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PureMusicAndroid/0.1 (open-source music player)")
            setRequestProperty("Accept", "*/*")
        }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        fun parseDeezerSearch(json: String): List<CoverCandidate> {
            val data = runCatching { JSONObject(json).optJSONArray("data") }.getOrNull() ?: return emptyList()
            return buildList {
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val title = item.optString("title")
                    val artist = item.optJSONObject("artist")?.optString("name").orEmpty()
                    val album = item.optJSONObject("album")
                    val image = album?.optString("cover_xl").orEmpty()
                        .ifBlank { album?.optString("cover_big").orEmpty() }
                        .ifBlank { album?.optString("cover_medium").orEmpty() }
                    if (title.isBlank() || image.isBlank()) continue
                    add(CoverCandidate(title, artist, album?.optString("title").orEmpty(), image))
                }
            }
        }

        fun parseItunesSearch(json: String): List<CoverCandidate> {
            val results = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return emptyList()
            return buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val title = item.optString("trackName")
                    val artist = item.optString("artistName")
                    val album = item.optString("collectionName")
                    var image = item.optString("artworkUrl100")
                    if (title.isBlank() || image.isBlank()) continue
                    if (image.contains("100x100bb")) image = image.replace("100x100bb", "600x600bb")
                    add(CoverCandidate(title, artist, album, image))
                }
            }
        }

        fun bestMatch(track: TrackEntity, candidates: List<CoverCandidate>): CoverCandidate? =
            candidates.map { it to matchScore(track, it) }
                .filter { it.second >= 0.72 }
                .maxByOrNull { it.second }
                ?.first

        fun matchScore(track: TrackEntity, candidate: CoverCandidate): Double {
            val titleSim = similarity(track.title, candidate.title)
            val artistSim = similarity(track.artist, candidate.artist)
            if (titleSim < 0.72 || artistSim < 0.55) return 0.0
            val albumSim = if (
                track.album.isNotBlank() &&
                track.album != "Локальная библиотека" &&
                candidate.album.isNotBlank()
            ) {
                similarity(track.album, candidate.album)
            } else {
                0.0
            }
            return titleSim * 0.62 + artistSim * 0.33 + albumSim * 0.05
        }

        private fun similarity(a: String, b: String): Double {
            val first = normalizeText(a)
            val second = normalizeText(b)
            if (first.isEmpty() || second.isEmpty()) return 0.0
            if (first == second) return 1.0
            if (first.contains(second) || second.contains(first)) {
                val ratio = minOf(first.length, second.length).toDouble() / max(first.length, second.length)
                return 0.85 + ratio * 0.12
            }
            val distance = damerauLevenshtein(first, second)
            return (1.0 - distance.toDouble() / max(first.length, second.length)).coerceIn(0.0, 1.0)
        }
    }
}
