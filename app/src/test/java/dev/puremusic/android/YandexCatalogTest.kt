package dev.puremusic.android

import dev.puremusic.android.source.YandexMusicSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YandexCatalogTest {
    @Test
    fun parsesArtistSearchResults() {
        val json = """
            {"result":{"artists":{"total":10,"perPage":10,"results":[
              {"id":1053,"name":"Eminem","counts":{"tracks":458,"directAlbums":49}},
              {"artist":{"id":77,"name":"Nested Artist"},"counts":{"directAlbums":3}},
              {"name":"Без id"},
              {"id":5,"name":"  "}
            ]}}}
        """.trimIndent()
        val artists = YandexMusicSource.parseArtists(json)
        assertEquals(2, artists.size)
        assertEquals("1053", artists[0].id)
        assertEquals("Eminem", artists[0].name)
        assertEquals(49, artists[0].albumCount)
        assertEquals("77", artists[1].id)
        assertEquals("Nested Artist", artists[1].name)
        assertEquals(3, artists[1].albumCount)
    }

    @Test
    fun parsesAlbumSearchResults() {
        val json = """
            {"result":{"albums":{"results":[
              {"id":29639675,"title":"The Eminem Show","version":"Expanded Edition","year":2002,"trackCount":38,"artists":[{"id":1053,"name":"Eminem"}]},
              {"id":123,"title":"Recovery","year":2010,"track_count":17,"artists":[{"name":"Eminem"},{"name":"Guest"}]},
              {"id":9,"title":"No year no count","artists":[]},
              {"title":"No id"}
            ]}}}
        """.trimIndent()
        val albums = YandexMusicSource.parseAlbums(json)
        assertEquals(3, albums.size)
        assertEquals("29639675", albums[0].id)
        assertEquals("The Eminem Show", albums[0].title)
        assertEquals("Eminem", albums[0].artist)
        assertEquals(2002, albums[0].year)
        assertEquals(38, albums[0].trackCount)
        assertEquals("Expanded Edition", albums[0].version)
        assertEquals("Eminem, Guest", albums[1].artist)
        assertEquals(17, albums[1].trackCount)
        assertNull(albums[2].year)
        assertEquals(0, albums[2].trackCount)
        assertNull(albums[2].version)
    }

    @Test
    fun parsesArtistAlbumsObjectAndArrayForms() {
        val objectForm = """
            {"result":{"pager":{"total":2},"albums":[
              {"id":1,"title":"WELCOME","year":2024,"trackCount":12,"artists":[{"name":"Eminem"}]},
              {"id":2,"title":"Second"}
            ]}}
        """.trimIndent()
        val albums = YandexMusicSource.parseArtistAlbums(objectForm)
        assertEquals(listOf("1", "2"), albums.map { it.id })
        assertEquals("WELCOME", albums[0].title)

        val arrayForm = """
            {"result":[{"id":10,"title":"Direct List","artists":[{"name":"A"}]}]}
        """.trimIndent()
        val direct = YandexMusicSource.parseArtistAlbums(arrayForm)
        assertEquals(listOf("10"), direct.map { it.id })
        assertEquals("Direct List", direct[0].title)
        assertTrue(YandexMusicSource.parseArtistAlbums("not json").isEmpty())
    }

    @Test
    fun parsesAlbumTracksAcrossVolumes() {
        val json = """
            {"result":{"title":"The Eminem Show","artists":[{"name":"Eminem"}],"volumes":[
              [
                {"id":"1","title":"Curtains Up","durationMs":29820,"available":true,"artists":[{"name":"Eminem"}]},
                {"id":"2","title":"Unavailable","durationMs":1000,"available":false},
                {"id":"3","title":"No artists","durationMs":5000}
              ],
              [
                {"id":4,"title":"Disc 2 Track","durationMs":1234,"artists":[{"name":"Eminem"},{"name":"Guest"}]}
              ]
            ]}}
        """.trimIndent()
        val tracks = YandexMusicSource.parseAlbumTracks(json)
        assertEquals(3, tracks.size)
        assertEquals("1", tracks[0].id)
        assertEquals("Curtains Up", tracks[0].title)
        assertEquals("The Eminem Show", tracks[0].album)
        assertEquals(29820L, tracks[0].durationMs)
        // Нет артиста в треке — берём исполнителя альбома.
        assertEquals("Eminem", tracks[1].artist)
        assertEquals("4", tracks[2].id)
        assertEquals("Eminem, Guest", tracks[2].artist)
        assertEquals("The Eminem Show", tracks[2].album)
    }

    @Test
    fun malformedAlbumResponsesAreSafe() {
        assertTrue(YandexMusicSource.parseAlbumTracks("").isEmpty())
        assertTrue(YandexMusicSource.parseAlbumTracks("{}").isEmpty())
        assertTrue(YandexMusicSource.parseAlbumTracks("""{"result":{"title":"x","volumes":[]}}""").isEmpty())
        assertTrue(YandexMusicSource.parseArtists("nope").isEmpty())
        assertTrue(YandexMusicSource.parseAlbums("[]").isEmpty())
    }
}
