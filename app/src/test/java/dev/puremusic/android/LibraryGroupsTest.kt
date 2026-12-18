package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.albumGroups
import dev.puremusic.android.domain.artistGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryGroupsTest {
    private val tracks = listOf(
        TrackEntity("1", "Creep", "Radiohead", album = "Pablo Honey"),
        TrackEntity("2", "No Surprises", "Radiohead", album = "OK Computer"),
        TrackEntity("3", "Звезда", "Кино", album = "Звезда по имени Солнце"),
        TrackEntity("4", "Группа крови", "Кино", album = "Группа крови"),
        TrackEntity("5", "Локальный трек", "", album = ""),
        TrackEntity("6", "Дубль", "radiohead", album = "ok computer"),
    )

    @Test
    fun `albums group case-insensitively and fall back for unknown metadata`() {
        val albums = albumGroups(tracks)
        val okComputer = albums.filter { it.title.equals("OK Computer", ignoreCase = true) }
        assertEquals(1, okComputer.size)
        assertEquals(2, okComputer.first().tracks.size)
        assertTrue(albums.any { it.title == "Локальная библиотека" && it.subtitle.startsWith("Неизвестный исполнитель") })
        assertTrue(albums.zipWithNext().all { (a, b) -> a.title.lowercase() <= b.title.lowercase() })
    }

    @Test
    fun `artists group case-insensitively with playlist-style counts`() {
        val artists = artistGroups(tracks)
        val radiohead = artists.first { it.key == "radiohead" }
        assertEquals(3, radiohead.tracks.size)
        assertEquals("Radiohead", radiohead.title)
        assertTrue(radiohead.subtitle.endsWith("3 трека"))
        val kino = artists.first { it.title == "Кино" }
        assertEquals("2 трека", kino.subtitle)
        assertTrue(artists.first { it.title == "Кино" }.tracks.size == 2)
    }
}
