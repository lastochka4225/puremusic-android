package dev.puremusic.android

import dev.puremusic.android.data.CoverFetcher
import dev.puremusic.android.data.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverFetcherTest {
    private val track = TrackEntity(
        uri = "content://media/1",
        title = "Creep",
        artist = "Radiohead",
        album = "Pablo Honey",
    )

    @Test
    fun `deezer parser picks matching cover and ignores unrelated results`() {
        val json = """
            {"data":[
              {"title":"Creep (Acoustic)","artist":{"name":"Radiohead"},"album":{"title":"Acoustic","cover_xl":"https://cdn/other.jpg"}},
              {"title":"Creep","artist":{"name":"Radiohead"},"album":{"title":"Pablo Honey","cover_big":"https://cdn/creep.jpg"}},
              {"title":"Totally Different","artist":{"name":"Somebody Else"},"album":{"title":"Other","cover_xl":"https://cdn/wrong.jpg"}}
            ]}
        """.trimIndent()
        val candidates = CoverFetcher.parseDeezerSearch(json)
        assertEquals(3, candidates.size)
        val best = CoverFetcher.bestMatch(track, candidates)
        assertEquals("https://cdn/creep.jpg", best?.imageUrl)
        assertEquals("Pablo Honey", best?.album)
    }

    @Test
    fun `itunes parser upgrades artwork size and matching rejects wrong artist`() {
        val json = """
            {"resultCount":2,"results":[
              {"trackName":"Creep","artistName":"Radiohead","collectionName":"Pablo Honey","artworkUrl100":"https://img/creep/100x100bb.jpg"},
              {"trackName":"Creep","artistName":"Someone Else","collectionName":"Cover Album","artworkUrl100":"https://img/wrong/100x100bb.jpg"}
            ]}
        """.trimIndent()
        val candidates = CoverFetcher.parseItunesSearch(json)
        assertEquals("https://img/creep/600x600bb.jpg", candidates.first().imageUrl)
        assertEquals("https://img/creep/600x600bb.jpg", CoverFetcher.bestMatch(track, candidates)?.imageUrl)
        assertNull(CoverFetcher.bestMatch(track, candidates.drop(1)))
        assertTrue(CoverFetcher.matchScore(track, candidates.first()) > 0.9)
    }

    @Test
    fun `matching tolerates transliteration case and punctuation`() {
        val ruTrack = TrackEntity("2", "Звезда по имени Солнце", "Кино", "Звезда по имени Солнце")
        val candidate = dev.puremusic.android.data.CoverCandidate(
            title = "звезда по имени солнце",
            artist = "КИНО",
            album = "Звезда по имени Солнце",
            imageUrl = "https://img/star.jpg",
        )
        assertTrue(CoverFetcher.matchScore(ruTrack, candidate) > 0.95)
        assertNull(CoverFetcher.bestMatch(ruTrack, listOf(candidate.copy(title = "Другая песня"))))
    }
}
