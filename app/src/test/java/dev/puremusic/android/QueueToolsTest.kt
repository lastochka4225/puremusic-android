package dev.puremusic.android

import dev.puremusic.android.domain.localQueueUris
import dev.puremusic.android.playback.QueueItem
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueToolsTest {
    @Test
    fun `savable queue uris keep local order and skip remote and duplicates`() {
        val queue = listOf(
            QueueItem(mediaId = "content://media/1", uri = "content://media/1", title = "One", artist = "A"),
            QueueItem(mediaId = "https://remote/x.mp3", uri = "https://remote/x.mp3", title = "Remote", artist = "B"),
            QueueItem(mediaId = "content://media/2", uri = "", title = "Two", artist = "C"),
            QueueItem(mediaId = "content://media/1", uri = "content://media/1", title = "One again", artist = "A"),
            QueueItem(mediaId = "content://missing", uri = "content://missing", title = "Missing", artist = "D"),
        )
        val local = setOf("content://media/1", "content://media/2")
        assertEquals(listOf("content://media/1", "content://media/2"), localQueueUris(queue, local))
    }

    @Test
    fun `empty queue and no local matches produce empty list`() {
        assertEquals(emptyList<String>(), localQueueUris(emptyList(), setOf("a")))
        val remote = listOf(QueueItem("https://x", "https://x", "T", "A"))
        assertEquals(emptyList<String>(), localQueueUris(remote, emptySet()))
    }
}
