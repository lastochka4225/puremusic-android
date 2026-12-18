package dev.puremusic.android

import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.WAVE_COOLDOWN_MS
import dev.puremusic.android.domain.decodeWaveHistory
import dev.puremusic.android.domain.encodeWaveHistory
import dev.puremusic.android.domain.nextWaveBatch
import dev.puremusic.android.domain.pruneWaveHistory
import dev.puremusic.android.domain.waveCooldownSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveEndlessTest {
    private val now = 10_000_000_000L
    private val hour = 60L * 60L * 1000L

    private fun library(count: Int): List<TrackEntity> =
        (1..count).map { i ->
            TrackEntity(
                uri = "track:$i",
                title = "Track $i",
                artist = "Artist ${i % 3}",
                durationMs = 180_000L,
            )
        }

    @Test
    fun initialWaveAvoidsTracksPlayedWithinLastDay() {
        val tracks = library(30)
        val recent = mapOf("track:1" to now - 2 * hour, "track:2" to now - 23 * hour)
        val old = mapOf("track:3" to now - 25 * hour)
        val wave = nextWaveBatch(
            tracks = tracks,
            sessionPlayed = emptySet(),
            history = recent + old,
            nowMs = now,
            nowPlayingUri = null,
            seedArtist = null,
            seed = 42L,
            limit = 25,
        )
        val uris = wave.map { it.uri }.toSet()
        assertFalse("track:1 ещё в суточном отсеве", "track:1" in uris)
        assertFalse("track:2 ещё в суточном отсеве", "track:2" in uris)
        // track:3 играл больше суток назад — снова доступен, но может попасть в лимит 25 из 28.
        assertEquals(25, wave.size)
        assertEquals(wave.size, uris.size)
    }

    @Test
    fun freshTracksComeBeforeRepeats() {
        val tracks = library(5)
        val played = setOf("track:1", "track:2")
        val history = mapOf("track:1" to now - 10 * hour, "track:2" to now - 10 * hour)
        val wave = nextWaveBatch(
            tracks = tracks,
            sessionPlayed = played,
            history = history,
            nowMs = now,
            nowPlayingUri = "track:2",
            seedArtist = null,
            seed = 7L,
            limit = 10,
        )
        val uris = wave.map { it.uri }.toSet()
        assertTrue(uris.isNotEmpty())
        assertTrue(uris.all { it in setOf("track:3", "track:4", "track:5") })
    }

    @Test
    fun allFreshExhaustedRepeatsOldestFirstAndNeverCurrent() {
        val tracks = library(4)
        // Все треки играли недавно, но track:1 — давнее всех, track:4 — текущий.
        val history = mapOf(
            "track:1" to now - 20 * hour,
            "track:2" to now - 5 * hour,
            "track:3" to now - 1 * hour,
            "track:4" to now - 10 * minute(),
        )
        val wave = nextWaveBatch(
            tracks = tracks,
            sessionPlayed = setOf("track:1", "track:2", "track:3", "track:4"),
            history = history,
            nowMs = now,
            nowPlayingUri = "track:4",
            seedArtist = null,
            seed = 1L,
            limit = 10,
        )
        assertEquals(listOf("track:1"), wave.map { it.uri })
        assertFalse("текущий трек не повторяем", wave.any { it.uri == "track:4" })
    }

    @Test
    fun singleTrackLibraryCannotRepeatCurrent() {
        val wave = nextWaveBatch(
            tracks = library(1),
            sessionPlayed = setOf("track:1"),
            history = mapOf("track:1" to now),
            nowMs = now,
            nowPlayingUri = "track:1",
            seedArtist = null,
            seed = 1L,
        )
        assertTrue(wave.isEmpty())
        assertTrue(nextWaveBatch(emptyList(), emptySet(), emptyMap(), now, null, null, 1L).isEmpty())
    }

    @Test
    fun historyCodecAndCooldownWindow() {
        val history = mapOf("a" to now - hour, "b" to now - WAVE_COOLDOWN_MS - 1, "c" to now - 2 * hour)
        val encoded = encodeWaveHistory(history)
        assertEquals(history, decodeWaveHistory(encoded))
        assertTrue(decodeWaveHistory(null).isEmpty())
        assertTrue(decodeWaveHistory("garbage\n\t1\nno-tab").isEmpty())
        assertEquals(setOf("a", "c"), waveCooldownSet(history, now))
        assertTrue("a" !in waveCooldownSet(history, now + 24 * hour))

        val pruned = pruneWaveHistory(mapOf("old" to now - 8 * 24 * hour, "fresh" to now - hour), now)
        assertEquals(setOf("fresh"), pruned.keys)
    }

    private fun minute() = 60L * 1000L
}
