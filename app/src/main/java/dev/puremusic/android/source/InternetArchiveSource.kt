package dev.puremusic.android.source

import dev.puremusic.android.data.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class ArchiveItem(
    val identifier: String,
    val title: String,
    val creator: String,
    val year: String,
    val description: String,
    val licenseUrl: String?,
)

data class ArchiveSearchState(
    val query: String = "",
    val loading: Boolean = false,
    val resolvingId: String? = null,
    val results: List<ArchiveItem> = emptyList(),
    val error: String? = null,
    val playError: String? = null,
)

/**
 * Internet Archive public audio search and metadata API.
 * Docs: https://archive.org/developers/advancedsearch.html and /metadata.
 * Only item metadata and direct public file URLs are read; item licenses are
 * shown in the UI and must be respected by the user.
 */
class InternetArchiveSource {
    suspend fun search(query: String, rows: Int = 24): List<ArchiveItem> {
        val q = "(${query.trim()}) AND mediatype:(audio)"
        val url = "https://archive.org/advancedsearch.php?q=${enc(q)}" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=year&fl%5B%5D=description&fl%5B%5D=licenseurl" +
            "&rows=$rows&page=1&output=json"
        return parseSearchResponse(httpGet(url))
    }

    suspend fun resolveTracks(identifier: String): List<TrackEntity> {
        val json = httpGet("https://archive.org/metadata/${enc(identifier)}")
        return parseMetadata(identifier, json).map { remote ->
            TrackEntity(
                uri = remote.url,
                title = remote.title,
                artist = remote.artist,
                album = remote.album,
                durationMs = remote.durationMs,
                sizeBytes = remote.sizeBytes,
                mime = remote.format,
                filename = remote.filename,
            )
        }
    }

    private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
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

    companion object {
        const val USER_AGENT = "PureMusicAndroid/0.1 (open-source music player)"

        fun parseSearchResponse(json: String): List<ArchiveItem> {
            val root = JSONObject(json)
            val docs = root.optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
            return buildList {
                for (i in 0 until docs.length()) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val identifier = doc.optString("identifier").trim()
                    if (identifier.isBlank()) continue
                    add(
                        ArchiveItem(
                            identifier = identifier,
                            title = textValue(doc, "title").ifBlank { identifier },
                            creator = textValue(doc, "creator").ifBlank { "Неизвестный автор" },
                            year = textValue(doc, "year"),
                            description = cleanDescription(textValue(doc, "description")),
                            licenseUrl = doc.optString("licenseurl").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }

        /**
         * Resolves the playable audio files of one item. Prefers MP3 derivatives when
         * present so the same recording is not queued twice as FLAC + MP3.
         */
        fun parseMetadata(
            identifier: String,
            json: String,
            preferredBaseUrl: String = "https://archive.org/download",
        ): List<RemoteTrack> {
            val root = JSONObject(json)
            val metadata = root.optJSONObject("metadata") ?: JSONObject()
            val itemTitle = textValue(metadata, "title").ifBlank { identifier }
            val itemArtist = textValue(metadata, "creator").ifBlank { "Неизвестный автор" }
            val itemLicense = metadata.optString("licenseurl").takeIf { it.isNotBlank() }
            val files = root.optJSONArray("files") ?: return emptyList()

            data class Entry(val track: RemoteTrack, val trackNumber: Int)

            val candidates = buildList {
                for (i in 0 until files.length()) {
                    val file = files.optJSONObject(i) ?: continue
                    val name = file.optString("name")
                    if (name.isBlank()) continue
                    val format = file.optString("format")
                    if (!isAudioFile(name, format)) continue
                    val title = textValue(file, "title").ifBlank { titleFromFilename(name) }
                    val artist = textValue(file, "artist").ifBlank { textValue(file, "creator").ifBlank { itemArtist } }
                    val album = textValue(file, "album").ifBlank { itemTitle }
                    val trackNumber = file.optString("track").toIntOrNull() ?: Int.MAX_VALUE
                    add(
                        Entry(
                            RemoteTrack(
                                identifier = identifier,
                                title = title,
                                artist = artist,
                                album = album,
                                url = downloadUrl(preferredBaseUrl, identifier, name),
                                durationMs = parseLengthMs(file.optString("length")),
                                sizeBytes = file.optString("size").toLongOrNull() ?: 0L,
                                format = format.lowercase(),
                                filename = name.substringAfterLast('/'),
                                licenseUrl = itemLicense,
                            ),
                            trackNumber,
                        ),
                    )
                }
            }
            if (candidates.isEmpty()) return emptyList()
            val mp3s = candidates.filter { it.track.format.contains("mp3") }
            val chosen = if (mp3s.isNotEmpty()) mp3s else candidates
            return chosen.sortedWith(compareBy({ it.trackNumber }, { it.track.filename })).map { it.track }
        }

        fun parseLengthMs(length: String): Long {
            val value = length.trim().replace(',', '.')
            if (value.isEmpty()) return 0L
            val parts = value.split(':')
            return if (parts.size == 1) {
                ((parts[0].toDoubleOrNull() ?: return 0L) * 1000).toLong()
            } else {
                var total = 0.0
                for (part in parts) {
                    val number = part.toDoubleOrNull() ?: return 0L
                    total = total * 60.0 + number
                }
                (total * 1000).toLong()
            }
        }

        fun downloadUrl(baseUrl: String, identifier: String, filename: String): String {
            val encodedId = encodePathSegment(identifier)
            val encodedName = filename.split('/').filter { it.isNotEmpty() }.joinToString("/") { encodePathSegment(it) }
            return "${baseUrl.trimEnd('/')}/$encodedId/$encodedName"
        }

        fun serveFallbackUrl(url: String): String? =
            if (url.startsWith("https://archive.org/download/")) {
                url.replaceFirst("https://archive.org/download/", "https://archive.org/serve/")
            } else {
                null
            }

        fun isAudioFile(filename: String, format: String): Boolean {
            val lowerFormat = format.lowercase()
            val lowerName = filename.lowercase()
            if (lowerName.contains("spectrogram") || lowerFormat.contains("spectrogram")) return false
            val audioFormats = listOf("mp3", "flac", "ogg", "wave", "wav", "aiff", "aac", "m4a", "opus")
            val audioExtensions = listOf(".mp3", ".flac", ".ogg", ".opus", ".wav", ".m4a", ".aac", ".aiff")
            return audioFormats.any { lowerFormat.contains(it) } ||
                audioExtensions.any { lowerName.endsWith(it) }
        }

        fun titleFromFilename(name: String): String {
            val leaf = name.substringAfterLast('/').substringBeforeLast('.', name)
            return leaf.replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifBlank { "Без названия" }
        }

        private fun textValue(obj: JSONObject, key: String): String {
            val value = obj.opt(key) ?: return ""
            return when (value) {
                is JSONArray -> (0 until value.length()).mapNotNull { index ->
                    value.optString(index).takeIf { it.isNotBlank() }
                }.joinToString(", ")
                is String -> value.trim()
                else -> value.toString().trim()
            }
        }

        private fun cleanDescription(text: String): String =
            text.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(400)

        private fun encodePathSegment(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}

data class RemoteTrack(
    val identifier: String,
    val title: String,
    val artist: String,
    val album: String,
    val url: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val format: String,
    val filename: String,
    val licenseUrl: String? = null,
)
