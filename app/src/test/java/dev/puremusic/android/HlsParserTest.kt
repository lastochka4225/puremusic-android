package dev.puremusic.android

import dev.puremusic.android.data.HlsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsParserTest {
    @Test
    fun `parses master playlist and picks bandwidth variants`() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.2"
            low/playlist.m3u8?token=a
            #EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="mp4a.40.2"
            https://cdn.example.com/high/playlist.m3u8?token=b
        """.trimIndent()
        val playlist = HlsParser.parse(text, "https://cdn.example.com/master/playlist.m3u8?token=root")
        assertTrue(playlist.isMaster)
        assertEquals(2, playlist.variants.size)
        assertEquals(128000, playlist.variants.first().bandwidth)
        assertEquals("https://cdn.example.com/high/playlist.m3u8?token=b", playlist.variants.first().url)
        assertEquals("https://cdn.example.com/master/low/playlist.m3u8?token=a", playlist.variants.last().url)
        assertNull(playlist.media)
    }

    @Test
    fun `parses media playlist with init segment and resolves relative urls`() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4.0,
            seg0.m4s
            #EXTINF:4.0,
            /abs/seg1.m4s?x=1
            #EXT-X-ENDLIST
        """.trimIndent()
        val playlist = HlsParser.parse(text, "https://cdn.example.com/stream/playlist.m3u8?token=abc")
        assertFalse(playlist.isMaster)
        val media = playlist.media!!
        assertEquals("https://cdn.example.com/stream/init.mp4", media.initSegment)
        assertEquals(
            listOf(
                "https://cdn.example.com/stream/seg0.m4s",
                "https://cdn.example.com/abs/seg1.m4s?x=1",
            ),
            media.segments,
        )
        assertFalse(media.encrypted)
        assertEquals("m4a", HlsParser.extensionFor(media))
    }

    @Test
    fun `detects encrypted hls and chooses extension by segments`() {
        val encrypted = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:2.0,
            seg0.ts
        """.trimIndent()
        val media = HlsParser.parse(encrypted, "https://x/playlist.m3u8").media!!
        assertTrue(media.encrypted)
        assertEquals("ts", HlsParser.extensionFor(media))
        val mp3 = HlsParser.parse("#EXTM3U\n#EXTINF:2,\npart1.mp3\n", "https://x/p.m3u8").media!!
        assertEquals("mp3", HlsParser.extensionFor(mp3))
        val clear = HlsParser.parse("#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:1,\na.ts\n", "https://x/p.m3u8").media!!
        assertFalse(clear.encrypted)
    }
}
