package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.TrackSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSelectionTest {
    @Test
    fun toggleAddsAndRemovesUri() {
        val start = emptySet<String>()
        val one = TrackSelection.toggle(start, "u1")
        assertEquals(setOf("u1"), one)
        val two = TrackSelection.toggle(one, "u2")
        assertEquals(setOf("u1", "u2"), two)
        val back = TrackSelection.toggle(two, "u1")
        assertEquals(setOf("u2"), back)
    }

    @Test
    fun toggleAllSelectsEverythingThenClears() {
        val shown = listOf("u1", "u2", "u3")
        val all = TrackSelection.toggleAll(emptySet(), shown)
        assertEquals(setOf("u1", "u2", "u3"), all)
        // Повторное нажатие при полностью выбранном списке снимает выделение.
        assertEquals(emptySet<String>(), TrackSelection.toggleAll(all, shown))
        // Частичное выделение дополняется до всех.
        assertEquals(setOf("u1", "u2", "u3"), TrackSelection.toggleAll(setOf("u2"), shown))
        assertEquals(emptySet<String>(), TrackSelection.toggleAll(setOf("u1"), emptyList()))
    }

    @Test
    fun retainPresentDropsRemovedTracks() {
        assertEquals(setOf("u2"), TrackSelection.retainPresent(setOf("u1", "u2"), listOf("u2", "u3")))
        assertEquals(emptySet<String>(), TrackSelection.retainPresent(setOf("u1"), emptyList()))
    }

    @Test
    fun allLikedChecksOnlySelectedTracks() {
        val tracks = listOf(
            TrackEntity("u1", "A", liked = true),
            TrackEntity("u2", "B", liked = true),
            TrackEntity("u3", "C", liked = false),
        )
        assertTrue(TrackSelection.allLiked(tracks, setOf("u1", "u2")))
        assertFalse(TrackSelection.allLiked(tracks, setOf("u1", "u3")))
        assertFalse("пустое выделение — не «всё любимое»", TrackSelection.allLiked(tracks, emptySet()))
        assertFalse(TrackSelection.allLiked(tracks, setOf("missing")))
    }
}
