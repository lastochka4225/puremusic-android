package dev.puremusic.android.separation

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Потоковый стерео-ресемплер с окном Ханна и sinc-ядром (полуширина [halfTaps] отсчётов):
 * декодированный звук любой частоты 44,1 кГц для HTDemucs. При совпадении частот — прозрачный
 * проход без фильтра. Память — окно истории + буфер блока.
 */
class StereoResampler(
    private val inRate: Int,
    private val outRate: Int = 44_100,
    private val halfTaps: Int = 16,
) {
    private val passthrough = inRate == outRate
    private var buffer = FloatArray(1 shl 16) // L,R чередуются: [l0,r0,l1,r1,…]
    private var bufferFrames = 0
    private var baseFrame = 0L // глобальный индекс первого кадра в buffer
    private var received = 0L // сколько реальных входных кадров пришло
    private var nextOut = 0.0 // позиция следующего выходного отсчёта в единицах входных кадров
    private val step = inRate.toDouble() / outRate.toDouble()

    /** Подаёт блок входа; результат отдаётся через [out] (может вызываться несколько раз за блок). */
    fun process(left: FloatArray, right: FloatArray, frames: Int, out: (FloatArray, FloatArray, Int) -> Unit) {
        if (frames <= 0) return
        if (passthrough) {
            out(left, right, frames)
            received += frames
            return
        }
        append(left, right, frames)
        received += frames
        emit(flush = false, out)
    }

    /** Завершает поток: доигрывает хвост нулями. */
    fun flush(out: (FloatArray, FloatArray, Int) -> Unit) {
        if (passthrough) return
        appendZeros(halfTaps)
        emit(flush = true, out)
    }

    private fun append(left: FloatArray, right: FloatArray, frames: Int) {
        ensureCapacity(bufferFrames + frames)
        var pos = bufferFrames * 2
        for (i in 0 until frames) {
            buffer[pos++] = left[i]
            buffer[pos++] = right[i]
        }
        bufferFrames += frames
    }

    private fun appendZeros(frames: Int) {
        ensureCapacity(bufferFrames + frames)
        var pos = bufferFrames * 2
        repeat(frames * 2) { buffer[pos++] = 0f }
        bufferFrames += frames
    }

    private fun ensureCapacity(frames: Int) {
        if (frames <= buffer.size / 2) return
        var cap = buffer.size / 2
        while (cap < frames) cap *= 2
        buffer = buffer.copyOf(cap * 2)
    }

    private fun emit(flush: Boolean, out: (FloatArray, FloatArray, Int) -> Unit) {
        if (bufferFrames <= 0) return
        // Пока справа от позиции есть halfTaps отсчётов (или это финальный слив).
        val limit = if (flush) received.toDouble() else received.toDouble() - halfTaps
        if (nextOut >= limit) return
        val maxOut = ((limit - nextOut) / step).toInt() + 4
        val outL = FloatArray(maxOut)
        val outR = FloatArray(maxOut)
        var produced = 0
        while (nextOut < limit && produced < maxOut) {
            val center = floor(nextOut).toLong()
            val frac = (nextOut - center).toFloat()
            var sumL = 0f
            var sumR = 0f
            for (k in (-halfTaps + 1)..halfTaps) {
                val rel = frac - k // расстояние от позиции выхода до входного отсчёта
                val w = windowWeight(rel)
                if (w == 0f) continue
                val local = center + k - baseFrame
                if (local < 0L || local >= bufferFrames.toLong()) continue
                val h = sinc(rel) * w
                val p = (local * 2).toInt()
                sumL += buffer[p] * h
                sumR += buffer[p + 1] * h
            }
            outL[produced] = sumL
            outR[produced] = sumR
            produced++
            nextOut += step
        }
        if (produced > 0) out(outL, outR, produced)
        // Отбрасываем историю левее нужного окна.
        val keepFrom = floor(nextOut).toLong() - halfTaps + 1
        val drop = (keepFrom - baseFrame).coerceAtLeast(0L).coerceAtMost(bufferFrames.toLong()).toInt()
        if (drop > 0) {
            if (drop >= bufferFrames) {
                bufferFrames = 0
            } else {
                System.arraycopy(buffer, drop * 2, buffer, 0, (bufferFrames - drop) * 2)
                bufferFrames -= drop
            }
            baseFrame += drop
        }
    }

    private fun windowWeight(rel: Float): Float {
        val x = abs(rel) / halfTaps.toFloat()
        if (x >= 1f) return 0f
        return 0.5f * (1f + cos(PI.toFloat() * x))
    }

    private fun sinc(x: Float): Float {
        if (x == 0f) return 1f
        val px = PI.toFloat() * x
        return sin(px) / px
    }
}
