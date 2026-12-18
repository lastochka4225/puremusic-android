package dev.puremusic.android.domain

import dev.puremusic.android.data.PlayEventEntity
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

data class ListeningStats(
    val playsLast7Days: Int = 0,
    val topArtists: List<Pair<String, Int>> = emptyList(),
    val topTracks: List<Pair<String, Int>> = emptyList(),
    val activityByDay: List<Pair<java.time.LocalDate, Int>> = emptyList(),
)

/**
 * Aggregates the local listening journal. Pure Kotlin so it can be tested with
 * fixed timestamps and time zone.
 */
fun computeListeningStats(
    events: List<PlayEventEntity>,
    nowMs: Long,
    zone: ZoneId = ZoneOffset.systemDefault(),
): ListeningStats {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val startDay = today.minusDays(6)
    val sevenDayCutoff = startDay.atStartOfDay(zone).toInstant().toEpochMilli()
    val recent = events.filter { it.playedAt in sevenDayCutoff..nowMs }

    val topArtists = recent
        .groupBy { it.artist.ifBlank { "Неизвестный исполнитель" } }
        .mapValues { it.value.size }
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
        .take(5)
        .map { it.key to it.value }
    val topTracks = recent
        .groupBy { it.title.ifBlank { "Без названия" } }
        .mapValues { it.value.size }
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
        .take(5)
        .map { it.key to it.value }
    val perDay = recent.groupingBy { Instant.ofEpochMilli(it.playedAt).atZone(zone).toLocalDate() }.eachCount()
    val activity = (0L..6L).map { offset ->
        val day = today.minusDays(6 - offset)
        day to (perDay[day] ?: 0)
    }
    return ListeningStats(
        playsLast7Days = recent.size,
        topArtists = topArtists,
        topTracks = topTracks,
        activityByDay = activity,
    )
}
