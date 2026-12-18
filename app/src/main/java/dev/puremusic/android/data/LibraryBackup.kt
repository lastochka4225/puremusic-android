package dev.puremusic.android.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Backup format for metadata, favorites, play counts and playlists.
 * Audio files themselves stay on the device; SAF URI grants are device-specific.
 */
object LibraryBackup {
    private const val FORMAT_VERSION = 1

    fun encode(
        tracks: List<TrackEntity>,
        playlists: List<PlaylistEntity>,
        playlistTracks: List<PlaylistTrackEntity>,
    ): String {
        val root = JSONObject()
        root.put("version", FORMAT_VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        val tracksJson = JSONArray()
        tracks.forEach { track ->
            tracksJson.put(
                JSONObject()
                    .put("uri", track.uri)
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("album", track.album)
                    .put("addedAt", track.addedAt)
                    .put("liked", track.liked)
                    .put("playCount", track.playCount)
                    .put("durationMs", track.durationMs)
                    .put("sizeBytes", track.sizeBytes)
                    .put("mime", track.mime ?: JSONObject.NULL)
                    .put("filename", track.filename)
                    .put("artworkPath", track.artworkPath ?: JSONObject.NULL)
                    .put("isPodcast", track.isPodcast),
            )
        }
        root.put("tracks", tracksJson)
        val playlistsJson = JSONArray()
        val grouped = playlistTracks.groupBy { it.playlistId }
        playlists.forEach { playlist ->
            val uris = JSONArray()
            grouped[playlist.id].orEmpty().sortedBy { it.position }.forEach { uris.put(it.uri) }
            playlistsJson.put(
                JSONObject()
                    .put("name", playlist.name)
                    .put("createdAt", playlist.createdAt)
                    .put("tracks", uris),
            )
        }
        root.put("playlists", playlistsJson)
        return root.toString()
    }

    data class Decoded(
        val tracks: List<TrackEntity>,
        val playlists: List<Pair<PlaylistEntity, List<String>>>,
    )

    fun decode(json: String): Decoded {
        val root = JSONObject(json)
        val tracksJson = root.optJSONArray("tracks") ?: JSONArray()
        val tracks = buildList {
            for (i in 0 until tracksJson.length()) {
                val item = tracksJson.optJSONObject(i) ?: continue
                val uri = item.optString("uri")
                if (uri.isBlank()) continue
                add(
                    TrackEntity(
                        uri = uri,
                        title = item.optString("title").ifBlank { "Без названия" },
                        artist = item.optString("artist").ifBlank { "Неизвестный исполнитель" },
                        album = item.optString("album").ifBlank { "Локальная библиотека" },
                        addedAt = item.optLong("addedAt", System.currentTimeMillis()),
                        liked = item.optBoolean("liked", false),
                        playCount = item.optInt("playCount", 0),
                        durationMs = item.optLong("durationMs", 0),
                        sizeBytes = item.optLong("sizeBytes", 0),
                        mime = item.optString("mime").takeIf { it.isNotBlank() && it != "null" },
                        filename = item.optString("filename"),
                        artworkPath = item.optString("artworkPath").takeIf { it.isNotBlank() && it != "null" },
                        isPodcast = item.optBoolean("isPodcast", false),
                    ),
                )
            }
        }
        val playlistsJson = root.optJSONArray("playlists") ?: JSONArray()
        val playlists = buildList {
            for (i in 0 until playlistsJson.length()) {
                val item = playlistsJson.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                if (name.isBlank()) continue
                val tracksArray = item.optJSONArray("tracks") ?: JSONArray()
                val uris = buildList {
                    for (j in 0 until tracksArray.length()) {
                        val uri = tracksArray.optString(j)
                        if (uri.isNotBlank()) add(uri)
                    }
                }
                add(PlaylistEntity(name = name, createdAt = item.optLong("createdAt", System.currentTimeMillis())) to uris)
            }
        }
        return Decoded(tracks, playlists)
    }
}
