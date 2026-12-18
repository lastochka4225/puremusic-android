package dev.puremusic.android

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.MashupPlan
import dev.puremusic.android.domain.MashupPlanner
import dev.puremusic.android.domain.MashupTimelineEditor
import dev.puremusic.android.domain.MashupTrimAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MashupTimelineTest {
    private val a = TrackEntity(uri = "file:///a", title = "Alpha", artist = "A", durationMs = 120_000L)
    private val b = TrackEntity(uri = "file:///b", title = "Beta", artist = "B", durationMs = 90_000L)
    private val analysisA = AnalysisEntity(uri = "file:///a", bpm = 120, beatOffsetMs = 100L, meter = 4)
    private val analysisB = AnalysisEntity(uri = "file:///b", bpm = 120, beatOffsetMs = 0L, meter = 4)

    private fun basePlan(): MashupPlan = MashupPlanner.plan(a, analysisA, b, analysisB)

    @Test
    fun `base plan lays both clips on timeline and tracks available beats`() {
        val plan = basePlan()
        assertEquals(120.0, plan.bpm, 1e-9)
        assertEquals(4, plan.beatsPerBar)
        assertEquals(90_000L, plan.lengthMs)
        val layerA = plan.layers[0]
        val layerB = plan.layers[1]
        assertEquals(180.0, layerA.lengthBeats, 1e-9)
        assertEquals(180.0, layerB.lengthBeats, 1e-9)
        assertEquals(180.0, layerB.availableBeats, 1e-9)
        assertEquals(239.8, layerA.availableBeats, 1e-9)
        assertEquals(0.0, layerA.atBeats, 1e-9)
        assertEquals(0.0, layerA.trimStartBeats, 1e-9)
        assertEquals(90_000L, MashupTimelineEditor.timelineMs(plan))
    }

    @Test
    fun `timeline helpers map project beats to source and project milliseconds`() {
        assertEquals(500.0, MashupTimelineEditor.beatMs(120.0), 1e-9)
        val layer = basePlan().layers[1].copy(
            rate = 0.8,
            startMs = 300L,
            atBeats = 8.0,
            trimStartBeats = 4.0,
            lengthBeats = 16.0,
        )
        assertEquals(4_000L, MashupTimelineEditor.layerProjectStartMs(layer, 120.0))
        assertEquals(8_000L, MashupTimelineEditor.layerOutputDurationMs(layer, 120.0))
        assertEquals(1_900L, MashupTimelineEditor.layerSourceStartMs(layer, 120.0))
        assertEquals(6_400L, MashupTimelineEditor.layerSourceDurationMs(layer, 120.0))
    }

    @Test
    fun `shifting a layer moves it on the timeline and extends the mix`() {
        val base = basePlan()
        val shifted = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.POSITION, 2)
        assertEquals(8.0, shifted.layers[1].atBeats, 1e-9)
        assertEquals(0.0, shifted.layers[0].atBeats, 1e-9)
        assertEquals(94_000L, shifted.lengthMs)
        assertEquals(base.notes, shifted.notes)
        assertEquals(180.0, shifted.layers[1].lengthBeats, 1e-9)

        val clamped = MashupTimelineEditor.adjust(shifted, 1, MashupTrimAction.POSITION, -100)
        assertEquals(0.0, clamped.layers[1].atBeats, 1e-9)
        assertEquals(90_000L, clamped.lengthMs)
    }

    @Test
    fun `trimming start skips source bars and shortens full-length clips`() {
        val base = basePlan()
        val sourceStartBefore = MashupTimelineEditor.layerSourceStartMs(base.layers[0], base.bpm)
        val trimmedA = MashupTimelineEditor.adjust(base, 0, MashupTrimAction.TRIM_START, 2)
        assertEquals(8.0, trimmedA.layers[0].trimStartBeats, 1e-9)
        assertEquals(180.0, trimmedA.layers[0].lengthBeats, 1e-9)
        assertEquals(90_000L, trimmedA.lengthMs)
        assertTrue(
            MashupTimelineEditor.layerSourceStartMs(trimmedA.layers[0], base.bpm) > sourceStartBefore,
        )

        // Layer B has no spare audio: skipping a bar shortens the clip instead of overflowing.
        val trimmedB = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.TRIM_START, 1)
        assertEquals(4.0, trimmedB.layers[1].trimStartBeats, 1e-9)
        assertEquals(176.0, trimmedB.layers[1].lengthBeats, 1e-9)
        assertTrue(trimmedB.layers[1].trimStartBeats + trimmedB.layers[1].lengthBeats <= 180.0 + 1e-9)

        // Trimming A's end by one bar makes B's clip the longest; then trimming B makes the mix shorter.
        val shorter = MashupTimelineEditor.adjust(trimmedB, 0, MashupTrimAction.LENGTH, -1)
        assertEquals(176.0, shorter.layers[0].lengthBeats, 1e-9)
        assertEquals(88_000L, shorter.lengthMs)

        val earlier = MashupTimelineEditor.adjust(base, 0, MashupTrimAction.TRIM_START, -10)
        assertEquals(0.0, earlier.layers[0].trimStartBeats, 1e-9)
        assertEquals(base, earlier)
    }

    @Test
    fun `length edits stay inside available audio and bar minimum`() {
        val base = basePlan()
        val shorter = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.LENGTH, -2)
        assertEquals(172.0, shorter.layers[1].lengthBeats, 1e-9)
        assertEquals(90_000L, shorter.lengthMs) // layer A still spans 180 beats

        val noLessThanOneBar = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.LENGTH, -1000)
        assertEquals(4.0, noLessThanOneBar.layers[1].lengthBeats, 1e-9)
        assertEquals(90_000L, noLessThanOneBar.lengthMs) // layer A keeps the timeline long

        val full = MashupTimelineEditor.adjust(base, 1, MashupTrimAction.LENGTH, 1000)
        assertEquals(180.0, full.layers[1].lengthBeats, 1e-9)
        assertEquals(base, full)
    }

    @Test
    fun `repeated extreme edits keep every clip valid`() {
        var plan = basePlan()
        val bars = listOf(1000, -1000, 3, -1, 1, -3, 0)
        for (layer in 0..1) {
            for (action in MashupTrimAction.entries) {
                for (step in bars) {
                    plan = MashupTimelineEditor.adjust(plan, layer, action, step)
                    for (item in plan.layers) {
                        val available = item.availableBeats
                        val minLength = minOf(plan.beatsPerBar.toDouble(), available)
                        assertTrue(item.atBeats >= 0.0)
                        assertTrue(item.trimStartBeats >= 0.0)
                        assertTrue(item.lengthBeats >= minLength - 1e-9)
                        assertTrue(item.trimStartBeats + item.lengthBeats <= available + 1e-6)
                    }
                    assertEquals(MashupTimelineEditor.timelineMs(plan), plan.lengthMs)
                    assertTrue(plan.lengthMs > 0L)
                }
            }
        }
    }
}
