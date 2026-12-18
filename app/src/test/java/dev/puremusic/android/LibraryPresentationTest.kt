package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.cleanTrackTitle
import dev.puremusic.android.data.displayTitle
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.data.parseArtistAndTitle
import dev.puremusic.android.domain.TrackSort
import dev.puremusic.android.domain.damerauLevenshtein
import dev.puremusic.android.domain.searchTracks
import dev.puremusic.android.domain.sortTracks
import dev.puremusic.android.domain.switchKeyboardLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPresentationTest {
    @Test
    fun `unknown metadata gets a readable title from display name`() {
        assertEquals("Evening drive", displayTitle("Evening drive.mp3"))
    }

    @Test
    fun `noise brackets are removed but meaningful ones stay`() {
        assertEquals("Song", cleanTrackTitle("Song (Official Video)"))
        assertEquals("Судно (Борис Рыжий)", cleanTrackTitle("Судно (Борис Рыжий)"))
        assertEquals("Track", cleanTrackTitle("Track [HD] (Lyrics)"))
    }

    @Test
    fun `file name without metadata is split into artist and title`() {
        assertEquals("Кино" to "Звезда по имени Солнце", parseArtistAndTitle("Кино - Звезда по имени Солнце"))
        assertEquals(null to "Single", parseArtistAndTitle("Single"))
        assertNull(parseArtistAndTitle("Single").first)
    }

    @Test
    fun `durations format as minutes and hours`() {
        assertEquals("0:05", formatDuration(5_000))
        assertEquals("3:07", formatDuration(187_000))
        assertEquals("1:01:01", formatDuration(3_661_000))
    }

    @Test
    fun `search transliterates russian and tolerates typos and wrong layout`() {
        val tracks = listOf(
            TrackEntity("1", "Звезда по имени Солнце", "Кино", "1989"),
            TrackEntity("2", "Creep", "Radiohead", "Pablo Honey"),
            TrackEntity("3", "No Surprises", "Radiohead", "OK Computer"),
        )
        assertEquals("1", searchTracks(tracks, "kino").first().uri)
        assertEquals("2", searchTracks(tracks, "raidohed creep").first().uri)
        assertEquals("1", searchTracks(tracks, "rbyj").first().uri)
        assertTrue(searchTracks(tracks, "zzzzzz").isEmpty())
    }

    @Test
    fun `layout switch maps latin keystrokes to cyrillic letters`() {
        assertEquals("кино", switchKeyboardLayout("rbyj"))
        assertEquals(1, damerauLevenshtein("kino", "kion"))
        assertEquals(3, damerauLevenshtein("abc", "xyz"))
    }

    @Test
    fun `sort orders tracks by recent title artist and duration`() {
        val tracks = listOf(
            TrackEntity("a", "Beta", "B", addedAt = 10, durationMs = 200),
            TrackEntity("b", "Alpha", "C", addedAt = 30, durationMs = 100),
            TrackEntity("c", "Gamma", "A", addedAt = 20, durationMs = 300),
        )
        assertEquals(listOf("b", "c", "a"), sortTracks(tracks, TrackSort.RECENT).map { it.uri })
        assertEquals(listOf("b", "a", "c"), sortTracks(tracks, TrackSort.TITLE).map { it.uri })
        assertEquals(listOf("c", "a", "b"), sortTracks(tracks, TrackSort.ARTIST).map { it.uri })
        assertEquals(listOf("c", "a", "b"), sortTracks(tracks, TrackSort.DURATION).map { it.uri })
    }
}
