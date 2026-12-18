package dev.puremusic.android

import dev.puremusic.android.data.QueuePersistence
import dev.puremusic.android.data.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueuePersistenceTest {
    @Test
    fun `queue round trip preserves metadata index and position`() {
        val tracks = listOf(
            TrackEntity(
                uri = "content://media/1",
                title = "Faint",
                artist = "Linkin Park",
                album = "Meteora",
                artworkPath = "/data/covers/a.img",
                isPodcast = true,
            ),
            TrackEntity(uri = "https://archive.org/download/id/track.mp3", title = "Remote", artist = "Artist"),
        )
        val json = QueuePersistence.encode(tracks, index = 1, positionMs = 42_000L)
        val decoded = QueuePersistence.decode(json)!!
        assertEquals(2, decoded.tracks.size)
        assertEquals("Faint", decoded.tracks[0].title)
        assertEquals("Meteora", decoded.tracks[0].album)
        assertEquals("/data/covers/a.img", decoded.tracks[0].artworkPath)
        assertEquals(true, decoded.tracks[0].isPodcast)
        assertEquals("https://archive.org/download/id/track.mp3", decoded.tracks[1].uri)
        assertEquals(1, decoded.index)
        assertEquals(42_000L, decoded.positionMs)
    }

    @Test
    fun `invalid queue json and empty queues decode to null`() {
        assertNull(QueuePersistence.decode(null))
        assertNull(QueuePersistence.decode(""))
        assertNull(QueuePersistence.decode("not json"))
        assertNull(QueuePersistence.decode("""{"tracks":[]}"""))
        val clamped = QueuePersistence.decode("""{"tracks":[{"uri":"content://x","title":"T"}],"index":99,"positionMs":-5}""")!!
        assertEquals(0, clamped.index)
        assertEquals(0L, clamped.positionMs)
    }
}
