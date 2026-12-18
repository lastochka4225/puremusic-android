package dev.puremusic.android.audio

import dev.puremusic.android.domain.Stem
import dev.puremusic.android.domain.StemMix
import dev.puremusic.android.domain.StemSet
import dev.puremusic.android.domain.TrackStyle
import dev.puremusic.android.separation.Pcm16WavReader
import dev.puremusic.android.separation.Pcm16WavWriter
import java.io.File

/**
 * Версии на стемах («Минус» и «Акапелла»): сумма четырёх стемов с гейнами
 * из [StemMix] — вокал и музыка миксуются независимо. Выход — WAV PCM16 стерео 44,1 кГц.
 * Потоково, в памяти — блоки по 8 192 кадра.
 */
object StemStyleRenderer {
    data class Rendered(val file: File, val durationMs: Long)

    private const val BLOCK = 8_192

    fun render(
        stems: StemSet,
        style: TrackStyle,
        intensity: Float,
        outputDir: File,
        onProgress: (Float) -> Unit = {},
    ): Rendered {
        val gains = StemMix.gains(style, intensity)
            ?: error("${style.title}: стиль не на стемах")
        outputDir.mkdirs()
        val output = File(outputDir, "render_${style.id}_${System.currentTimeMillis()}.wav")
        val readers = Stem.entries.associateWith { Pcm16WavReader(stems.file(it)) }
        val total = stems.frames
        val left = Array(Stem.entries.size) { FloatArray(BLOCK) }
        val right = Array(Stem.entries.size) { FloatArray(BLOCK) }
        val mixL = FloatArray(BLOCK)
        val mixR = FloatArray(BLOCK)
        val writer = Pcm16WavWriter(output, stems.sampleRate, channels = 2)
        try {
            var position = 0L
            while (position < total) {
                val want = minOf(BLOCK.toLong(), total - position).toInt()
                var frames = 0
                for (stem in Stem.entries) {
                    val n = readers.getValue(stem).read(left[stem.index], right[stem.index], want)
                    if (n > frames) frames = n
                }
                if (frames == 0) break
                for (i in 0 until frames) {
                    var l = 0f
                    var r = 0f
                    for (stem in Stem.entries) {
                        val g = StemMix.gainFor(gains, stem)
                        if (g <= 0f) continue
                        l += left[stem.index][i] * g
                        r += right[stem.index][i] * g
                    }
                    mixL[i] = l
                    mixR[i] = r
                }
                writer.writeBlock(mixL, mixR, frames)
                position += frames
                onProgress((position.toFloat() / total.toFloat()).coerceIn(0f, 1f))
            }
        } finally {
            runCatching { writer.close() }
            readers.values.forEach { runCatching { it.close() } }
        }
        return Rendered(output, total * 1000L / stems.sampleRate)
    }
}
