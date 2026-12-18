package dev.puremusic.android

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.MashupClip
import dev.puremusic.android.domain.MashupLane
import dev.puremusic.android.domain.MashupLaneKind
import dev.puremusic.android.domain.MashupPlanner
import dev.puremusic.android.domain.MashupProject
import dev.puremusic.android.domain.MashupTimeline
import dev.puremusic.android.domain.MashupTransition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MashupTest {
    private fun clip(
        id: String,
        inSec: Double = 0.0,
        outSec: Double = 8.0,
        rate: Double = 1.0,
        rateAuto: Boolean = false,
        atBeat: Double = 0.0,
        sourceBpm: Double? = null,
        transition: MashupTransition = MashupTransition.CUT,
        transitionBeats: Double = 0.0,
    ) = MashupClip(
        id = id,
        uri = "file:///$id",
        title = "Track $id",
        artist = "Artist",
        sourceBpm = sourceBpm,
        inSeconds = inSec,
        outSeconds = outSec,
        atBeat = atBeat,
        rate = rate,
        rateAuto = rateAuto,
        transition = transition,
        transitionBeats = transitionBeats,
    )

    @Test
    fun `initial bpm rounds to half a beat and falls back to 120`() {
        assertEquals(120.0, MashupTimeline.initialBpm(null), 1e-9)
        assertEquals(120.0, MashupTimeline.initialBpm(0.0), 1e-9)
        assertEquals(143.5, MashupTimeline.initialBpm(143.7), 1e-9)
        assertEquals(120.0, MashupTimeline.initialBpm(120.0), 1e-9)
    }

    @Test
    fun `auto rate matches tempo within manual limit and respects octaves`() {
        assertEquals(1.0, MashupTimeline.autoRate(120.0, 120.0), 1e-9)
        assertEquals(120.0 / 126.0, MashupTimeline.autoRate(126.0, 120.0), 1e-9)
        assertEquals(120.0 / 130.0, MashupTimeline.autoRate(130.0, 120.0), 1e-9)
        // 150 -> 120 is 20 % off: beyond the ±16 % manual limit, so native tempo.
        assertEquals(1.0, MashupTimeline.autoRate(150.0, 120.0), 1e-9)
        // Half-time source matches exactly through the ×2 octave.
        assertEquals(1.0, MashupTimeline.autoRate(60.0, 120.0), 1e-9)
        assertEquals(1.0, MashupTimeline.autoRate(null, 120.0), 1e-9)
        assertEquals(1.0, MashupTimeline.autoRate(120.0, 0.0), 1e-9)
    }

    @Test
    fun `tempo fit classifies native matched strong unmatched and no grid`() {
        assertEquals(MashupTimeline.TempoFit.NoGrid, MashupTimeline.tempoFit(clip("a", sourceBpm = null), 120.0))
        assertEquals(MashupTimeline.TempoFit.Native, MashupTimeline.tempoFit(clip("a", sourceBpm = 120.0), 120.0))
        assertEquals(MashupTimeline.TempoFit.Native, MashupTimeline.tempoFit(clip("a", sourceBpm = 60.0), 120.0))
        assertEquals(MashupTimeline.TempoFit.Unmatched(100.0), MashupTimeline.tempoFit(clip("a", sourceBpm = 100.0), 120.0))
        val matched = MashupTimeline.tempoFit(clip("a", sourceBpm = 120.0, rate = 1.05), 120.0) as MashupTimeline.TempoFit.Matched
        assertEquals(5.0, matched.percent, 1e-6)
        val strong = MashupTimeline.tempoFit(clip("a", sourceBpm = 120.0, rate = 1.12), 120.0) as MashupTimeline.TempoFit.Strong
        assertEquals(12.0, strong.percent, 1e-6)
    }

    @Test
    fun `chain layout places clips back to back with crossfade overlap`() {
        val project = MashupProject(
            id = "p",
            title = "Mix",
            bpm = 120.0,
            lanes = listOf(
                MashupLane(
                    id = "lane",
                    kind = MashupLaneKind.CHAIN,
                    clips = listOf(
                        clip("A"),
                        clip("B", atBeat = 99.0, transition = MashupTransition.CROSSFADE, transitionBeats = 4.0),
                        clip("EMPTY", inSec = 5.0, outSec = 5.0),
                    ),
                ),
            ),
        )
        val laid = MashupTimeline.layout(project)
        val clips = laid.lanes[0].clips
        assertEquals(2, clips.size)
        assertEquals(0.0, clips[0].atBeat, 1e-9)
        // 8 s at 120 BPM = 16 beats; overlap = min(4, half of 16) = 4 beats.
        assertEquals(12.0, clips[1].atBeat, 1e-9)
        assertEquals(16.0, MashupTimeline.lengthBeats(clips[0], 120.0), 1e-9)
        assertEquals(28.0, MashupTimeline.lengthBeats(laid), 1e-9)
        assertEquals(14.0, MashupTimeline.lengthSeconds(laid), 1e-9)

        val longFade = project.copy(
            lanes = listOf(
                MashupLane(
                    id = "lane",
                    kind = MashupLaneKind.CHAIN,
                    clips = listOf(
                        clip("A"),
                        clip("B", transition = MashupTransition.CROSSFADE, transitionBeats = 20.0),
                    ),
                ),
            ),
        )
        val laidLong = MashupTimeline.layout(longFade)
        // Overlap never exceeds half of the shorter clip: 8 beats -> 16 - 8 = 8.
        assertEquals(8.0, laidLong.lanes[0].clips[1].atBeat, 1e-9)
    }

    @Test
    fun `layer lane keeps positions clamps negatives and applies auto rate`() {
        val project = MashupProject(
            id = "p",
            title = "Mix",
            bpm = 120.0,
            lanes = listOf(
                MashupLane(
                    id = "layers",
                    kind = MashupLaneKind.LAYER,
                    clips = listOf(
                        clip("A", sourceBpm = 126.0, rateAuto = true, atBeat = -3.0),
                        clip("B", sourceBpm = 120.0, rateAuto = true, atBeat = 2.0, outSec = 5.0),
                    ),
                ),
            ),
        )
        val laid = MashupTimeline.layout(project)
        val a = laid.lanes[0].clips[0]
        val b = laid.lanes[0].clips[1]
        assertEquals(120.0 / 126.0, a.rate, 1e-9)
        assertEquals(0.0, a.atBeat, 1e-9)
        assertEquals(1.0, b.rate, 1e-9)
        assertEquals(2.0, b.atBeat, 1e-9)
        assertEquals(0.0, MashupTimeline.overlapBeats(b, a, 120.0), 1e-9)
    }

    @Test
    fun `planner aligns layers by tempo and beat offset`() {
        val a = TrackEntity(uri = "file:///a", title = "Alpha", artist = "A", durationMs = 120_000L)
        val b = TrackEntity(uri = "file:///b", title = "Beta", artist = "B", durationMs = 90_000L)
        val analysisA = AnalysisEntity(uri = "file:///a", bpm = 120, camelot = "8A", beatOffsetMs = 100L)
        val analysisB = AnalysisEntity(uri = "file:///b", bpm = 126, camelot = "9A", beatOffsetMs = 300L)
        val plan = MashupPlanner.plan(a, analysisA, b, analysisB)
        assertEquals(120.0, plan.bpm, 1e-9)
        assertEquals(2, plan.layers.size)
        assertEquals(1.0, plan.layers[0].rate, 1e-9)
        assertEquals(100L, plan.layers[0].startMs)
        assertEquals(0.90, plan.layers[0].gain, 1e-9)
        val rateB = 120.0 / 126.0
        assertEquals(rateB, plan.layers[1].rate, 1e-9)
        assertEquals(300L, plan.layers[1].startMs)
        val expectedLength = ((90_000L - 300L) / rateB).toLong()
        assertEquals(expectedLength, plan.lengthMs)
        assertEquals(3, plan.notes.size)
        assertTrue(plan.notes[0].contains("120 BPM"))
        assertTrue(plan.notes[2].contains("×0.95"))

        // 150 BPM against a 120 BPM project is beyond ±16 %: no stretch, honest note.
        val far = MashupPlanner.plan(a, analysisA, b, analysisB.copy(bpm = 150, beatOffsetMs = null))
        assertEquals(1.0, far.layers[1].rate, 1e-9)
        assertEquals(0L, far.layers[1].startMs)
        assertTrue(far.notes[2].contains("не подогнан"))

        // Second track has no analysis: it follows the project tempo untouched.
        val noGrid = MashupPlanner.plan(a, analysisA, b, null)
        assertEquals(1.0, noGrid.layers[1].rate, 1e-9)
        assertTrue(noGrid.notes[2].contains("темп не измерен"))
    }

    @Test
    fun `planner without analyses falls back to 120 bpm and full lengths`() {
        val a = TrackEntity(uri = "file:///a", title = "Alpha", artist = "A", durationMs = 60_000L)
        val b = TrackEntity(uri = "file:///b", title = "Beta", artist = "B", durationMs = 45_500L)
        val plan = MashupPlanner.plan(a, null, b, null)
        assertEquals(120.0, plan.bpm, 1e-9)
        assertEquals(1.0, plan.layers[0].rate, 1e-9)
        assertEquals(0L, plan.layers[0].startMs)
        assertEquals(45_500L, plan.lengthMs)
        assertTrue(plan.notes[0].contains("120 BPM"))
        assertEquals("126", MashupPlanner.formatBpm(126.0))
        assertEquals("126.5", MashupPlanner.formatBpm(126.5))
    }
}
