package dev.puremusic.android

import dev.puremusic.android.domain.answerTasteCalibration
import dev.puremusic.android.domain.startTasteCalibration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteCalibrationTest {
    @Test
    fun `choosing candidate moves axis by plus or minus three`() {
        var progress = startTasteCalibration(List(5) { 0f }, candidateIsA = true)
        assertFalse(progress.finished)
        assertEquals(0, progress.trial!!.axisIndex)
        assertEquals(3f, progress.trial!!.candidateTaste[0], 0.001f)
        // Prefer +3 on axis 0.
        progress = answerTasteCalibration(progress, candidateChosen = true, nextCandidateIsA = false)
        assertEquals(3f, progress.resultTaste[0], 0.001f)
        assertEquals(1, progress.axisIndex)
        // Reject +3 then prefer -3 on axis 1.
        progress = answerTasteCalibration(progress, candidateChosen = false, nextCandidateIsA = true)
        assertFalse(progress.finished)
        assertEquals(1, progress.axisIndex)
        assertEquals(1, progress.stage)
        assertEquals(-3f, progress.trial!!.candidateTaste[1], 0.001f)
        progress = answerTasteCalibration(progress, candidateChosen = true, nextCandidateIsA = true)
        assertEquals(-3f, progress.resultTaste[1], 0.001f)
        assertEquals(2, progress.axisIndex)
    }

    @Test
    fun `rejecting both probes keeps base value and calibration finishes after all axes`() {
        var progress = startTasteCalibration(List(5) { 1f }, candidateIsA = true)
        var guard = 0
        while (!progress.finished && guard++ < 20) {
            progress = answerTasteCalibration(progress, candidateChosen = false, nextCandidateIsA = guard % 2 == 0)
        }
        assertTrue(progress.finished)
        assertTrue(progress.resultTaste.all { kotlin.math.abs(it - 1f) < 0.001f })
        assertEquals(null, progress.trial)
        // 5 axes * 2 rejected probes = 10 answers.
        assertEquals(10, guard)
    }

    @Test
    fun `values are clamped to plus minus six db`() {
        var progress = startTasteCalibration(listOf(5f, 0f, 0f, 0f, 0f), candidateIsA = true)
        progress = answerTasteCalibration(progress, candidateChosen = true, nextCandidateIsA = true)
        assertEquals(6f, progress.resultTaste[0], 0.001f)
        // Later saturate negative side.
        var down = startTasteCalibration(listOf(-5f, 0f, 0f, 0f, 0f), candidateIsA = true)
        down = answerTasteCalibration(down, candidateChosen = false, nextCandidateIsA = true)
        down = answerTasteCalibration(down, candidateChosen = true, nextCandidateIsA = true)
        assertEquals(-6f, down.resultTaste[0], 0.001f)
    }
}
