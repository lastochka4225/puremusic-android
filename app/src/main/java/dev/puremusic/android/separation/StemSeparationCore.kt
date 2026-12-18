package dev.puremusic.android.separation

import dev.puremusic.android.domain.Stem
import dev.puremusic.android.domain.StemMix
import java.io.File

/** Источник стерео-входа для разделителя (кадры читаются с произвольной позиции). */
interface StereoPcmSource {
    val frames: Long
    /** Читает до [count] кадров с [start] в [left]/[right] с индекса 0; возвращает число прочитанных кадров. */
    fun read(start: Long, count: Int, left: FloatArray, right: FloatArray): Int
}

/** Массив-источник для тестов. */
class ArrayPcmSource(private val left: FloatArray, private val right: FloatArray) : StereoPcmSource {
    override val frames: Long get() = left.size.toLong()
    override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray): Int {
        if (start >= frames) return 0
        val n = minOf(count.toLong(), frames - start).toInt()
        System.arraycopy(this.left, start.toInt(), left, 0, n)
        System.arraycopy(this.right, start.toInt(), right, 0, n)
        return n
    }
}

/**
 * Один прогон модели HTDemucs на кусок 7,8 с: вход стерео ([left], [right] по [ChunkPlan.SEGMENT]),
 * выход — 4 стема × 2 канала × [ChunkPlan.SEGMENT] в порядке [Stem.index],
 * раскладка `[stem][channel][sample]`.
 */
fun interface SegmentRunner {
    fun separate(left: FloatArray, right: FloatArray): FloatArray
}

/**
 * Потоковое разделение: куски по [ChunkPlan], треугольное окно, перекрытие 25 %,
 * запись 4 стемов в WAV PCM16 44,1 кГц в [outDir]. Память — один кусок выхода (~11 МБ)
 * плюс хвост перекрытия; результат пишется по мере готовности.
 */
object StemSeparationCore {
    const val SAMPLE_RATE = StemMix.SAMPLE_RATE

    class Result(val frames: Long, val stemFiles: Map<Stem, File>)

    fun separate(
        source: StereoPcmSource,
        runner: SegmentRunner,
        outDir: File,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result {
        require(source.frames > 0L) { "пустой трек" }
        outDir.mkdirs()
        val total = source.frames
        val chunks = ChunkPlan.chunks(total)
        val window = ChunkPlan.window()
        val overlap = ChunkPlan.OVERLAP
        val stride = ChunkPlan.STRIDE
        val segment = ChunkPlan.SEGMENT
        val stemCount = Stem.entries.size
        val left = FloatArray(segment)
        val right = FloatArray(segment)

        val writers = Stem.entries.associateWith { stem ->
            Pcm16WavWriter(File(outDir, stem.fileName), SAMPLE_RATE, channels = 2)
        }
        // Хвост предыдущего куска: значение × окно и вес (для перекрытия со следующим куском).
        val pending = Array(stemCount) { FloatArray(overlap * 2) }
        var pendingWeight = FloatArray(overlap)
        var pendingFrames = 0

        fun finalize(value: Float, weight: Float): Float =
            if (weight <= 1e-8f) 0f else value / weight

        try {
            for (chunk in chunks) {
                if (isCancelled()) throw kotlinx.coroutines.CancellationException("Разделение отменено")
                val clen = chunk.length
                left.fill(0f)
                right.fill(0f)
                source.read(chunk.start, clen, left, right)
                val stems = runner.separate(left, right)
                require(stems.size == stemCount * 2 * segment) { "неверный размер выхода модели" }

                val headLen = minOf(overlap, clen)
                val hasTail = clen > stride
                val tailStartT = maxOf(headLen, stride)
                val isLast = chunk.index == chunks.lastIndex
                // Вес головы берём из хвоста предыдущего куска до того, как перезапишем его.
                val headWeight = if (pendingFrames > 0) pendingWeight.copyOf(pendingFrames) else null
                val newWeight = if (hasTail && !isLast) FloatArray(overlap) else null

                for (stem in Stem.entries) {
                    val writer = writers.getValue(stem)
                    val lOff = stem.index * 2 * segment
                    val rOff = lOff + segment

                    // Голова: [0, headLen) — склейка с хвостом предыдущего куска.
                    for (t in 0 until headLen) {
                        val w = window[t]
                        val curL = stems[lOff + t] * w
                        val curR = stems[rOff + t] * w
                        val p = t * 2
                        if (headWeight != null && t < pendingFrames) {
                            val wSum = headWeight[t] + w
                            val pendL = pending[stem.index][p]
                            val pendR = pending[stem.index][p + 1]
                            writer.writeFrame(finalize(pendL + curL, wSum), finalize(pendR + curR, wSum))
                        } else {
                            writer.writeFrame(finalize(curL, w), finalize(curR, w))
                        }
                    }
                    // Середина: [headLen, min(clen, stride)) — вес 1.
                    val midEnd = minOf(clen, stride)
                    for (t in headLen until midEnd) {
                        writer.writeFrame(stems[lOff + t], stems[rOff + t])
                    }
                    // Хвост: [stride, clen) — копим под перекрытие или финализируем на последнем куске.
                    if (hasTail) {
                        if (isLast) {
                            for (t in tailStartT until clen) {
                                val w = window[t]
                                writer.writeFrame(
                                    finalize(stems[lOff + t] * w, w),
                                    finalize(stems[rOff + t] * w, w),
                                )
                            }
                        } else {
                            var j = 0
                            for (t in tailStartT until clen) {
                                val w = window[t]
                                pending[stem.index][j * 2] = stems[lOff + t] * w
                                pending[stem.index][j * 2 + 1] = stems[rOff + t] * w
                                newWeight?.set(j, w)
                                j++
                            }
                        }
                    }
                }
                if (newWeight != null) {
                    pendingWeight = newWeight
                    pendingFrames = window.size.let { minOf(overlap, clen - tailStartT) }
                } else {
                    pendingFrames = 0
                }
                onProgress((chunk.index + 1).toFloat() / chunks.size.toFloat())
            }
        } finally {
            writers.values.forEach { runCatching { it.close() } }
        }
        return Result(total, writers.keys.associateWith { File(outDir, it.fileName) })
    }
}
