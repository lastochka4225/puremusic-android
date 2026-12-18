package dev.puremusic.android

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.DailyKind
import dev.puremusic.android.domain.DailyWave
import dev.puremusic.android.domain.EnergyArc
import dev.puremusic.android.domain.HarmonicOrder
import dev.puremusic.android.domain.TransitionTraits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DailyWaveTest {
    private val day = LocalDate.of(2026, 12, 17)
    private val now = 1_800_000_000_000L
    private val dayMs = 86_400_000L

    private fun track(
        uri: String,
        artist: String = "Artist",
        title: String = "Track $uri",
        liked: Boolean = false,
        podcast: Boolean = false,
        durationMs: Long = 180_000L,
        addedAt: Long = now - 100 * dayMs,
        playCount: Int = 0,
    ) = TrackEntity(
        uri = uri,
        title = title,
        artist = artist,
        album = "Album",
        addedAt = addedAt,
        liked = liked,
        playCount = playCount,
        durationMs = durationMs,
        isPodcast = podcast,
    )

    private fun traits(bpm: Double, key: Pair<Int, Char>? = null, intro: Double? = null, outro: Double? = null) =
        TransitionTraits(bpm = bpm, key = key, introDb = intro, outroDb = outro)

    @Test
    fun `harmonic order key and tempo scores`() {
        assertEquals(1.0, HarmonicOrder.keyScore(8 to 'A', 8 to 'A'), 1e-9)
        assertEquals(0.9, HarmonicOrder.keyScore(8 to 'A', 9 to 'A'), 1e-9)
        assertEquals(0.8, HarmonicOrder.keyScore(8 to 'A', 8 to 'B'), 1e-9)
        assertEquals(0.5, HarmonicOrder.keyScore(8 to 'A', 9 to 'B'), 1e-9)
        assertEquals(0.4, HarmonicOrder.keyScore(8 to 'A', 10 to 'A'), 1e-9)
        assertEquals(0.0, HarmonicOrder.keyScore(8 to 'A', 11 to 'A'), 1e-9)
        assertEquals(0.5, HarmonicOrder.keyScore(null, 8 to 'A'), 1e-9)

        assertEquals(1.0, HarmonicOrder.tempoScore(traits(120.0), traits(120.0)), 1e-9)
        // Half-time incoming track still matches exactly after the octave pick.
        assertEquals(1.0, HarmonicOrder.tempoScore(traits(120.0), traits(60.0)), 1e-9)
        assertEquals(0.5, HarmonicOrder.octave(outgoingBpm = 120.0, incomingBpm = 60.0), 1e-9)
        assertEquals(1.0, HarmonicOrder.octave(outgoingBpm = 120.0, incomingBpm = 124.0), 1e-9)
        val near = HarmonicOrder.tempoScore(traits(120.0), traits(123.6))
        assertTrue("near tempo should score in (0, 1)", near > 0.0 && near < 1.0)
        assertEquals(0.0, HarmonicOrder.tempoScore(traits(120.0), traits(150.0)), 1e-9)
    }

    @Test
    fun `harmonic order arranges neighbours by key and tempo and skips unknown traits`() {
        val after = traits(120.0, 8 to 'A')
        val x = "X" to traits(127.0, 3 to 'B')
        val y = "Y" to traits(120.0, 8 to 'A')
        val z = "Z" to traits(121.0, 9 to 'A')
        val ordered = HarmonicOrder.arrange(listOf(x, y, z), after = after) { it.second }
        assertEquals(listOf("Y", "Z", "X"), ordered.map { it.first })

        val unknown = "U" to null
        val withUnknown = HarmonicOrder.arrange(listOf(x, unknown, y), after = after) { it.second }
        // A track without analysis never moves.
        assertEquals("U", withUnknown[1].first)
        assertEquals("Y", withUnknown[0].first)
    }

    @Test
    fun `energy arc level and target`() {
        // 0.7 * loudness + 0.3 * tempo, loudness -18 dB -> 0.5, tempo 120 -> 0.5.
        assertEquals(0.5, EnergyArc.level(traits(120.0, intro = -18.0, outro = -18.0)), 1e-9)
        // No energy data -> tempo only.
        assertEquals(0.5, EnergyArc.level(traits(120.0)), 1e-9)
        assertEquals(0.0, EnergyArc.target(0, 6), 1e-9)
        assertEquals(1.0, EnergyArc.target(3, 6), 1e-9)
        assertEquals(0.0, EnergyArc.target(5, 6), 1e-9)
    }

    @Test
    fun `energy arc puts the loudest track at the peak and leaves unanalysed places alone`() {
        val tracks = listOf(traits(170.0), traits(70.0), traits(110.0))
        val arranged = EnergyArc.arrange(tracks) { it }
        assertEquals(listOf(70.0, 170.0, 110.0), arranged.map { it.bpm })

        val mixed = listOf(traits(170.0), null, traits(70.0), traits(110.0))
        val result = EnergyArc.arrange(mixed) { it }
        assertNull(result[1])
        assertEquals(3, result.filterNotNull().size)
    }

    @Test
    fun `traits come from analysis with intro and outro energy`() {
        val analysis = AnalysisEntity(
            uri = "u1",
            bpm = 128,
            keyName = "C",
            camelot = "8B",
            energySections = "0:20000:-12.0;20000:40000:-6.0",
        )
        val parsed = DailyWave.traitsOf(analysis)
        assertNotNull(parsed)
        assertEquals(128.0, parsed!!.bpm, 1e-9)
        assertEquals(8 to 'B', parsed.key)
        assertEquals(-12.0, parsed.introDb!!, 1e-9)
        assertEquals(-6.0, parsed.outroDb!!, 1e-9)

        assertNull(DailyWave.traitsOf(null))
        assertNull(DailyWave.traitsOf(AnalysisEntity(uri = "u2", bpm = null, camelot = "8B")))
    }

    @Test
    fun `daily plan fills familiar gem and library buckets`() {
        val tracks = buildList {
            // 12 liked -> familiar
            for (i in 0 until 12) add(track("liked$i", liked = true))
            // 7 old unplayed -> gems (5 picked)
            for (i in 0 until 7) add(track("old$i", addedAt = now - 120 * dayMs))
            // 20 fresh additions -> library
            for (i in 0 until 20) add(track("new$i", addedAt = now - 2 * dayMs))
        }
        val plan = DailyWave.build(day = day, tracks = tracks, now = now)
        assertEquals(DailyWave.TARGET, plan.entries.size)
        assertEquals(plan.entries.size, plan.entries.map { it.uri }.distinct().size)
        assertEquals(5, plan.entries.count { it.kind == DailyKind.GEM })
        assertEquals(12, plan.entries.count { it.kind == DailyKind.FAMILIAR })
        assertEquals(8, plan.entries.count { it.kind == DailyKind.LIBRARY })

        // Podcasts never make it into the daily wave.
        val withPodcast = tracks + track("pod", podcast = true)
        val plan2 = DailyWave.build(day = day, tracks = withPodcast, now = now)
        assertTrue(plan2.entries.none { it.uri == "pod" })
    }

    @Test
    fun `daily plan is stable for the day and avoids yesterday`() {
        val tracks = (0 until 30).map { track("t$it", liked = it < 5, addedAt = now - (it + 1) * dayMs) }
        val first = DailyWave.build(day = day, tracks = tracks, now = now)
        val again = DailyWave.build(day = day, tracks = tracks, now = now)
        assertEquals(first.entries.map { it.uri }, again.entries.map { it.uri })
        assertEquals(25, first.entries.size)

        val yesterday = tracks.map { it.uri }.filterIndexed { index, _ -> index >= 6 }.toSet()
        val nextDay = DailyWave.build(day = day.plusDays(1), tracks = tracks, yesterday = yesterday, now = now)
        val fresh = yesterday - nextDay.entries.map { it.uri }.toSet()
        // Everything that was not played yesterday goes before yesterday's tracks.
        val orderedUris = nextDay.entries.map { it.uri }
        val firstYesterday = orderedUris.indexOfFirst { it in yesterday }
        val lastFresh = orderedUris.indexOfLast { it !in yesterday }
        assertTrue("fresh tracks should come first", firstYesterday == -1 || lastFresh < firstYesterday)
    }

    @Test
    fun `daily plan respects the duration budget and refreshes moved tracks to the end`() {
        val long = (0 until 12).map { track("long$it", durationMs = 10 * 60_000L) }
        val capped = DailyWave.build(day = day, tracks = long, now = now)
        assertTrue(capped.totalDurationMs <= DailyWave.MAX_DURATION_MS)
        assertEquals(10, capped.entries.size)

        val tracks = (0 until 30).map { track("t$it", addedAt = now - (it + 1) * dayMs) }
        val first = DailyWave.build(day = day, tracks = tracks, now = now)
        val replaced = first.entries.take(24).map { it.uri }.toSet()
        val refreshed = DailyWave.build(day = day, tracks = tracks, replaced = replaced, now = now)
        val uris = refreshed.entries.map { it.uri }
        val freshCount = uris.count { it !in replaced }
        assertTrue("fresh tracks exist", freshCount > 0)
        assertTrue("replaced tracks are pushed to the end", uris.take(freshCount).none { it in replaced })
    }

    @Test
    fun `plan json roundtrip and day title`() {
        val tracks = (0 until 6).map { track("t$it", liked = it == 0) }
        val plan = DailyWave.build(day = day, tracks = tracks, now = now)
        val raw = DailyWave.encode(plan)
        val decoded = DailyWave.decode(raw)
        assertNotNull(decoded)
        assertEquals(plan, decoded)
        assertNull(DailyWave.decode(null))
        assertNull(DailyWave.decode("not json"))
        assertNull(DailyWave.decode("{\"entries\":[]}"))
        assertEquals("17 декабря", DailyWave.dayTitle("2026-12-17"))
    }
}
