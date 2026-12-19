package dev.puremusic.android

import dev.puremusic.android.data.PlayEventEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.WaveSignals
import dev.puremusic.android.domain.artistSkipKey
import dev.puremusic.android.domain.buildWaveSignals
import dev.puremusic.android.domain.decodeWaveHistory
import dev.puremusic.android.domain.encodeWaveHistory
import dev.puremusic.android.domain.isWaveSkip
import dev.puremusic.android.domain.myWave
import dev.puremusic.android.domain.nextWaveBatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveSignalsTest {
    private val now = 10_000_000_000L
    private val hour = 60L * 60L * 1000L
    private val day = 24L * hour

    private fun track(
        uri: String,
        artist: String,
        album: String = "Локальная библиотека",
        title: String = uri,
    ) = TrackEntity(uri = uri, title = title, artist = artist, album = album, durationMs = 180_000L)

    @Test
    fun `one artist cannot fill the wave and never stacks more than twice in a row`() {
        val tracks = (1..10).map { track("a$it", "Сплин") } +
            (1..3).flatMap { i ->
                listOf(
                    track("b$i", "Кино"),
                    track("c$i", "Ария"),
                    track("d$i", "Машина времени"),
                    track("e$i", "Наутилус"),
                    track("f$i", "ДДТ"),
                )
            }
        val wave = myWave(tracks, seedArtist = "Сплин", seed = 5L, limit = 10)

        assertEquals(10, wave.size)
        assertEquals(10, wave.map { it.uri }.distinct().size)
        val spleens = wave.count { it.artist == "Сплин" }
        assertTrue("на одного исполнителя не больше 20 % волны, а вышло $spleens", spleens <= 2)
        var run = 1
        var maxRun = 1
        for (i in 1 until wave.size) {
            run = if (wave[i].artist == wave[i - 1].artist) run + 1 else 1
            maxRun = maxOf(maxRun, run)
        }
        assertTrue("подряд одного исполнителя не больше двух, а вышло $maxRun", maxRun <= 2)
        assertEquals(wave, myWave(tracks, seedArtist = "Сплин", seed = 5L, limit = 10))
    }

    @Test
    fun `neighbouring tracks come from different albums when albums differ`() {
        val tracks = listOf(
            track("1", "A", album = "Alb1"),
            track("2", "B", album = "Alb1"),
            track("3", "C", album = "Alb1"),
            track("4", "D", album = "Alb2"),
            track("5", "E", album = "Alb2"),
            track("6", "F", album = "Alb2"),
        )
        val wave = myWave(tracks, seedArtist = null, seed = 11L, limit = 6)
        assertEquals(6, wave.size)
        assertTrue(
            "соседние треки одного альбома: ${wave.map { it.album }}",
            wave.zipWithNext().none { (a, b) -> a.album == b.album },
        )
    }

    @Test
    fun `skipped track goes last and skipped artist sinks below neutral ones`() {
        val tracks = (1..4).map { track("skip$it", "Сплин") } + (1..2).map { track("keep$it", "Кино") }
        val signals = WaveSignals(
            skipped = mapOf(
                "skip1" to now - 60_000L,
                artistSkipKey("Сплин") to now - 60_000L,
            ),
            artistPlays = mapOf("сплин" to 20),
        )
        val wave = myWave(tracks, seedArtist = null, seed = 3L, limit = 6, signals = signals, nowMs = now)

        assertEquals(6, wave.size)
        assertEquals("skip1", wave.last().uri)
        assertTrue("сначала идут треки без штрафа: ${wave.map { it.uri }}", wave.take(2).all { it.artist == "Кино" })
        // Через три дня штраф за исполнителя снимается, трек остаётся в пропусках на неделю.
        assertTrue("сплин" !in signals.skippedArtists(now + 3 * day + 1))
        assertTrue("skip1" in signals.skippedTracks(now + 6 * day))
        assertTrue("skip1" !in signals.skippedTracks(now + 7 * day + 1))
    }

    @Test
    fun `buildWaveSignals aggregates taste in window and all recent plays`() {
        val events = listOf(
            PlayEventEntity(uri = "u1", title = "T1", artist = "Сплин", playedAt = now - hour),
            PlayEventEntity(uri = "u1", title = "T1", artist = "Сплин", playedAt = now - 5 * hour),
            PlayEventEntity(uri = "u2", title = "T2", artist = "Кино", playedAt = now - 10 * day),
            PlayEventEntity(uri = "u3", title = "T3", artist = "Неизвестный исполнитель", playedAt = now - 40 * day),
        )
        val signals = buildWaveSignals(events, skipped = emptyMap(), nowMs = now)

        assertEquals(mapOf("сплин" to 2, "кино" to 1), signals.artistPlays)
        assertEquals(setOf("u1"), signals.playedSince(now))
        assertEquals(now - 10 * day, signals.recentPlays["u2"])
    }

    @Test
    fun `recent plays outside the wave keep a track out of the fresh pool`() {
        val tracks = (1..6).map { track("t$it", "Artist $it") }
        val signals = WaveSignals(
            recentPlays = mapOf("t1" to now - hour, "t2" to now - 20 * hour),
        )
        val wave = nextWaveBatch(
            tracks = tracks,
            sessionPlayed = emptySet(),
            history = emptyMap(),
            nowMs = now,
            nowPlayingUri = null,
            seedArtist = null,
            seed = 5L,
            limit = 10,
            signals = signals,
        )
        val uris = wave.map { it.uri }
        assertFalse("t1 слушался час назад", "t1" in uris)
        assertTrue("t2 слушался 20 часов назад — уже можно", "t2" in uris)
    }

    @Test
    fun `skipped tracks are not served together with skipped artists`() {
        val tracks = (1..4).map { track("t$it", "Artist $it") }
        val signals = WaveSignals(
            skipped = mapOf(
                "t1" to now - 2 * day,
                artistSkipKey("Artist 2") to now - 2 * day,
            ),
        )
        val wave = nextWaveBatch(
            tracks = tracks,
            sessionPlayed = emptySet(),
            history = emptyMap(),
            nowMs = now,
            nowPlayingUri = null,
            seedArtist = null,
            seed = 9L,
            limit = 10,
            signals = signals,
        )
        val uris = wave.map { it.uri }
        assertFalse("t1 недавно пропускали", "t1" in uris)
        assertEquals("t2 под штрафом исполнителя", "t2", uris.last())
    }

    @Test
    fun `fresh pool duplicates are avoided by queued tracks`() {
        val tracks = (1..5).map { track("t$it", "Artist $it") }
        val wave = nextWaveBatch(
            tracks = tracks,
            sessionPlayed = setOf("t1", "t2", "t3"),
            history = emptyMap(),
            nowMs = now,
            nowPlayingUri = "t3",
            seedArtist = null,
            seed = 1L,
            limit = 5,
        )
        assertEquals(setOf("t4", "t5"), wave.map { it.uri }.toSet())
    }

    @Test
    fun `wave skip uses thirty seconds capped by a quarter of duration`() {
        assertTrue(isWaveSkip(5_000L, 180_000L))
        assertFalse(isWaveSkip(31_000L, 180_000L))
        assertTrue("25 % от 10 с = 2.5 с", isWaveSkip(2_000L, 10_000L))
        assertFalse(isWaveSkip(6_000L, 10_000L))
        assertTrue("длительность неизвестна: порог 30 с", isWaveSkip(20_000L, 0L))
        assertFalse(isWaveSkip(35_000L, 0L))
        assertFalse(isWaveSkip(-1L, 180_000L))
        assertTrue(isWaveSkip(0L, 180_000L))
    }

    @Test
    fun `skip map stores artist keys and round-trips through the history codec`() {
        assertEquals("artist:кино", artistSkipKey("  Кино "))
        val skipped = mapOf("u1" to now, artistSkipKey("Кино") to now)
        assertEquals(skipped, decodeWaveHistory(encodeWaveHistory(skipped)))
    }
}
