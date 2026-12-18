package dev.puremusic.android

import dev.puremusic.android.source.InternetArchiveSource
import dev.puremusic.android.source.LyricsResult
import dev.puremusic.android.source.LyricsSource
import dev.puremusic.android.source.YandexMusicSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceParsersTest {
    @Test
    fun `archive search parses arrays descriptions and empty items`() {
        val json = """
            {"response":{"docs":[
              {"identifier":"night-recordings","title":"Night Sessions","creator":["Кино","Radiohead"],"year":"1989","description":"<p>Live &amp; raw</p>","licenseurl":"https://creativecommons.org/licenses/by/4.0/"},
              {"identifier":"","title":"skip"},
              {"identifier":"plain","title":"Plain"}
            ]}}
        """.trimIndent()
        val items = InternetArchiveSource.parseSearchResponse(json)
        assertEquals(2, items.size)
        assertEquals("Night Sessions", items[0].title)
        assertEquals("Кино, Radiohead", items[0].creator)
        assertEquals("Live &amp; raw", items[0].description)
        assertEquals("https://creativecommons.org/licenses/by/4.0/", items[0].licenseUrl)
        assertEquals("Plain", items[1].title)
        assertEquals("Неизвестный автор", items[1].creator)
    }

    @Test
    fun `archive metadata prefers mp3 derivatives and builds encoded download urls`() {
        val json = """
            {"metadata":{"title":"Test Album","creator":"Artist"},
             "files":[
               {"name":"cover.jpg","format":"JPEG"},
               {"name":"track1.flac","format":"Flac","title":"Track One","length":"3:07","track":"1","size":"30000000"},
               {"name":"track1.mp3","format":"MP3","title":"Track One","length":"187.4","track":"1","size":"5000000"},
               {"name":"track2.flac","format":"Flac","title":"Track Two","length":"0:02:00","track":"2"},
               {"name":"track2.mp3","format":"VBR MP3","title":"Track Two","length":"120","track":"2"},
               {"name":"track1.mp3.spectrogram","format":"Spectrogram"}
             ]}
        """.trimIndent()
        val tracks = InternetArchiveSource.parseMetadata("item id", json)
        assertEquals(2, tracks.size)
        assertTrue(tracks.all { it.format.contains("mp3") })
        assertEquals("Track One", tracks[0].title)
        assertEquals(187_400L, tracks[0].durationMs)
        assertEquals(120_000L, tracks[1].durationMs)
        assertEquals("Test Album", tracks[0].album)
        assertEquals("Artist", tracks[0].artist)
        assertEquals(
            "https://archive.org/download/item%20id/track1.mp3",
            tracks[0].url,
        )
    }

    @Test
    fun `length and audio detection handle archive variants`() {
        assertEquals(0L, InternetArchiveSource.parseLengthMs(""))
        assertEquals(59_000L, InternetArchiveSource.parseLengthMs("59"))
        assertEquals(2_125_000L, InternetArchiveSource.parseLengthMs("35:25"))
        assertEquals(3_661_000L, InternetArchiveSource.parseLengthMs("1:01:01"))
        assertTrue(InternetArchiveSource.isAudioFile("a/b_track.ogg", "Ogg Vorbis"))
        assertFalse(InternetArchiveSource.isAudioFile("thumb.jpg", "JPEG"))
        assertFalse(InternetArchiveSource.isAudioFile("track.spectrogram", "Spectrogram"))
        assertEquals("My Song", InternetArchiveSource.titleFromFilename("folder/My_Song.mp3"))
        assertEquals(
            "https://archive.org/download/id/My%20Song.mp3",
            InternetArchiveSource.downloadUrl("https://archive.org/download", "id", "My Song.mp3"),
        )
        assertEquals(
            "https://archive.org/serve/id/My%20Song.mp3",
            InternetArchiveSource.serveFallbackUrl("https://archive.org/download/id/My%20Song.mp3"),
        )
        assertNull(InternetArchiveSource.serveFallbackUrl("content://media/1"))
        assertNull(InternetArchiveSource.serveFallbackUrl("https://example.com/download/x.mp3"))
    }

    @Test
    fun `lrclib parses exact and search responses and strips timestamps`() {
        val exact = """{"plainLyrics":"First line\nSecond line","syncedLyrics":"[00:01.00] First line\n[00:02.50] Second line"}"""
        val parsed = LyricsSource.parseGetResponse(exact)
        assertEquals("First line\nSecond line", parsed?.plain)
        assertEquals("First line\nSecond line", LyricsSource.displayLyrics(parsed!!))

        val syncedOnly = LyricsResult(plain = null, synced = "[ar:Artist]\n[00:01.20] Hello\n[00:05.00] World")
        assertEquals("Hello\nWorld", LyricsSource.displayLyrics(syncedOnly))

        val empty = """{"plainLyrics":"","syncedLyrics":""}"""
        assertNull(LyricsSource.parseGetResponse(empty))

        val search = """[{"trackName":"Other","plainLyrics":"No"},{"trackName":"Track","syncedLyrics":"[00:01.00] Hi","plainLyrics":null}]"""
        assertEquals("No", LyricsSource.parseSearchResponse(search)?.plain)
        val fallback = """[{"plainLyrics":""},{"syncedLyrics":"[00:01.00] Hi","plainLyrics":null}]"""
        assertEquals("[00:01.00] Hi", LyricsSource.parseSearchResponse(fallback)?.synced)
        assertNull(LyricsSource.parseSearchResponse("not json"))
    }

    @Test
    fun `yandex account uid liked refs and track cards parse`() {
        val status = """{"result":{"account":{"uid":1001,"login":"plastinka.test"},"subscription":{"canStartTrial":false}}}"""
        assertEquals("1001", YandexMusicSource.parseAccountUid(status))
        assertNull(YandexMusicSource.parseAccountUid("""{"result":{"account":{}}}"""))

        val likes = """
            {"result":{"library":{"uid":1001,"tracks":[
              {"id":"1710811","albumId":"192737","timestamp":"2026-11-30T20:15:03+00:00"},
              {"id":"33311009","albumId":"4180812","timestamp":"2026-10-01T08:00:00.123+00:00"},
              {"id":"51385674","timestamp":"2025-05-20T12:00:00+00:00"},
              {"id":""}
            ]}}}
        """.trimIndent()
        val refs = YandexMusicSource.parseLikedRefs(likes)
        assertEquals(listOf("1710811", "33311009", "51385674"), refs.map { it.id })
        assertEquals("1710811:192737", refs[0].requestId)
        assertEquals("51385674", refs[2].requestId)

        val cards = """
            {"result":[
              {"id":33311009,"title":"Кукушка","available":true,"durationMs":400000,"artists":[{"id":2006,"name":"Кино"}],"albums":[{"id":4180812,"title":"Чёрный альбом"}]},
              {"id":"777","title":"Нас не догонят","durationMs":268000,"artists":[{"id":11,"name":"t.A.T.u."}],"albums":[{"id":88,"title":"200 по встречной"}]},
              {"id":"999","title":"Недоступный","available":false,"durationMs":1000},
              {"id":"","title":"skip"}
            ]}
        """.trimIndent()
        val tracks = YandexMusicSource.parseTrackList(cards)
        assertEquals(2, tracks.size)
        assertEquals("Кукушка", tracks[0].title)
        assertEquals("33311009", tracks[0].id)
        assertEquals("Кино", tracks[0].artist)
        assertEquals("Чёрный альбом", tracks[0].album)
        assertEquals(400000L, tracks[0].durationMs)
        assertEquals("t.A.T.u.", tracks[1].artist)

        val search = """
            {"result":{"tracks":{"results":[
              {"id":38633712,"title":"Группа крови","available":true,"durationMs":235100,"artists":[{"name":"КИНО"}],"albums":[{"title":"Легенда"}]}
            ]}}}
        """.trimIndent()
        val found = YandexMusicSource.parseSearch(search)
        assertEquals(1, found.size)
        assertEquals("Группа крови", found[0].title)
        assertEquals("КИНО", found[0].artist)
    }
}
