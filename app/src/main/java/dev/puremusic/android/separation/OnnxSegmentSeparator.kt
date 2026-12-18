package dev.puremusic.android.separation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer

/**
 * HTDemucs v4 из ONNX (экспорт StemSplit, MIT): вход `mix` (1, 2, 343980) float32, значения в [-1, 1],
 * выход `stems` (1, 4, 2, 343980) в порядке [dev.puremusic.android.domain.Stem.index].
 * Инференс идёт на CPU через onnxruntime-android.
 */
class OnnxSegmentSeparator(modelFile: File, threads: Int = 0) : SegmentRunner, Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val options = OrtSession.SessionOptions()
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        val count = if (threads > 0) threads else Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        options.setIntraOpNumThreads(count)
        options.setInterOpNumThreads(1)
        session = env.createSession(modelFile.absolutePath, options)
    }

    val inputNames: Set<String> get() = session.inputNames
    val outputNames: Set<String> get() = session.outputNames

    override fun separate(left: FloatArray, right: FloatArray): FloatArray {
        val segment = ChunkPlan.SEGMENT
        require(left.size >= segment && right.size >= segment) { "вход короче куска модели" }
        val mix = FloatArray(2 * segment)
        System.arraycopy(left, 0, mix, 0, segment)
        System.arraycopy(right, 0, mix, segment, segment)
        val output = FloatArray(4 * 2 * segment)
        val shape = longArrayOf(1, 2, segment.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(mix), shape).use { input ->
            session.run(mapOf(INPUT_NAME to input)).use { result ->
                val tensor = result.get(0) as? OnnxTensor
                    ?: error("модель не вернула выход «$OUTPUT_NAME»")
                val buffer = tensor.floatBuffer
                require(buffer.remaining() == output.size) {
                    "неожиданный размер выхода модели: ${buffer.remaining()}"
                }
                buffer.get(output)
            }
        }
        return output
    }

    override fun close() {
        runCatching { session.close() }
    }

    companion object {
        const val INPUT_NAME = "mix"
        const val OUTPUT_NAME = "stems"
    }
}
