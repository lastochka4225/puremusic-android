package dev.puremusic.android.domain

import dev.puremusic.android.data.TrackEntity

data class TrackGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<TrackEntity>,
)

private const val UNKNOWN_ALBUM = "Локальная библиотека"
private const val UNKNOWN_ARTIST = "Неизвестный исполнитель"

fun albumGroups(tracks: List<TrackEntity>): List<TrackGroup> =
    tracks.groupBy { track ->
        val album = track.album.ifBlank { UNKNOWN_ALBUM }.trim()
        val artist = track.artist.ifBlank { UNKNOWN_ARTIST }.trim()
        "${album.lowercase()}\u0000${artist.lowercase()}"
    }.map { (key, items) ->
        val first = items.first()
        val album = first.album.ifBlank { UNKNOWN_ALBUM }.trim()
        val artist = first.artist.ifBlank { UNKNOWN_ARTIST }.trim()
        TrackGroup(
            key = key,
            title = album,
            subtitle = "$artist · ${items.size}",
            tracks = items.sortedBy { it.title.lowercase() },
        )
    }.sortedWith(compareBy({ it.title.lowercase() }, { it.subtitle.lowercase() }))

fun artistGroups(tracks: List<TrackEntity>): List<TrackGroup> =
    tracks.groupBy { track -> track.artist.ifBlank { UNKNOWN_ARTIST }.trim().lowercase() }
        .map { (key, items) ->
            val artist = items.first().artist.ifBlank { UNKNOWN_ARTIST }.trim()
            TrackGroup(
                key = key,
                title = artist,
                subtitle = "${items.size} ${pluralTracks(items.size)}",
                tracks = items.sortedWith(compareByDescending<TrackEntity> { it.liked }.thenBy { it.title.lowercase() }),
            )
        }.sortedBy { it.title.lowercase() }

private fun pluralTracks(count: Int): String {
    val mod10 = count % 10
    val mod100 = count % 100
    return when {
        mod10 == 1 && mod100 != 11 -> "трек"
        mod10 in 2..4 && mod100 !in 12..14 -> "трека"
        else -> "треков"
    }
}
