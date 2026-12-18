package dev.puremusic.android.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class AudioAnalysisResult(
    val bpm: Int?,
    val keyName: String?,
    val camelot: String?,
    val loudnessDb: Float,
    val peakDb: Float,
    val lufs: Float = -120f,
    val truePeakDb: Float = -120f,
    val beatPeriodMs: Long? = null,
    val beatOffsetMs: Long? = null,
    val beatTimesMs: List<Long> = emptyList(),
    val downbeatPhase: Int = 0,
    val meter: Int = 4,
    val downbeatConfidence: Float = 0f,
    val analyzedDurationMs: Long = 0,
    val energySections: List<EnergySection> = emptyList(),
)

data class BeatGrid(
    val periodMs: Long,
    val offsetMs: Long,
    val beatsMs: List<Long>,
    val downbeatPhase: Int = 0,
    val meter: Int = 4,
    val downbeatConfidence: Float = 0f,
) {
    private val normalizedPhase: Int
        get() = if (meter <= 0) 0 else ((downbeatPhase % meter) + meter) % meter

    /** First beat of each bar using [downbeatPhase] and [meter]. */
    val downbeatsMs: List<Long>
        get() {
            if (meter <= 0 || beatsMs.isEmpty()) return emptyList()
            val phase = normalizedPhase
            return beatsMs.filterIndexed { index, _ -> index >= phase && (index - phase) % meter == 0 }
        }

    /** Index of the last beat at or before [positionMs], clamped to the grid. */
    fun beatIndexAt(positionMs: Long): Int {
        if (beatsMs.isEmpty()) return -1
        var low = 0
        var high = beatsMs.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (beatsMs[mid] <= positionMs) low = mid + 1 else high = mid
        }
        return (low - 1).coerceIn(0, beatsMs.lastIndex)
    }

    fun nearestBeatMs(positionMs: Long): Long? = nearest(beatsMs, positionMs)

    fun nearestDownbeatMs(positionMs: Long): Long? = nearest(downbeatsMs, positionMs)

    private fun nearest(values: List<Long>, positionMs: Long): Long? {
        if (values.isEmpty()) return null
        var low = 0
        var high = values.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (values[mid] < positionMs) low = mid + 1 else high = mid
        }
        val right = values.getOrNull(low)
        val left = values.getOrNull(low - 1)
        return when {
            left == null -> right
            right == null -> left
            positionMs - left <= right - positionMs -> left
            else -> right
        }
    }
}

data class EnergySection(
    val startMs: Long,
    val endMs: Long,
    val levelDb: Float,
)

/**
 * Platform-independent analysis of mono PCM samples (first ~60 seconds is enough).
 * BPM is estimated from the onset-flux autocorrelation; tonality from a Goertzel
 * chromagram matched against Krumhansl major/minor profiles. These are best-effort
 * estimates, not a replacement for a full MIR pipeline.
 */
