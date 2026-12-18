package dev.puremusic.android.domain

import kotlin.math.max
import kotlin.math.min

data class TasteTrial(
    val axisIndex: Int,
    val stage: Int,
    val baseTaste: List<Float>,
    val candidateTaste: List<Float>,
    val candidateIsA: Boolean,
)

data class TasteCalibrationProgress(
    val resultTaste: List<Float>,
    val axisIndex: Int,
    val stage: Int,
    val finished: Boolean,
    val trial: TasteTrial?,
)

private const val AXES = 5
private const val TASTE_LIMIT = 6f
private const val PROBE_DB = 3f

/**
 * Simple blind A/B taste calibration: for every axis compare +3 dB against the
 * current value, then −3 dB if the first option was not preferred. Max 10 trials.
 * The order of A/B is supplied by the caller (random bit) and the algorithm does
 * not depend on it.
 */
fun startTasteCalibration(initialTaste: List<Float>, candidateIsA: Boolean): TasteCalibrationProgress {
    val result = List(AXES) { index -> initialTaste.getOrElse(index) { 0f }.coerceIn(-TASTE_LIMIT, TASTE_LIMIT) }
    return makeTrialProgress(result, axisIndex = 0, stage = 0, candidateIsA = candidateIsA)
}

private fun makeTrialProgress(
    result: List<Float>,
    axisIndex: Int,
    stage: Int,
    candidateIsA: Boolean,
): TasteCalibrationProgress {
    if (axisIndex >= AXES) {
        return TasteCalibrationProgress(result, AXES, 0, true, null)
    }
    val delta = if (stage == 0) PROBE_DB else -PROBE_DB
    val candidate = result.toMutableList()
    candidate[axisIndex] = min(TASTE_LIMIT, max(-TASTE_LIMIT, result[axisIndex] + delta))
    val trial = TasteTrial(
        axisIndex = axisIndex,
        stage = stage,
        baseTaste = result,
        candidateTaste = candidate,
        candidateIsA = candidateIsA,
    )
    return TasteCalibrationProgress(result, axisIndex, stage, false, trial)
}

fun answerTasteCalibration(
    progress: TasteCalibrationProgress,
    candidateChosen: Boolean,
    nextCandidateIsA: Boolean,
): TasteCalibrationProgress {
    val trial = progress.trial ?: return progress
    var result = progress.resultTaste
    var axis = progress.axisIndex
    var stage = progress.stage
    if (candidateChosen) {
        result = trial.candidateTaste
        axis += 1
        stage = 0
    } else if (stage == 0) {
        stage = 1
    } else {
        axis += 1
        stage = 0
    }
    return makeTrialProgress(result, axis, stage, nextCandidateIsA)
}
