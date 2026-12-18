package dev.puremusic.android.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class OnlineTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val streamUrl: String? = null,
)

data class OnlineArtist(
    val id: String,
    val name: String,
    val albumCount: Int = 0,
)

data class OnlineAlbum(
    val id: String,
    val title: String,
    val artist: String = "",
    val year: Int? = null,
    val trackCount: Int = 0,
    val version: String? = null,
)

enum class YandexSearchKind(val label: String) {
    TRACKS("Треки"),
    ARTISTS("Исполнители"),
    ALBUMS("Альбомы"),
}

data class OnlineSearchState(
    val sourceId: String = "jamendo",
    val loading: Boolean = false,
    val resolvingId: String? = null,
    val results: List<OnlineTrack> = emptyList(),
    val error: String? = null,
    val playError: String? = null,
)

/** State of the dedicated «Яндекс Музыка» tab: liked tracks first, search results after typing. */
data class YandexTabState(
    val likesLoading: Boolean = false,
    val likesLoaded: Boolean = false,
    val likes: List<OnlineTrack> = emptyList(),
    val likesError: String? = null,
    val query: String = "",
    val searching: Boolean = false,
    val searchResults: List<OnlineTrack> = emptyList(),
    val searchError: String? = null,
    val resolvingId: String? = null,
    val playError: String? = null,
    val kind: YandexSearchKind = YandexSearchKind.TRACKS,
    val artistResults: List<OnlineArtist> = emptyList(),
    val albumResults: List<OnlineAlbum> = emptyList(),
    val openedArtist: OnlineArtist? = null,
    val artistAlbums: List<OnlineAlbum> = emptyList(),
    val artistAlbumsLoading: Boolean = false,
    val artistAlbumsError: String? = null,
    val openedAlbum: OnlineAlbum? = null,
    val albumTracks: List<OnlineTrack> = emptyList(),
    val albumLoading: Boolean = false,
    val albumError: String? = null,
)

abstract class OnlineSource(val id: String, val title: String) {
    abstract fun isConfigured(): Boolean
    abstract fun setupHint(): String
    abstract suspend fun search(query: String): List<OnlineTrack>
    open suspend fun resolveStream(track: OnlineTrack): String =
        track.streamUrl ?: error("Источник не вернул ссылку на аудио")

    protected suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) error("HTTP $code")
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

    protected suspend fun postForm(
        url: String,
        form: List<Pair<String, String>>,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val body = form.joinToString("&") { (key, value) -> "${enc(key)}=${enc(value)}" }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val USER_AGENT = "PureMusicAndroid/0.1 (open-source music player)"
        fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}

class JamendoSource(private val clientId: () -> String) : OnlineSource("jamendo", "Jamendo") {
    override fun isConfigured(): Boolean = clientId().isNotBlank()
    override fun setupHint(): String = "Укажите Jamendo client_id в Настройках (devportal.jamendo.com)."

    override suspend fun search(query: String): List<OnlineTrack> {
        val key = clientId().trim()
        check(key.isNotEmpty()) { setupHint() }
        val url = "https://api.jamendo.com/v3.0/tracks/?client_id=${enc(key)}" +
            "&format=json&audioformat=mp32&audiodlformat=flac&imagesize=600" +
            "&search=${enc(query.trim())}&limit=15&type=single%20albumtrack&order=relevance"
        return parse(getText(url))
    }

