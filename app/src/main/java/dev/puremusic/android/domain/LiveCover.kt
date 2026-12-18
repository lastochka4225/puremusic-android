package dev.puremusic.android.domain

import kotlin.math.*

data class CoverMeterFrame(val bass: Float, val low: Float, val mid: Float, val high: Float)

/** Per-stream PCM meter. 30–150 Hz bass; 20 ms RMS frames, adaptive ceiling and release. */
class CoverMeter(sampleRate: Int) {
    private val frameSize = (sampleRate / 50).coerceAtLeast(1)
    private val hp = exp(-2 * PI * 30 / sampleRate)
    private val lp = 1 - exp(-2 * PI * 150 / sampleRate)
    private val midLp = 1 - exp(-2 * PI * 2500 / sampleRate)
    private var previousInput = 0.0
    private var highPassed = 0.0
    private var bass1 = 0.0
    private var bass2 = 0.0
    private var midState = 0.0
    private var count = 0
    private var lowEnergy = 0.0
    private var midEnergy = 0.0
    private var highEnergy = 0.0
    private var fullEnergy = 0.0
    private var envelope = 0.0
    private var peak = 0.01

    fun sample(value: Double): CoverMeterFrame? {
        val x = if (value.isFinite()) value.coerceIn(-1.0, 1.0) else 0.0
        highPassed = hp * (highPassed + x - previousInput)
        previousInput = x
        bass1 += lp * (highPassed - bass1)
        bass2 += lp * (bass1 - bass2)
        midState += midLp * (x - midState)
        val mid = midState - bass2
        val high = x - midState
        lowEnergy += bass2 * bass2
        midEnergy += mid * mid
        highEnergy += high * high
        fullEnergy += x * x
        if (++count < frameSize) return null
        val lowRms = sqrt(lowEnergy / count)
        val midRms = sqrt(midEnergy / count)
        val highRms = sqrt(highEnergy / count)
        val fullRms = sqrt(fullEnergy / count)
        peak = maxOf(lowRms, peak * 0.9977, fullRms * 0.5, 0.01)
        val normalized = ((lowRms / peak - 0.1) / 0.9).coerceIn(0.0, 1.0)
        envelope += (normalized - envelope) * if (normalized > envelope) 0.998 else 0.118
        val frame = CoverMeterFrame(envelope.toFloat(), (lowRms * 4).toFloat().coerceIn(0f, 1f),
            (midRms * 4).toFloat().coerceIn(0f, 1f), (highRms * 4).toFloat().coerceIn(0f, 1f))
        count = 0; lowEnergy = 0.0; midEnergy = 0.0; highEnergy = 0.0; fullEnergy = 0.0
        return frame
    }
}
