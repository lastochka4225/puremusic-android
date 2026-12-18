package dev.puremusic.android.domain

import kotlin.math.abs

/** Минимальные данные трека для проверки дубликатов. */
data class LibraryTrackRef(
    val uri: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
)

/**
 * Поиск дубликатов: повторный импорт того же файла (по uri) или той же песни
 * (название + исполнитель + близкая длительность), чтобы не плодить копии
 * и не скачивать уже имеющийся трек.
 */
object TrackDedupe {
    private val punctuation = Regex("[\\p{P}]+")
    private val spaces = Regex("\\s+")
    private val unknownArtists = setOf("", "неизвестный исполнитель", "unknown", "unknown artist")

    fun normalize(value: String): String =
        spaces.replace(punctuation.replace(value.lowercase().replace('ё', 'е'), " "), " ").trim()

    private fun artistKey(artist: String): String {
        val key = normalize(artist)
        return if (key in unknownArtists) "" else key
    }

    fun sameSong(
        aTitle: String,
        aArtist: String,
        aDurationMs: Long,
        bTitle: String,
        bArtist: String,
        bDurationMs: Long,
        toleranceMs: Long = 2_000L,
    ): Boolean {
        val titleA = normalize(aTitle)
        if (titleA.isEmpty() || titleA != normalize(bTitle)) return false
        val artistA = artistKey(aArtist)
        val artistB = artistKey(bArtist)
        if (artistA.isNotEmpty() && artistB.isNotEmpty() && artistA != artistB) return false
        if (aDurationMs > 0 && bDurationMs > 0 && abs(aDurationMs - bDurationMs) > toleranceMs) return false
        return true
    }

    fun findDuplicate(
        title: String,
        artist: String,
        durationMs: Long,
        existing: List<LibraryTrackRef>,
        uri: String? = null,
        toleranceMs: Long = 2_000L,
    ): LibraryTrackRef? {
        if (uri != null) {
            existing.firstOrNull { it.uri == uri }?.let { return it }
        }
        if (normalize(title).isEmpty()) return null
        return existing.firstOrNull { sameSong(title, artist, durationMs, it.title, it.artist, it.durationMs, toleranceMs) }
    }
}