    companion object {
        fun parse(json: String): List<OnlineTrack> {
            val root = JSONObject(json)
            val headers = root.optJSONObject("headers")
            if (headers?.optString("status") != "success") {
                if (headers?.optInt("code") == 5) error("Jamendo: ключ client_id не подошёл")
                error("Jamendo: ${headers?.optString("error_message").orEmpty().ifBlank { "ошибка API" }}")
            }
            val results = root.optJSONArray("results") ?: return emptyList()
            return buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val name = item.optString("name")
                    if (id.isBlank() || name.isBlank()) continue
                    add(
                        OnlineTrack(
                            id = id,
                            title = name,
                            artist = item.optString("artist_name").ifBlank { "Неизвестный исполнитель" },
                            album = item.optString("album_name"),
                            durationMs = item.optLong("duration", 0L) * 1000L,
                            streamUrl = item.optString("audio").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }
    }
}

class SoundCloudSource(private val clientId: () -> String) : OnlineSource("soundcloud", "SoundCloud") {
    override fun isConfigured(): Boolean = clientId().isNotBlank()
    override fun setupHint(): String =
        "Укажите client_id собственного приложения SoundCloud в Настройках. Приложение не извлекает веб-ключи автоматически."

    override suspend fun search(query: String): List<OnlineTrack> {
        val key = clientId().trim()
        check(key.isNotEmpty()) { setupHint() }
        val url = "https://api-v2.soundcloud.com/search/tracks?q=${enc(query.trim())}&limit=20&client_id=${enc(key)}"
        return parseSearch(getText(url))
    }

    override suspend fun resolveStream(track: OnlineTrack): String {
        val key = clientId().trim()
        check(key.isNotEmpty()) { setupHint() }
        val trackJson = getText("https://api-v2.soundcloud.com/tracks/${enc(track.id)}?client_id=${enc(key)}")
        val (transcodingUrl, authorization) = streamingTranscoding(trackJson)
            ?: error("SoundCloud не отдал незашифрованный поток для этого трека")
        val separator = if (transcodingUrl.contains("?")) "&" else "?"
        val resolveUrl = "$transcodingUrl${separator}client_id=${enc(key)}" +
            (authorization?.let { "&track_authorization=${enc(it)}" } ?: "")
        val resolved = getText(resolveUrl)
        val stream = JSONObject(resolved).optString("url")
        if (stream.isBlank()) error("SoundCloud не вернул ссылку на поток")
        return stream
    }

    companion object {
        fun parseSearch(json: String): List<OnlineTrack> {
            val root = JSONObject(json)
            val collection = root.optJSONArray("collection") ?: return emptyList()
            return buildList {
                for (i in 0 until collection.length()) {
                    val item = collection.optJSONObject(i) ?: continue
                    if (item.optString("kind") != "track") continue
                    val policy = item.optString("policy").uppercase()
                    if (policy == "BLOCK" || policy == "SNIP") continue
                    val id = item.opt("id")?.toString().orEmpty()
                    val title = item.optString("title")
                    if (id.isBlank() || title.isBlank()) continue
                    add(
                        OnlineTrack(
                            id = id,
                            title = title,
                            artist = item.optJSONObject("user")?.optString("username").orEmpty().ifBlank { "SoundCloud" },
                            durationMs = item.optLong("full_duration", item.optLong("duration", 0L)),
                        ),
                    )
                }
            }
        }

        /** Picks an unencrypted full progressive MP3 if possible, otherwise HLS AAC/MP3. */
        fun streamingTranscoding(trackJson: String): Pair<String, String?>? {
            val root = JSONObject(trackJson)
            val auth = root.optString("track_authorization").takeIf { it.isNotBlank() }
            val transcodings = root.optJSONObject("media")?.optJSONArray("transcodings") ?: return null
            data class Candidate(val url: String, val rank: Int)
            val candidates = buildList {
                for (i in 0 until transcodings.length()) {
                    val item = transcodings.optJSONObject(i) ?: continue
                    if (item.optBoolean("snipped", false)) continue
                    val url = item.optString("url")
                    if (url.isBlank() || url.contains("/preview/")) continue
                    val preset = item.optString("preset").lowercase()
                    if (preset.startsWith("abr")) continue
                    val format = item.optJSONObject("format") ?: continue
                    val protocol = format.optString("protocol").lowercase()
                    val mime = format.optString("mime_type").lowercase()
                    if (listOf("cbcs", "cenc", "encrypted", "drm").any { mime.contains(it) }) continue
                    val rank = when {
                        protocol == "progressive" && mime.startsWith("audio/mpeg") -> 0
                        protocol == "hls" && mime.startsWith("audio/mp4") && !mime.contains("mpegurl") -> 1
                        protocol == "hls" && mime.startsWith("audio/mpeg") && !mime.contains("mpegurl") -> 2
                        else -> null
                    } ?: continue
                    add(Candidate(url, rank))
                }
            }
            return candidates.minByOrNull { it.rank }?.let { it.url to auth }
        }
    }
}

class YandexMusicSource(private val token: () -> String) : OnlineSource("yandex", "Яндекс Музыка") {
    override fun isConfigured(): Boolean = token().isNotBlank()
    override fun setupHint(): String =
        "Укажите OAuth-токен Яндекс Музыки в Настройках. Для полного воспроизведения нужен токен и подписка Плюс; без неё API отдаёт только 30-секундные отрывки."

    private fun authHeaders(oauth: String): Map<String, String> =
        if (oauth.isBlank()) CLIENT_HEADERS else CLIENT_HEADERS + ("Authorization" to "OAuth $oauth")

    override suspend fun search(query: String): List<OnlineTrack> {
        val url = "https://api.music.yandex.net/search?text=${enc(query.trim())}&type=track&page=0&nocorrect=false"
        return parseSearch(getText(url, authHeaders(token().trim())))
    }

    suspend fun searchArtists(query: String): List<OnlineArtist> {
        val url = "https://api.music.yandex.net/search?text=${enc(query.trim())}&type=artist&page=0&nocorrect=false"
        return parseArtists(getText(url, authHeaders(token().trim())))
    }

    suspend fun searchAlbums(query: String): List<OnlineAlbum> {
        val url = "https://api.music.yandex.net/search?text=${enc(query.trim())}&type=album&page=0&nocorrect=false"
        return parseAlbums(getText(url, authHeaders(token().trim())))
    }

    suspend fun artistAlbums(artistId: String): List<OnlineAlbum> {
        val url = "https://api.music.yandex.net/artists/${enc(artistId)}/direct-albums"
        return parseArtistAlbums(getText(url, authHeaders(token().trim())))
    }

    suspend fun albumTracks(albumId: String): List<OnlineTrack> {
        val url = "https://api.music.yandex.net/albums/${enc(albumId)}/with-tracks"
        return parseAlbumTracks(getText(url, authHeaders(token().trim())))
    }

    /** «Мне нравится»: account/status -> uid, likes/tracks -> refs, tracks -> cards. */
    suspend fun likedTracks(limit: Int = 100): List<OnlineTrack> {
        val oauth = token().trim()
        check(oauth.isNotEmpty()) { setupHint() }
        val headers = authHeaders(oauth)
        val statusJson = runCatching { getText("https://api.music.yandex.net/account/status", headers) }
            .getOrElse { error ->
                val message = error.message.orEmpty()
                throw IllegalStateException(
                    if (message == "HTTP 401" || message == "HTTP 403") "токен не принят Яндекс Музыкой" else message.ifBlank { "ошибка сети" },
                )
            }
        val uid = parseAccountUid(statusJson) ?: error("токен не принят Яндекс Музыкой")
        val likesJson = getText("https://api.music.yandex.net/users/${enc(uid)}/likes/tracks", headers)
        val refs = parseLikedRefs(likesJson).take(limit)
        if (refs.isEmpty()) return emptyList()
        val tracks = mutableListOf<OnlineTrack>()
        for (batch in refs.chunked(TRACK_BATCH)) {
            val form = batch.flatMap { ref -> listOf("track-ids" to ref.requestId) } + ("with-positions" to "true")
            tracks += parseTrackList(postForm("https://api.music.yandex.net/tracks", form, headers))
        }
        return tracks
    }

    override suspend fun resolveStream(track: OnlineTrack): String {
        val oauth = token().trim()
        check(oauth.isNotEmpty()) { setupHint() }
        val headers = CLIENT_HEADERS + ("Authorization" to "OAuth $oauth")
        val infoJson = getText("https://api.music.yandex.net/tracks/${enc(track.id)}/download-info", headers)
        val info = parseDownloadInfo(infoJson) ?: error("Яндекс Музыка не вернула варианты файла")
        val xml = getText(info.second, headers)
        val location = parseXmlLocation(xml) ?: error("Яндекс Музыка вернула непонятный адрес файла")
        return directUrl(location) ?: error("Яндекс Музыка вернула адрес не на своём домене")
    }

    data class DownloadInfo(val kbps: Int, val url: String)
    data class Location(val host: String, val path: String, val ts: String, val s: String)
    data class LikedRef(val id: String, val albumId: String, val addedAt: String?) {
        val requestId: String get() = if (albumId.isBlank()) id else "$id:$albumId"
    }

    companion object {
        private const val TRACK_BATCH = 100
        private val CLIENT_HEADERS = mapOf(
            "X-Yandex-Music-Client" to "YandexMusicAndroid/24023621",
            "Accept-Language" to "ru",
        )
        private const val SIGN_SALT = "XGRlBW9FXlekgbPrRHuSiA"

        fun parseSearch(json: String): List<OnlineTrack> {
            val root = JSONObject(json)
            val result = root.optJSONObject("result")?.optJSONObject("tracks")?.optJSONArray("results")
                ?: return emptyList()
            return buildList {
                for (i in 0 until result.length()) {
                    trackFrom(result.optJSONObject(i))?.let { add(it) }
                }
            }
        }

        fun parseAccountUid(json: String): String? =
            JSONObject(json).optJSONObject("result")?.optJSONObject("account")?.opt("uid")?.toString()
                ?.takeIf { it.isNotBlank() && it != "null" }

        fun parseLikedRefs(json: String): List<LikedRef> {
            val tracks = JSONObject(json).optJSONObject("result")?.optJSONObject("library")?.optJSONArray("tracks")
                ?: return emptyList()
            val refs = buildList {
                for (i in 0 until tracks.length()) {
                    val item = tracks.optJSONObject(i) ?: continue
                    val id = item.opt("id")?.toString().orEmpty()
                    if (id.isBlank() || id == "null") continue
                    add(
                        LikedRef(
                            id = id,
                            albumId = item.opt("albumId")?.toString()?.takeIf { it != "null" }.orEmpty(),
                            addedAt = item.optString("timestamp").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
            // Fresh likes first; entries without a timestamp keep the server order at the end.
            return refs.sortedWith(compareByDescending { it.addedAt ?: "" })
        }

        fun parseTrackList(json: String): List<OnlineTrack> {
            val result = JSONObject(json).optJSONArray("result") ?: return emptyList()
            return buildList {
                for (i in 0 until result.length()) {
                    trackFrom(result.optJSONObject(i))?.let { add(it) }
                }
            }
        }

        private fun trackFrom(item: JSONObject?): OnlineTrack? {
            item ?: return null
            if (item.has("available") && !item.optBoolean("available", true)) return null
            val id = item.opt("id")?.toString().orEmpty()
            val title = item.optString("title")
            if (id.isBlank() || title.isBlank()) return null
            val artists = item.optJSONArray("artists")
            val artist = buildList {
                if (artists != null) for (j in 0 until artists.length()) {
                    artists.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }.joinToString(", ").ifBlank { "Неизвестный исполнитель" }
            val album = item.optJSONArray("albums")?.optJSONObject(0)?.optString("title").orEmpty()
            return OnlineTrack(id, title, artist, album, item.optLong("durationMs", 0L))
        }

        fun parseArtists(json: String): List<OnlineArtist> {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
            val results = root.optJSONObject("result")?.optJSONObject("artists")?.optJSONArray("results")
                ?: return emptyList()
            return buildList {
                for (i in 0 until results.length()) {
                    val raw = results.optJSONObject(i) ?: continue
                    val item = raw.optJSONObject("artist") ?: raw
                    val id = item.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val name = item.optString("name").trim().takeIf { it.isNotEmpty() } ?: continue
                    val albums = (raw.optJSONObject("counts") ?: item.optJSONObject("counts"))?.optInt("directAlbums", 0) ?: 0
                    add(OnlineArtist(id = id, name = name, albumCount = albums))
                }
            }
        }

        fun parseAlbums(json: String): List<OnlineAlbum> {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
            val results = root.optJSONObject("result")?.optJSONObject("albums")?.optJSONArray("results")
                ?: return emptyList()
            return albumsFromArray(results)
        }

        fun parseArtistAlbums(json: String): List<OnlineAlbum> {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
            val result = root.opt("result") ?: return emptyList()
            val array = when (result) {
                is JSONArray -> result
                is JSONObject -> result.optJSONArray("albums")
                else -> null
            } ?: return emptyList()
            return albumsFromArray(array)
        }

        private fun albumsFromArray(array: JSONArray): List<OnlineAlbum> = buildList {
            for (i in 0 until array.length()) {
                albumFrom(array.optJSONObject(i))?.let { add(it) }
            }
        }

        private fun albumFrom(obj: JSONObject?): OnlineAlbum? {
            obj ?: return null
            val id = obj.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
            val title = obj.optString("title").trim().takeIf { it.isNotEmpty() } ?: return null
            val artists = obj.optJSONArray("artists")
            val artist = buildList {
                if (artists != null) for (i in 0 until artists.length()) {
                    artists.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                }
            }.joinToString(", ")
            val year = obj.optInt("year", 0).takeIf { it > 0 }
            val trackCount = obj.optInt("trackCount", obj.optInt("track_count", 0))
            val version = obj.optString("version").trim().takeIf { it.isNotEmpty() && it != "null" }
            return OnlineAlbum(id = id, title = title, artist = artist, year = year, trackCount = trackCount, version = version)
        }

        /** Треки альбома из `albums/{id}/with-tracks`: result.volumes — массивы треков по дискам. */
        fun parseAlbumTracks(json: String): List<OnlineTrack> {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
            val result = root.optJSONObject("result") ?: return emptyList()
            val albumTitle = result.optString("title").trim()
            val albumArtist = buildList {
                val artists = result.optJSONArray("artists")
                if (artists != null) for (i in 0 until artists.length()) {
                    artists.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                }
            }.joinToString(", ")
            val volumes = result.optJSONArray("volumes") ?: return emptyList()
            val out = ArrayList<OnlineTrack>()
            for (v in 0 until volumes.length()) {
                val volume = volumes.optJSONArray(v) ?: continue
                for (i in 0 until volume.length()) {
                    val item = volume.optJSONObject(i) ?: continue
                    if (item.has("available") && !item.optBoolean("available", true)) continue
                    val id = item.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val title = item.optString("title").trim().takeIf { it.isNotEmpty() } ?: continue
                    val artists = item.optJSONArray("artists")
                    val artist = buildList {
                        if (artists != null) for (j in 0 until artists.length()) {
                            artists.optJSONObject(j)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                    }.joinToString(", ").ifBlank { albumArtist.ifBlank { "Неизвестный исполнитель" } }
                    out += OnlineTrack(
                        id = id,
                        title = title,
                        artist = artist,
                        album = albumTitle,
                        durationMs = item.optLong("durationMs", 0L),
                    )
                }
            }
            return out
        }

        fun parseDownloadInfo(json: String): Pair<Int, String>? {
            val result = JSONObject(json).optJSONArray("result") ?: return null
            val options = buildList {
                for (i in 0 until result.length()) {
                    val item = result.optJSONObject(i) ?: continue
                    if (item.optString("codec").lowercase() != "mp3") continue
                    if (item.optBoolean("preview", false)) continue
                    val url = item.optString("downloadInfoUrl")
                    if (url.isNotBlank()) add(item.optInt("bitrateInKbps", 0) to url)
                }
            }
            if (options.isEmpty()) error("Яндекс Музыка: полный трек требует подписки Плюс (доступны только отрывки)")
            return options.maxByOrNull { it.first }
        }

        fun parseXmlLocation(xml: String): Location? {
            fun tag(name: String): String? {
                val open = "<$name>"
                val close = "</$name>"
                val start = xml.indexOf(open).takeIf { it >= 0 } ?: return null
                val end = xml.indexOf(close, start + open.length).takeIf { it >= 0 } ?: return null
                return xml.substring(start + open.length, end).trim().takeIf { it.isNotEmpty() }
            }
            val host = tag("host") ?: return null
            val path = tag("path")?.takeIf { it.startsWith("/") } ?: return null
            val ts = tag("ts") ?: return null
            val s = tag("s") ?: return null
            return Location(host, path, ts, s)
        }

        fun directUrl(location: Location): String? {
            val host = location.host.lowercase()
            if (!(host == "yandex.net" || host.endsWith(".yandex.net") || host == "yandex.ru" || host.endsWith(".yandex.ru"))) return null
            val unsigned = SIGN_SALT + location.path.drop(1) + location.s
            val sign = MessageDigest.getInstance("MD5").digest(unsigned.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return "https://${location.host}/get-mp3/$sign/${location.ts}${location.path}"
        }
    }
}
