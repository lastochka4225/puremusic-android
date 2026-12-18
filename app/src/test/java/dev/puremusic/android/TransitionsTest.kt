package dev.puremusic.android

import dev.puremusic.android.domain.CROSSFADE_OPTIONS
import dev.puremusic.android.domain.beatAlignedFadeMs
import dev.puremusic.android.domain.crossfadeLabel
import dev.puremusic.android.domain.downbeatsFromBeats
import dev.puremusic.android.domain.gridAlignedFadeMs
import dev.puremusic.android.domain.nextCrossfadeSeconds
import dev.puremusic.android.domain.trackVolumeFactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionsTest {
    @Test
    fun `fade duration aligns to whole beats and clamps`() {
        assertEquals(0L, beatAlignedFadeMs(0L, 500L))
        assertEquals(4000L, beatAlignedFadeMs(4000L, null))
        assertEquals(4000L, beatAlignedFadeMs(4000L, 500L))
        assertEquals(3840L, beatAlignedFadeMs(4000L, 480L))
        assertEquals(1500L, beatAlignedFadeMs(1000L, 100L))
        assertEquals(15_000L, beatAlignedFadeMs(20_000L, 1000L))
    }

    @Test
    fun `crossfade options cycle and labels are readable`() {
        assertEquals(listOf(0, 2, 4, 6, 8), CROSSFADE_OPTIONS)
        assertEquals(2, nextCrossfadeSeconds(0))
        assertEquals(4, nextCrossfadeSeconds(2))
        assertEquals(0, nextCrossfadeSeconds(8))
        assertEquals("Выкл", crossfadeLabel(0))
        assertEquals("4 с", crossfadeLabel(4))
    }

    @Test
    fun `downbeats are selected from the full beat grid with phase and meter`() {
        val beats = listOf(120L, 620L, 1120L, 1620L, 2120L, 2620L, 3120L, 3620L, 4120L)
        assertEquals(listOf(120L, 2120L, 4120L), downbeatsFromBeats(beats, 0, 4))
        assertEquals(listOf(1120L, 3120L), downbeatsFromBeats(beats, 2, 4))
        assertEquals(listOf(620L, 1620L, 2620L, 3620L), downbeatsFromBeats(beats, 5, 2))
        assertTrue(downbeatsFromBeats(emptyList(), 0, 4).isEmpty())
        assertTrue(downbeatsFromBeats(listOf(100L), 0, 4).isEmpty())
    }

    @Test
    fun `grid aligned fade starts on a beat and prefers confident downbeats`() {        val duration = 60_000L
        val beats = (0..120).map { 120L + it * 500L }
        // Ближайшая к 60 000 - 4 000 доля — 56 120, переход 3 880 мс.
        assertEquals(3_880L, gridAlignedFadeMs(4_000L, duration, beats, 0, 4, 0.05f, 500L))
        // Уверенная сильная доля (фаза 2, такт 4) — 55 120, переход 4 880 мс.
        assertEquals(4_880L, gridAlignedFadeMs(4_000L, duration, beats, 2, 4, 0.5f, 500L))
        // Без сетки — прежнее поведение по среднему периоду.
        assertEquals(beatAlignedFadeMs(4_000L, 500L), gridAlignedFadeMs(4_000L, duration, emptyList(), 0, 4, 0f, 500L))
        assertEquals(4_000L, gridAlignedFadeMs(4_000L, 0L, beats, 0, 4, 0f, 500L))
        assertEquals(0L, gridAlignedFadeMs(0L, duration, beats, 0, 4, 0f, 500L))
        val dense = (0..600).map { it * 100L }
        assertEquals(1_500L, gridAlignedFadeMs(500L, duration, dense, 0, 4, 0f, null))
        assertEquals(15_000L, gridAlignedFadeMs(20_000L, duration, dense, 0, 4, 0f, null))
    }

    @Test
    fun `track volume fades only at start and end without mid-track dip`() {
        // Середина трека — ровно полная громкость, без провала после перехода.
        assertEquals(1f, trackVolumeFactor(10_000L, 60_000L, 6_000L, 30_000L), 1e-6f)
        assertEquals(0f, trackVolumeFactor(0L, 60_000L, 6_000L, 0L), 1e-6f)
        assertEquals(0.5f, trackVolumeFactor(0L, 60_000L, 6_000L, 90L), 0.02f)
        assertEquals(1f, trackVolumeFactor(0L, 60_000L, 6_000L, 180L), 1e-6f)
        // Затухание в конце: smoothstep от 1 до 0.
        assertEquals(1f, trackVolumeFactor(54_000L, 60_000L, 6_000L, 30_000L), 1e-6f)
        assertEquals(0.5f, trackVolumeFactor(57_000L, 60_000L, 6_000L, 30_000L), 0.01f)
        assertEquals(0.074f, trackVolumeFactor(59_000L, 60_000L, 6_000L, 30_000L), 0.01f)
        assertEquals(1f, trackVolumeFactor(30_000L, 60_000L, 0L, 30_000L), 1e-6f)
    }
}
