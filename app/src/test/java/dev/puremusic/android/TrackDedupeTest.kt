package dev.puremusic.android

import dev.puremusic.android.domain.LibraryTrackRef
import dev.puremusic.android.domain.TrackDedupe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackDedupeTest {
    private val library = listOf(
        LibraryTrackRef("file:///music/a.mp3", "Последняя Любовь", "MORGENSHTERN", 163_000L),
        LibraryTrackRef("content://tree/1", "Nightcall", "Kavinsky", 253_000L),
        LibraryTrackRef("file:///music/c.mp3", "Ёлка", "Неизвестный исполнитель", 200_000L),
    )

    @Test
    fun duplicateFoundByExactUri() {
        val found = TrackDedupe.findDuplicate(
            title = "Совсем другое имя",
            artist = "Кто-то",
            durationMs = 10_000L,
            existing = library,
            uri = "content://tree/1",
        )
        assertNotNull(found)
        assertEquals("content://tree/1", found!!.uri)
    }

    @Test
    fun duplicateFoundByTitleArtistAndDuration() {
        // Тот же трек из другого источника/папки: другой регистр, пунктуация, ±длительность.
        val found = TrackDedupe.findDuplicate(
            title = "последняя любовь!",
            artist = "Morgenshtern",
            durationMs = 164_500L,
            existing = library,
        )
        assertNotNull(found)
        assertEquals("file:///music/a.mp3", found!!.uri)
    }

    @Test
    fun differentSongOrArtistIsNotDuplicate() {
        assertNull(
            TrackDedupe.findDuplicate("Последняя Любовь", "Другой исполнитель", 163_000L, library),
        )
        assertNull(
            TrackDedupe.findDuplicate("Последняя Любовь", "MORGENSHTERN", 120_000L, library),
        )
        assertNull(
            TrackDedupe.findDuplicate("Совсем другой трек", "MORGENSHTERN", 163_000L, library),
        )
        assertNull(TrackDedupe.findDuplicate("", "MORGENSHTERN", 163_000L, library))
    }

    @Test
    fun unknownArtistMatchesByTitleAndDuration() {
        val found = TrackDedupe.findDuplicate(
            title = "елка",
            artist = "Неизвестный исполнитель",
            durationMs = 201_000L,
            existing = library,
        )
        assertNotNull(found)
        // Один исполнитель известен, другой нет — тоже считается тем же треком.
        val mixed = TrackDedupe.findDuplicate("Nightcall", "", 253_000L, library)
        assertNotNull(mixed)
    }

    @Test
    fun unknownDurationDoesNotBlockMatch() {
        val found = TrackDedupe.findDuplicate("Nightcall", "Kavinsky", 0L, library)
        assertNotNull(found)
        assertNotNull(TrackDedupe.findDuplicate("Nightcall", "Kavinsky", 253_000L, library))
        assertFalse(TrackDedupe.sameSong("Nightcall", "Kavinsky", 253_000L, "Nightcall", "Kavinsky", 300_000L))
        assertTrue(TrackDedupe.sameSong("Nightcall", "Kavinsky", 253_000L, "NIGHTCALL", "kavinsky", 254_000L))
    }

    @Test
    fun normalizeStripsPunctuationAndFoldsYo() {
        assertEquals("елка над рекой", TrackDedupe.normalize("Ёлка   над, рекой!!"))
        assertEquals("song name", TrackDedupe.normalize("  Song — Name  "))
    }
}
