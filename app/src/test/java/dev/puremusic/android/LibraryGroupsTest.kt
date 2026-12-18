package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.albumGroups
import dev.puremusic.android.domain.artistGroups
import dev.puremusic.android.domain.primaryArtist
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
    fun `featured artists do not split a downloaded album`() {
        val albumTracks = listOf(
            TrackEntity("a1", "Track 1", "MACAN, Jakone", album = "I AM 2"),
            TrackEntity("a2", "Track 2", "MACAN, Kiliana", album = "I AM 2"),
            TrackEntity("a3", "Track 3", "MACAN, Side Step", album = "I AM 2"),
            TrackEntity("a4", "Track 4", "MACAN", album = "I AM 2"),
            TrackEntity("a5", "Other", "MACAN, YASMI", album = "Другой альбом"),
            TrackEntity("a6", "X", "DAMN, MACAN", album = "I AM 2"),
        )
        val albums = albumGroups(albumTracks)
        val iAm2 = albums.filter { it.title == "I AM 2" }
        assertEquals(2, iAm2.size)
        val macan = iAm2.first { it.subtitle.startsWith("MACAN") }
        assertEquals(4, macan.tracks.size)
        assertEquals("MACAN · 4", macan.subtitle)
        assertTrue(iAm2.any { it.subtitle.startsWith("DAMN") && it.tracks.size == 1 })
    }

    @Test
    fun `primary artist is first credit`() {
        assertEquals("MACAN", primaryArtist("MACAN, Jakone"))
        assertEquals("Eminem", primaryArtist("Eminem feat. Dr. Dre"))
        assertEquals("Eminem", primaryArtist("Eminem ft. 50 Cent"))
        assertEquals("Eminem", primaryArtist("Eminem & Guest"))
        assertEquals("Неизвестный исполнитель", primaryArtist(""))
        assertEquals("Кино", primaryArtist("Кино"))
    }

    @Test
    fun `artists group by primary credit`() {
        val artists = artistGroups(
            listOf(
                TrackEntity("1", "A", "MACAN, Jakone", album = "I AM 2"),
                TrackEntity("2", "B", "MACAN, Side Step", album = "I AM 2"),
            ),
        )
        assertEquals(1, artists.size)
        assertEquals("MACAN", artists[0].title)
        assertEquals(2, artists[0].tracks.size)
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
