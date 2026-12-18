package dev.puremusic.android

import dev.puremusic.android.data.AudioFileDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloaderHelpersTest {
    @Test
    fun `download extension comes from path and falls back to mp3`() {
        assertEquals("mp3", AudioFileDownloader.extensionFrom("https://archive.org/download/id/track.mp3?x=1"))
        assertEquals("flac", AudioFileDownloader.extensionFrom("https://example.com/audio/file.FLAC"))
        assertEquals("opus", AudioFileDownloader.extensionFrom("https://example.com/file.opus"))
        assertEquals("mp3", AudioFileDownloader.extensionFrom("https://example.com/stream"))
    }

    @Test
    fun `file names are sanitized and bounded`() {
        assertEquals("Linkin_Park_-_Faint", AudioFileDownloader.safeFileName("Linkin Park - Faint"))
        assertEquals("Кино_-_Звезда", AudioFileDownloader.safeFileName("Кино - Звезда"))
        assertEquals("track", AudioFileDownloader.safeFileName("   ///   "))
        assertEquals(60, AudioFileDownloader.safeFileName("a".repeat(100)).length)
    }

    @Test
    fun `export file name keeps supported extension or adds mp3`() {
        val flac = dev.puremusic.android.data.TrackEntity("content://x", "Title", filename = "zvezda.flac")
        assertEquals("zvezda.flac", dev.puremusic.android.data.TrackExporter.suggestedFileName(flac))
        val blank = dev.puremusic.android.data.TrackEntity("https://x/stream", "Faint!", filename = "")
        assertEquals("Faint.mp3", dev.puremusic.android.data.TrackExporter.suggestedFileName(blank))
    }

    @Test
    fun `share card file name is deterministic jpeg per track`() {
        val track = dev.puremusic.android.data.TrackEntity("content://media/42", "Faint", "Linkin Park")
        val name = dev.puremusic.android.data.ShareCardGenerator.fileNameFor(track)
        assertTrue(name.startsWith("track_"))
        assertTrue(name.endsWith(".jpg"))
        assertEquals(name, dev.puremusic.android.data.ShareCardGenerator.fileNameFor(track))
        org.junit.Assert.assertNotEquals(
            name,
            dev.puremusic.android.data.ShareCardGenerator.fileNameFor(track.copy(uri = "content://media/43")),
        )
    }
}
