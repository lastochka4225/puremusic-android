package dev.puremusic.android.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow

/** Источник стерео-кадров PCM (48 кГц): декодер слоя или предварительная обработка. */
interface PcmFrameSource {
    fun read(frames: Int, outL: FloatArray, outR: FloatArray): Int
}

/**
 * Потоковый сдвиг высоты тона без изменения длительности (гранулярный overlap-add).
 * Каждый кадр собирается из двух перекрывающихся зёрен с окном Ханна: чтение внутри
 * зерна идёт со скоростью [factor], а старты зёрен сдвигаются с обычной скоростью,
 * поэтому средний темп сохраняется, а высота тона умножается на [factor].
 */
class GranularPitchShifter(
    private val source: PcmFrameSource,
    semitones: Int,
) : PcmFrameSource {
    private val factor: Double = 2.0.pow(semitones / 12.0)
    private val bypass = semitones == 0 || abs(factor - 1.0) < 1e-9
    private val grain = 4096
    private val hop = grain / 2
    private val window = FloatArray(hop) { (0.5 - 0.5 * cos(2.0 * PI * it / grain)).toFloat() }
    private var bufL = FloatArray(65_536)
    private var bufR = FloatArray(65_536)
    private var startGlobal = 0L
    private var size = 0
    private var eof = false
    private var outFrame = 0L
    private val scratchL = FloatArray(8192)
    private val scratchR = FloatArray(8192)

    override fun read(frames: Int, outL: FloatArray, outR: FloatArray): Int {
        if (frames <= 0) return 0
        if (bypass) return source.read(frames, outL, outR)
        val historyMargin = hop * 2L
        dropBefore((outFrame - historyMargin).coerceAtLeast(0L))
        ensure(outFrame + frames + grain.toLong() * 2L)
        var produced = 0
        while (produced < frames) {
            val n = outFrame
            val k = n / hop
            val j = (n % hop).toInt()
            val w1 = window[j]
            val w2 = 1f - w1
            val pos1 = k.toDouble() * hop + j * factor
            var left = w1 * interpolate(bufL, pos1)
            var right = w1 * interpolate(bufR, pos1)
            if (k > 0L) {
                val local2 = j + hop
                val pos2 = (k - 1).toDouble() * hop + local2 * factor
                left += w2 * interpolate(bufL, pos2)
                right += w2 * interpolate(bufR, pos2)
            }
            outL[produced] = left
            outR[produced] = right
            outFrame++
            produced++
        }
        return produced
    }

    private fun dropBefore(global: Long) {
        if (global <= startGlobal) return
        val drop = (global - startGlobal).coerceAtMost(size.toLong()).toInt()
        if (drop <= 0) return
        if (drop >= hop || startGlobal + size >= bufL.size - 8192) {
            System.arraycopy(bufL, drop, bufL, 0, size - drop)
            System.arraycopy(bufR, drop, bufR, 0, size - drop)
            size -= drop
            startGlobal += drop
        }
    }

    private fun ensure(globalEndExclusive: Long) {
        val neededLong = (globalEndExclusive - startGlobal).coerceAtLeast(0L)
        if (neededLong > bufL.size) {
            val newSize = neededLong.coerceAtLeast(bufL.size * 2L).toInt()
            bufL = bufL.copyOf(newSize)
            bufR = bufR.copyOf(newSize)
        }
        val needed = neededLong.toInt()
        while (size < needed && !eof) {
            val want = minOf(scratchL.size, bufL.size - size)
            val got = source.read(want, scratchL, scratchR)
            if (got <= 0) {
                eof = true
                break
            }
            System.arraycopy(scratchL, 0, bufL, size, got)
            System.arraycopy(scratchR, 0, bufR, size, got)
            size += got
        }
    }

    private fun interpolate(buffer: FloatArray, position: Double): Float {
        if (position < 0.0) return 0f
        val base = floor(position).toLong()
        val fraction = (position - base).toFloat()
        val index = base - startGlobal
        if (index < 0L || index >= size) return 0f
        val i = index.toInt()
        val a = buffer[i]
        if (fraction <= 0f) return a
        val b = if (i + 1 < size) buffer[i + 1] else 0f
        return a + (b - a) * fraction
    }
}
