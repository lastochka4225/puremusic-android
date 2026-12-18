package dev.puremusic.android.separation

import kotlin.math.max
import kotlin.math.min

/**
 * План нарезки трека на куски модели HTDemucs (порт ChunkPlan из iOS Separation):
 * кусок 7,8 с (343 980 сэмплов 44,1 кГц), перекрытие 25 % (85 995), шаг 257 985.
 */
object ChunkPlan {
    const val SEGMENT = 343_980
    const val OVERLAP = SEGMENT / 4
    const val STRIDE = SEGMENT - OVERLAP

    data class Chunk(val index: Int, val start: Long, val length: Int)

    fun chunkCount(totalFrames: Long): Int {
        if (totalFrames <= 0L) return 0
        return max(1, ((totalFrames + STRIDE - 1) / STRIDE).toInt())
    }

    fun chunkAt(totalFrames: Long, index: Int): Chunk {
        require(totalFrames > 0L) { "пустой трек" }
        require(index in 0 until chunkCount(totalFrames)) { "индекс куска $index вне плана" }
        val start = index.toLong() * STRIDE
        val length = min(SEGMENT.toLong(), totalFrames - start).toInt()
        return Chunk(index, start, length)
    }

    fun chunks(totalFrames: Long): List<Chunk> {
        val count = chunkCount(totalFrames)
        return (0 until count).map { chunkAt(totalFrames, it) }
    }

    /**
     * Треугольное окно как в референсном `infer.py`: единицы в середине,
     * линейный подъём на первых [overlap] сэмплах (0→1) и спад на последних (1→0).
     */
    fun window(n: Int = SEGMENT, overlap: Int = OVERLAP): FloatArray {
        require(n > 0 && overlap > 0 && overlap * 2 <= n) { "нужно 2·overlap ≤ n" }
        val w = FloatArray(n) { 1f }
        for (j in 0 until overlap) {
            val fade = if (overlap == 1) 1f else j.toFloat() / (overlap - 1).toFloat()
            w[j] = fade
            w[n - overlap + j] = if (overlap == 1) 1f else (overlap - 1 - j).toFloat() / (overlap - 1).toFloat()
        }
        return w
    }
}
