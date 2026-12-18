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

/**
 * Основной исполнитель: «MACAN, Jakone» → «MACAN», «Eminem feat. Dr. Dre» → «Eminem».
 * Нужен, чтобы альбом, скачанный из каталога, не распадался на группы по фитам
 * в названиях исполнителей.
 */
fun primaryArtist(artist: String): String {
    val trimmed = artist.trim()
    if (trimmed.isEmpty()) return UNKNOWN_ARTIST
    val lower = trimmed.lowercase()
    var cut = trimmed.length
    for (separator in listOf(",", ";", "&", " feat", " ft.", " ft ", " featuring", " / ", " x ")) {
        val index = lower.indexOf(separator)
        if (index > 0 && index < cut) cut = index
    }
    return trimmed.substring(0, cut).trim().ifEmpty { trimmed }
}

fun albumGroups(tracks: List<TrackEntity>): List<TrackGroup> =
    tracks.groupBy { track ->
        val album = track.album.ifBlank { UNKNOWN_ALBUM }.trim()
        // Для локальной библиотеки без альбома — как раньше по полному исполнителю,
        // для альбомов — по основному исполнителю, чтобы фиты не дробили альбом.
        val artist = if (album == UNKNOWN_ALBUM) {
            track.artist.ifBlank { UNKNOWN_ARTIST }.trim()
        } else {
            primaryArtist(track.artist)
        }
        "${album.lowercase()}\u0000${artist.lowercase()}"
    }.map { (key, items) ->
        val first = items.first()
        val album = first.album.ifBlank { UNKNOWN_ALBUM }.trim()
        val artist = if (album == UNKNOWN_ALBUM) {
            first.artist.ifBlank { UNKNOWN_ARTIST }.trim()
        } else {
            primaryArtist(first.artist)
        }
        TrackGroup(
            key = key,
            title = album,
            subtitle = "$artist · ${items.size}",
            tracks = items.sortedBy { it.title.lowercase() },
        )
    }.sortedWith(compareBy({ it.title.lowercase() }, { it.subtitle.lowercase() }))

fun artistGroups(tracks: List<TrackEntity>): List<TrackGroup> =
    tracks.groupBy { track -> primaryArtist(track.artist).lowercase() }
        .map { (key, items) ->
            val artist = primaryArtist(items.first().artist)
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
