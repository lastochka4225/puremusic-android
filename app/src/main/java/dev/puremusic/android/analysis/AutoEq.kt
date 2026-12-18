package dev.puremusic.android.analysis

import dev.puremusic.android.playback.EQ_BAND_FREQUENCIES
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class AutoEqFilter(
    val type: String,
    val frequencyHz: Double,
    val gainDb: Double,
    val q: Double,
)

data class AutoEqProfile(
    val preampDb: Float,
    val filters: List<AutoEqFilter>,
) {
    /**
     * Evaluates the combined magnitude response at the equalizer's 10 fixed band
     * frequencies and returns gains in dB (clamped to ±12 dB). This lets the
     * existing 10-band DSP approximate an imported AutoEQ ParametricEQ.txt curve.
     */
    fun bandGainsDb(
        frequencies: IntArray = EQ_BAND_FREQUENCIES,
        sampleRate: Double = 48_000.0,
    ): List<Float> = frequencies.map { frequency ->
        var magnitude = 1.0
        for (filter in filters) {
            magnitude *= magnitudeAt(filter, frequency.toDouble(), sampleRate)
        }
        (20.0 * log10(max(magnitude, 1e-9))).coerceIn(-12.0, 12.0).toFloat()
    }

    private fun magnitudeAt(filter: AutoEqFilter, frequency: Double, sampleRate: Double): Double {
        if (filter.frequencyHz <= 0.0 || filter.frequencyHz >= sampleRate / 2.0) return 1.0
        if (frequency <= 0.0 || frequency >= sampleRate / 2.0) return 1.0
        val a = 10.0.pow(filter.gainDb / 40.0)
        val w0 = 2.0 * PI * filter.frequencyHz / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val q = filter.q.coerceAtLeast(0.05)
        val alpha = sinW0 / (2.0 * q)
        var b0: Double
        var b1: Double
        var b2: Double
        var a0: Double
        var a1: Double
        var a2: Double
        when (filter.type) {
            "LSC", "LS" -> {
                val sqrtA2Alpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1) - (a - 1) * cosW0 + sqrtA2Alpha)
                b1 = 2 * a * ((a - 1) - (a + 1) * cosW0)
                b2 = a * ((a + 1) - (a - 1) * cosW0 - sqrtA2Alpha)
                a0 = (a + 1) + (a - 1) * cosW0 + sqrtA2Alpha
                a1 = -2 * ((a - 1) + (a + 1) * cosW0)
                a2 = (a + 1) + (a - 1) * cosW0 - sqrtA2Alpha
            }
            "HSC", "HS" -> {
                val sqrtA2Alpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1) + (a - 1) * cosW0 + sqrtA2Alpha)
                b1 = -2 * a * ((a - 1) + (a + 1) * cosW0)
                b2 = a * ((a + 1) + (a - 1) * cosW0 - sqrtA2Alpha)
                a0 = (a + 1) - (a - 1) * cosW0 + sqrtA2Alpha
                a1 = 2 * ((a - 1) - (a + 1) * cosW0)
                a2 = (a + 1) - (a - 1) * cosW0 - sqrtA2Alpha
            }
            else -> {
                b0 = 1 + alpha * a
                b1 = -2 * cosW0
                b2 = 1 - alpha * a
                a0 = 1 + alpha / a
                a1 = -2 * cosW0
                a2 = 1 - alpha / a
            }
        }
        b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0
        val w = 2.0 * PI * frequency / sampleRate
        val cos1 = cos(w)
        val sin1 = sin(w)
        val cos2 = cos(2 * w)
        val sin2 = sin(2 * w)
        val numRe = b0 + b1 * cos1 + b2 * cos2
        val numIm = -b1 * sin1 - b2 * sin2
        val denRe = 1.0 + a1 * cos1 + a2 * cos2
        val denIm = -a1 * sin1 - a2 * sin2
        val num = sqrt(numRe * numRe + numIm * numIm)
        val den = sqrt(denRe * denRe + denIm * denIm).coerceAtLeast(1e-12)
        return num / den
    }
}

object AutoEqParser {
    private val PREAMP = Regex("""^Preamp:\s*([+-]?[0-9.]+)\s*dB""", RegexOption.IGNORE_CASE)
    private val FILTER = Regex(
        """^Filter\s+\d+:\s+(ON|OFF)\s+([A-Za-z]+)\s+Fc\s+([0-9.]+)\s+Hz\s+Gain\s+([+-]?[0-9.]+)\s+dB(?:\s+Q\s+([0-9.]+))?""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(text: String): AutoEqProfile {
        var preamp: Float? = null
        val filters = ArrayList<AutoEqFilter>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            PREAMP.matchEntire(line)?.let { match ->
                preamp = match.groupValues[1].toFloatOrNull()
                return@let
            }
            val filterMatch = FILTER.matchEntire(line) ?: continue
            if (!filterMatch.groupValues[1].equals("ON", ignoreCase = true)) continue
            val type = filterMatch.groupValues[2].uppercase()
            if (type !in setOf("PK", "LSC", "LS", "HSC", "HS")) continue
            val frequency = filterMatch.groupValues[3].toDoubleOrNull() ?: continue
            val gain = filterMatch.groupValues[4].toDoubleOrNull() ?: continue
            val q = filterMatch.groupValues[5].toDoubleOrNull() ?: 0.707
            filters.add(AutoEqFilter(type, frequency, gain, q))
        }
        if (preamp == null && filters.isEmpty()) {
            error("Не найден формат AutoEQ ParametricEQ.txt")
        }
        val resolvedPreamp = preamp ?: run {
            val gains = AutoEqProfile(0f, filters).bandGainsDb()
            -max(0f, gains.maxOrNull() ?: 0f)
        }
        return AutoEqProfile(
            preampDb = resolvedPreamp.coerceIn(-12f, 0f),
            filters = filters,
        )
    }
}
