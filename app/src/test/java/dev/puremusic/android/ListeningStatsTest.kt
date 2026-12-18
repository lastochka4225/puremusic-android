package dev.puremusic.android

import dev.puremusic.android.data.PlayEventEntity
import dev.puremusic.android.domain.computeListeningStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ListeningStatsTest {
    private val now = Instant.parse("2026-12-17T12:00:00Z").toEpochMilli()
    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    @Test
    fun `stats count last seven days and rank artists and tracks`() {
        val events = listOf(
            PlayEventEntity(uri = "1", title = "Creep", artist = "Radiohead", playedAt = at("2026-12-17T10:00:00Z")),
            PlayEventEntity(uri = "2", title = "Creep", artist = "Radiohead", playedAt = at("2026-12-16T10:00:00Z")),
            PlayEventEntity(uri = "3", title = "Faint", artist = "Linkin Park", playedAt = at("2026-12-15T10:00:00Z")),
            PlayEventEntity(uri = "4", title = "Old", artist = "Old Artist", playedAt = at("2026-12-01T10:00:00Z")),
        )
        val stats = computeListeningStats(events, now, ZoneOffset.UTC)
        assertEquals(3, stats.playsLast7Days)
        assertEquals(listOf("Radiohead" to 2, "Linkin Park" to 1), stats.topArtists)
        assertEquals(listOf("Creep" to 2, "Faint" to 1), stats.topTracks)
        assertEquals(7, stats.activityByDay.size)
        assertEquals(LocalDate.of(2026, 12, 17) to 1, stats.activityByDay.last())
        assertEquals(LocalDate.of(2026, 12, 11), stats.activityByDay.first().first)
    }

    @Test
    fun `empty journal yields empty stats`() {
        val stats = computeListeningStats(emptyList(), now, ZoneOffset.UTC)
        assertEquals(0, stats.playsLast7Days)
        assertTrue(stats.topArtists.isEmpty())
        assertTrue(stats.topTracks.isEmpty())
    }
}
