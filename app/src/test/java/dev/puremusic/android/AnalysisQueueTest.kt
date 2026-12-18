package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.isAutoAnalyzable
import dev.puremusic.android.domain.nextUnanalyzedTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisQueueTest {
    @Test
    fun `auto analysis skips remote urls and already analysed tracks`() {
        val tracks = listOf(
            TrackEntity("https://archive.org/download/id/a.mp3", "Remote"),
            TrackEntity("content://media/1", "Local One"),
            TrackEntity("file:///data/user/0/app/files/downloads/b.mp3", "Local Two"),
            TrackEntity("content://media/2", "Local Three"),
        )
        assertFalse(isAutoAnalyzable(tracks[0]))
        assertTrue(isAutoAnalyzable(tracks[1]))
        assertTrue(isAutoAnalyzable(tracks[2]))
        assertEquals("Local One", nextUnanalyzedTrack(tracks, emptySet())?.title)
        assertEquals("Local Two", nextUnanalyzedTrack(tracks, setOf("content://media/1"))?.title)
        assertEquals(
            "Local Three",
            nextUnanalyzedTrack(tracks, setOf("content://media/1", "file:///data/user/0/app/files/downloads/b.mp3"))?.title,
        )
        assertNull(
            nextUnanalyzedTrack(
                tracks,
                setOf("content://media/1", "file:///data/user/0/app/files/downloads/b.mp3", "content://media/2"),
            ),
        )
    }
}
