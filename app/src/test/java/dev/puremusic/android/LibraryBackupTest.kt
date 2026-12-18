package dev.puremusic.android

import dev.puremusic.android.data.LibraryBackup
import dev.puremusic.android.data.PlaylistEntity
import dev.puremusic.android.data.PlaylistTrackEntity
import dev.puremusic.android.data.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBackupTest {
    @Test
    fun `backup round trip preserves tracks favorites and playlists`() {
        val tracks = listOf(
            TrackEntity(
                uri = "content://media/1",
                title = "Звезда по имени Солнце",
                artist = "Кино",
                album = "1989",
                addedAt = 1234L,
                liked = true,
                playCount = 7,
                durationMs = 345_000L,
                sizeBytes = 9_000_000L,
                mime = "audio/mpeg",
                filename = "zvezda.mp3",
                artworkPath = "/data/covers/a.img",
                isPodcast = true,
            ),
            TrackEntity(uri = "content://media/2", title = "Creep", artist = "Radiohead"),
        )
        val playlists = listOf(PlaylistEntity(id = 5, name = "Дорога", createdAt = 42L))
        val playlistTracks = listOf(
            PlaylistTrackEntity(playlistId = 5, uri = "content://media/2", position = 0),
            PlaylistTrackEntity(playlistId = 5, uri = "content://media/1", position = 1),
        )

        val json = LibraryBackup.encode(tracks, playlists, playlistTracks)
        val decoded = LibraryBackup.decode(json)

        assertEquals(tracks, decoded.tracks)
        assertEquals(1, decoded.playlists.size)
        assertEquals("Дорога", decoded.playlists.first().first.name)
        assertEquals(listOf("content://media/2", "content://media/1"), decoded.playlists.first().second)
    }

    @Test
    fun `decode ignores entries without a uri and supports missing optional fields`() {
        val decoded = LibraryBackup.decode(
            """{"version":1,"tracks":[{"uri":"content://x","title":"T"},{"title":"no uri"}],"playlists":[{"name":"P","tracks":["content://x",""]}]}""",
        )
        assertEquals(1, decoded.tracks.size)
        assertEquals("Неизвестный исполнитель", decoded.tracks.first().artist)
        assertNull(decoded.tracks.first().artworkPath)
        assertTrue(decoded.tracks.first().mime == null)
        assertEquals(listOf("content://x"), decoded.playlists.first().second)
    }
}