object AudioAnalysis {
    private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    private val MAJOR_CAMELOT = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
    private val MINOR_CAMELOT = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)
    private const val DEFAULT_METER = 4
    private const val MAX_BEAT_GRID_ENTRIES = 6_000
    private const val MAX_CHROMA_FRAMES = 360
    private const val DOWNBEAT_WINDOW_MS = 140

    fun analyze(samples: FloatArray, sampleRate: Int): AudioAnalysisResult {
        val (loudness, peak) = measureLevels(samples)
        val bpm = estimateBpm(samples, sampleRate)
        val chroma = computeChroma(samples, sampleRate)
        val (key, camelot) = detectKey(chroma) ?: (null to null)
        val grid = estimateBeatGrid(samples, sampleRate, bpm)
        val sections = computeEnergySections(samples, sampleRate)
        return AudioAnalysisResult(
            bpm = bpm,
            keyName = key,
            camelot = camelot,
            loudnessDb = loudness,
            peakDb = peak,
            lufs = integratedLufs(samples, sampleRate),
            truePeakDb = truePeakDb(samples),
            beatPeriodMs = grid?.periodMs,
            beatOffsetMs = grid?.offsetMs,
            beatTimesMs = grid?.beatsMs.orEmpty(),
            downbeatPhase = grid?.downbeatPhase ?: 0,
            meter = grid?.meter ?: DEFAULT_METER,
            downbeatConfidence = grid?.downbeatConfidence ?: 0f,
            analyzedDurationMs = if (sampleRate > 0) samples.size.toLong() * 1000L / sampleRate else 0L,
            energySections = sections,
        )
    }

    fun measureLevels(samples: FloatArray): Pair<Float, Float> {
        if (samples.isEmpty()) return -120f to -120f
        var sumSquares = 0.0
        var peak = 0.0
        for (sample in samples) {
            val value = sample.toDouble()
            sumSquares += value * value
            peak = max(peak, abs(value))
        }
        val rms = sqrt(sumSquares / samples.size)
        return db(rms).toFloat() to db(peak).toFloat()
    }

    private fun db(value: Double): Double = 20.0 * log10(max(value, 1e-6))

    private data class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    private fun kWeighting(sampleRate: Double): Pair<Biquad, Biquad> {
        // ITU-R BS.1770 K-weighting: high shelf + RLB high-pass (pyloudnorm formulation).
        val f0Shelf = 1681.974450955533
        val gainShelf = 3.999843853973347
        val qShelf = 0.7071752369554196
        val kShelf = kotlin.math.tan(PI * f0Shelf / sampleRate)
        val vh = 10.0.pow(gainShelf / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0Shelf = 1.0 + kShelf / qShelf + kShelf * kShelf
        val shelf = Biquad(
            b0 = (vh + vb * kShelf / qShelf + kShelf * kShelf) / a0Shelf,
            b1 = 2.0 * (kShelf * kShelf - vh) / a0Shelf,
            b2 = (vh - vb * kShelf / qShelf + kShelf * kShelf) / a0Shelf,
            a1 = 2.0 * (kShelf * kShelf - 1.0) / a0Shelf,
            a2 = (1.0 - kShelf / qShelf + kShelf * kShelf) / a0Shelf,
        )
        val f0HighPass = 38.13547087602444
        val qHighPass = 0.5003270373238773
        val kHighPass = kotlin.math.tan(PI * f0HighPass / sampleRate)
        val a0HighPass = 1.0 + kHighPass / qHighPass + kHighPass * kHighPass
        val highPass = Biquad(
            b0 = 1.0 / a0HighPass,
            b1 = -2.0 / a0HighPass,
            b2 = 1.0 / a0HighPass,
            a1 = 2.0 * (kHighPass * kHighPass - 1.0) / a0HighPass,
            a2 = (1.0 - kHighPass / qHighPass + kHighPass * kHighPass) / a0HighPass,
        )
        return shelf to highPass
    }

    private fun applyBiquad(input: DoubleArray, filter: Biquad): DoubleArray {
        val output = DoubleArray(input.size)
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
        for (i in input.indices) {
            val x = input[i]
            val y = filter.b0 * x + filter.b1 * x1 + filter.b2 * x2 - filter.a1 * y1 - filter.a2 * y2
            output[i] = y
            x2 = x1; x1 = x; y2 = y1; y1 = y
        }
        return output
    }

    /** Integrated loudness (LUFS) per ITU-R BS.1770 / EBU R128 gating (400 ms blocks, 100 ms hop). */
    fun integratedLufs(samples: FloatArray, sampleRate: Int): Float {
        if (samples.isEmpty() || sampleRate <= 0) return -120f
        val raw = DoubleArray(samples.size) { samples[it].toDouble() }
        val (shelf, highPass) = kWeighting(sampleRate.toDouble())
        val weighted = applyBiquad(applyBiquad(raw, shelf), highPass)
        val blockSize = max(1, (sampleRate * 0.4).toInt())
        val hopSize = max(1, (sampleRate * 0.1).toInt())
        if (weighted.size < blockSize) {
            return loudnessOfMeanSquare(weighted.fold(0.0) { acc, v -> acc + v * v } / weighted.size.coerceAtLeast(1))
        }
        val blockPowers = ArrayList<Double>()
        var start = 0
        while (start + blockSize <= weighted.size) {
            var sum = 0.0
            for (i in start until start + blockSize) sum += weighted[i] * weighted[i]
            blockPowers.add(sum / blockSize)
            start += hopSize
        }
        if (blockPowers.isEmpty()) return -120f
        val absoluteGated = blockPowers.filter { loudnessOfMeanSquare(it) > -70.0 }
        if (absoluteGated.isEmpty()) return -120f
        val absoluteLoudness = loudnessOfMeanSquare(absoluteGated.average())
        val relativeGate = absoluteLoudness - 10.0
        val gated = absoluteGated.filter { loudnessOfMeanSquare(it) > relativeGate }
        if (gated.isEmpty()) return absoluteLoudness
        return loudnessOfMeanSquare(gated.average())
    }

    private fun loudnessOfMeanSquare(meanSquare: Double): Float =
        (-0.691 + 10.0 * log10(max(meanSquare, 1e-12))).coerceAtLeast(-120.0).toFloat()

    /** Approximate inter-sample true peak (4× linear oversampling estimate). */
    fun truePeakDb(samples: FloatArray): Float {
        if (samples.isEmpty()) return -120f
        var peak = 0.0
        for (i in samples.indices) {
            val a = samples[i].toDouble()
            peak = max(peak, abs(a))
            if (i + 1 < samples.size) {
                val b = samples[i + 1].toDouble()
                for (step in 1..3) {
                    val fraction = step / 4.0
                    val interpolated = a + (b - a) * fraction
                    peak = max(peak, abs(interpolated))
                }
            }
        }
        return db(peak).toFloat().coerceAtLeast(-120f)
    }

    fun estimateBpm(samples: FloatArray, sampleRate: Int): Int? {
        if (sampleRate <= 0 || samples.size < sampleRate * 4) return null
        val hop = max(1, sampleRate / 43)
        val frameCount = samples.size / hop
        if (frameCount < 32) return null
        val flux = DoubleArray(frameCount)
        var previous = 0.0
        for (frame in 0 until frameCount) {
            var sum = 0.0
            val start = frame * hop
            for (i in 0 until hop) {
                val v = samples[start + i].toDouble()
                sum += v * v
            }
            val rms = sqrt(sum / hop)
            flux[frame] = max(0.0, rms - previous)
            previous = rms
        }
        var mean = 0.0
        for (v in flux) mean += v
        mean /= flux.size
        for (i in flux.indices) flux[i] -= mean

        val envelopeRate = sampleRate.toDouble() / hop
        val minLag = max(1, floor(60.0 * envelopeRate / 200.0).toInt())
        val maxLag = ceil(60.0 * envelopeRate / 60.0).toInt().coerceAtMost(frameCount / 2)
        if (maxLag <= minLag) return null
        val corr = DoubleArray(maxLag + 2)
        for (lag in minLag - 1..min(maxLag + 1, frameCount - 1)) {
            if (lag < 1) continue
            var sum = 0.0
            val count = frameCount - lag
            for (i in 0 until count) sum += flux[i] * flux[i + lag]
            corr[lag] = sum / count
        }
        var bestLag = minLag
        var best = Double.NEGATIVE_INFINITY
        for (lag in minLag..maxLag) {
            if (corr[lag] > best) {
                best = corr[lag]
                bestLag = lag
            }
        }
        if (best <= 0.0) return null
        var refined = bestLag.toDouble()
        if (bestLag - 1 >= 1 && bestLag + 1 <= maxLag) {
            val left = corr[bestLag - 1]
            val center = corr[bestLag]
            val right = corr[bestLag + 1]
            val denominator = left - 2 * center + right
            if (abs(denominator) > 1e-12) {
                refined += (0.5 * (left - right) / denominator).coerceIn(-0.5, 0.5)
            }
        }
        var bpm = 60.0 * envelopeRate / refined
        // Resolve common octave ambiguity: prefer the 80–180 BPM range.
        while (bpm in 1.0..79.9) bpm *= 2.0
        while (bpm > 180.0) bpm /= 2.0
        if (bpm !in 50.0..220.0) return null
        return bpm.roundToInt()
    }

    fun computeChroma(samples: FloatArray, sampleRate: Int): DoubleArray {
        val chroma = DoubleArray(12)
        if (samples.isEmpty() || sampleRate <= 0) return chroma
        val frameSize = 2048
        val span = samples.size - frameSize
        if (span < 0) return chroma
        // Sample frames evenly across the entire recording instead of only its first 30 seconds.
        val hop = max(1024, span / MAX_CHROMA_FRAMES)
        val window = DoubleArray(frameSize) { 0.5 - 0.5 * cos(2.0 * Math.PI * it / (frameSize - 1)) }
        val notes = buildList {
            for (midi in 48..83) {
                val freq = 440.0 * 2.0.pow((midi - 69) / 12.0)
                if (freq < sampleRate / 2.0) add((midi % 12) to freq)
            }
        }
        var start = 0
        while (start + frameSize <= samples.size) {
            for ((pitchClass, freq) in notes) {
                val coefficient = 2.0 * cos(2.0 * Math.PI * freq / sampleRate)
                var s1 = 0.0
                var s2 = 0.0
                for (i in 0 until frameSize) {
                    val s0 = samples[start + i] * window[i] + coefficient * s1 - s2
                    s2 = s1
                    s1 = s0
                }
                val power = (s1 * s1 + s2 * s2 - coefficient * s1 * s2).coerceAtLeast(0.0)
                chroma[pitchClass] += power
            }
            start += hop
        }
        return chroma
    }

    fun detectKey(chroma: DoubleArray): Pair<String, String>? {
        if (chroma.size != 12) return null
        val total = chroma.sum()
        if (total <= 1e-9) return null
        val normalized = DoubleArray(12) { chroma[it] / total }
        var bestScore = Double.NEGATIVE_INFINITY
        var bestRoot = 0
        var bestMajor = true
        for (root in 0 until 12) {
            for (major in listOf(true, false)) {
                val profile = if (major) MAJOR_PROFILE else MINOR_PROFILE
                val rotated = DoubleArray(12) { index -> profile[((index - root) % 12 + 12) % 12] }
                val score = correlation(normalized, rotated)
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = root
                    bestMajor = major
                }
            }
        }
        val keyName = "${NOTE_NAMES[bestRoot]} ${if (bestMajor) "maj" else "min"}"
        val camelot = (if (bestMajor) MAJOR_CAMELOT[bestRoot] else MINOR_CAMELOT[bestRoot]).toString() +
            (if (bestMajor) "B" else "A")
        return keyName to camelot
    }

    fun estimateBeatGrid(samples: FloatArray, sampleRate: Int, bpm: Int?): BeatGrid? {
        if (bpm == null || bpm <= 0 || sampleRate <= 0) return null
        val hop = max(1, sampleRate / 43)
        val frameCount = samples.size / hop
        if (frameCount < 16) return null
        val flux = DoubleArray(frameCount)
        var previous = 0.0
        for (frame in 0 until frameCount) {
            var sum = 0.0
            val start = frame * hop
            for (i in 0 until hop) {
                val v = samples[start + i].toDouble()
                sum += v * v
            }
            val rms = sqrt(sum / hop)
            flux[frame] = max(0.0, rms - previous)
            previous = rms
        }
        val envelopeRate = sampleRate.toDouble() / hop
        val periodFrames = 60.0 * envelopeRate / bpm
        if (periodFrames < 1.0 || periodFrames >= frameCount) return null
        var bestOffsetF = 0.0
        var bestScore = Double.NEGATIVE_INFINITY
        val steps = (periodFrames * 2.0).roundToInt().coerceAtLeast(1)
        for (step in 0 until steps) {
            val offset = step / 2.0
            var sum = 0.0
            var count = 0
            var position = offset
            while (position < frameCount) {
                val index = position.roundToInt()
                if (index in flux.indices) {
                    sum += flux[index]
                    count++
                }
                position += periodFrames
            }
            val score = if (count == 0) 0.0 else sum / count
            if (score > bestScore) {
                bestScore = score
                bestOffsetF = offset
            }
        }
        if (bestScore <= 0.0) return null
        val periodMsDouble = 60_000.0 / bpm
        val offsetMs = (bestOffsetF * hop * 1000.0 / sampleRate).roundToLong()
        val durationMs = samples.size * 1000L / sampleRate
        val beats = ArrayList<Long>()
        var t = offsetMs.toDouble()
        while (t < durationMs && beats.size < MAX_BEAT_GRID_ENTRIES) {
            beats.add(t.roundToLong())
            t += periodMsDouble
        }
        if (beats.isEmpty()) return null
        val (downbeatPhase, downbeatConfidence) = estimateDownbeat(samples, sampleRate, beats)
        return BeatGrid(
            periodMs = periodMsDouble.roundToLong(),
            offsetMs = offsetMs,
            beatsMs = beats,
            downbeatPhase = downbeatPhase,
            meter = DEFAULT_METER,
            downbeatConfidence = downbeatConfidence,
        )
    }

    /**
     * Finds the beat phase within the bar with the strongest low-frequency accent.
     * Returns the phase (0..meter-1) and a 0..1 confidence derived from how far the
     * winning phase stands above the average of all phases.
     */
    fun estimateDownbeat(
        samples: FloatArray,
        sampleRate: Int,
        beatsMs: List<Long>,
        meter: Int = DEFAULT_METER,
    ): Pair<Int, Float> {
        if (meter <= 1 || beatsMs.size < meter * 2 || sampleRate <= 0) return 0 to 0f
        val frameSamples = max(1, sampleRate / 100)
        val frameCount = samples.size / frameSamples
        if (frameCount < 4) return 0 to 0f
        val alpha = 1.0 - exp(-2.0 * PI * 120.0 / sampleRate)
        val bassEnergy = DoubleArray(frameCount)
        var low = 0.0
        for (frame in 0 until frameCount) {
            var sum = 0.0
            val start = frame * frameSamples
            for (i in 0 until frameSamples) {
                low += alpha * (samples[start + i].toDouble() - low)
                sum += low * low
            }
            bassEnergy[frame] = sum / frameSamples
        }
        val sums = DoubleArray(meter)
        val counts = IntArray(meter)
        val windowFrames = DOWNBEAT_WINDOW_MS / 10
        for ((index, beatMs) in beatsMs.withIndex()) {
            val phase = index % meter
            val start = (beatMs / 10).toInt().coerceIn(0, frameCount - 1)
            val end = (start + windowFrames).coerceAtMost(frameCount - 1)
            var sum = 0.0
            var n = 0
            for (frame in start..end) {
                sum += bassEnergy[frame]
                n++
            }
            if (n > 0) {
                sums[phase] += sum / n
                counts[phase]++
            }
        }
        val averages = DoubleArray(meter) { if (counts[it] > 0) sums[it] / counts[it] else 0.0 }
        var bestPhase = 0
        var bestValue = Double.NEGATIVE_INFINITY
        var secondValue = Double.NEGATIVE_INFINITY
        for (phase in 0 until meter) {
            val value = averages[phase]
            if (value > bestValue) {
                secondValue = bestValue
                bestValue = value
                bestPhase = phase
            } else if (value > secondValue) {
                secondValue = value
            }
        }
        val confidence = if (bestValue > 1e-12 && secondValue.isFinite()) {
            ((bestValue - secondValue) / bestValue).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        return bestPhase to confidence.toFloat()
    }

    fun computeEnergySections(samples: FloatArray, sampleRate: Int, sectionSeconds: Int = 15): List<EnergySection> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val sectionLength = max(1, sampleRate * sectionSeconds.coerceAtLeast(1))
        val result = ArrayList<EnergySection>()
        var start = 0
        while (start < samples.size) {
            val end = min(samples.size, start + sectionLength)
            val slice = samples.copyOfRange(start, end)
            val (levelDb, _) = measureLevels(slice)
            result.add(
                EnergySection(
                    startMs = start * 1000L / sampleRate,
                    endMs = end * 1000L / sampleRate,
                    levelDb = levelDb,
                ),
            )
            start = end
        }
        return result
    }

    fun encodeEnergySections(sections: List<EnergySection>): String =
        sections.joinToString(";") { "${it.startMs}:${it.endMs}:${it.levelDb}" }

    fun decodeEnergySections(raw: String): List<EnergySection> {
        if (raw.isBlank()) return emptyList()
        return raw.split(';').mapNotNull { part ->
            val fields = part.split(':')
            if (fields.size != 3) return@mapNotNull null
            val start = fields[0].toLongOrNull() ?: return@mapNotNull null
            val end = fields[1].toLongOrNull() ?: return@mapNotNull null
            val level = fields[2].toFloatOrNull() ?: return@mapNotNull null
            EnergySection(start, end, level)
        }
    }

    fun encodeBeatTimes(beats: List<Long>): String = beats.joinToString(",")

    fun decodeBeatTimes(raw: String): List<Long> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',').mapNotNull { part -> part.trim().toLongOrNull() }.filter { it >= 0L }
    }

    private fun correlation(a: DoubleArray, b: DoubleArray): Double {
        val meanA = a.average()
        val meanB = b.average()
        var numerator = 0.0
        var denominatorA = 0.0
        var denominatorB = 0.0
        for (i in a.indices) {
            val da = a[i] - meanA
            val db = b[i] - meanB
            numerator += da * db
            denominatorA += da * da
            denominatorB += db * db
        }
        val denominator = sqrt(denominatorA * denominatorB)
        return if (denominator <= 1e-12) 0.0 else numerator / denominator
    }
}
