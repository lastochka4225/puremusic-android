package dev.puremusic.android.data

import org.json.JSONArray
import org.json.JSONObject

data class SavedQueue(
    val tracks: List<TrackEntity>,
    val index: Int,
    val positionMs: Long,
)

/** JSON codec for restoring the last playback queue after the app process is recreated. */
object QueuePersistence {
    fun encode(tracks: List<TrackEntity>, index: Int, positionMs: Long): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("index", index.coerceAtLeast(0))
        root.put("positionMs", positionMs.coerceAtLeast(0L))
        val array = JSONArray()
        tracks.forEach { track ->
            array.put(
                JSONObject()
                    .put("uri", track.uri)
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("album", track.album)
                    .put("artworkPath", track.artworkPath ?: JSONObject.NULL)
                    .put("isPodcast", track.isPodcast),
            )
        }
        root.put("tracks", array)
        return root.toString()
    }

    fun decode(json: String?): SavedQueue? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val array = root.optJSONArray("tracks") ?: return null
            val tracks = buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val uri = item.optString("uri")
                    if (uri.isBlank()) continue
                    add(
                        TrackEntity(
                            uri = uri,
                            title = item.optString("title").ifBlank { "Без названия" },
                            artist = item.optString("artist").ifBlank { "Неизвестный исполнитель" },
                            album = item.optString("album").ifBlank { "Локальная библиотека" },
                            artworkPath = item.optString("artworkPath").takeIf { it.isNotBlank() && it != "null" },
                            isPodcast = item.optBoolean("isPodcast", false),
                        ),
                    )
                }
            }
            if (tracks.isEmpty()) return null
            val index = root.optInt("index", 0).coerceIn(0, tracks.lastIndex)
            val position = root.optLong("positionMs", 0L).coerceAtLeast(0L)
            SavedQueue(tracks, index, position)
        }.getOrNull()
    }
}
