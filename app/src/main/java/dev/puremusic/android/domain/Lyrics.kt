package dev.puremusic.android.domain

data class LyricLine(val timeMs: Long, val text: String)

object Lrc {
    private val stamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<LyricLine> {
        val shift = offset.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return text.lineSequence().flatMap { row ->
            val tags = stamp.findAll(row).toList()
            val words = row.replace(stamp, "").trim()
            tags.asSequence().map { tag ->
                val fraction = tag.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0
                LyricLine((tag.groupValues[1].toLong() * 60000 + tag.groupValues[2].toLong() * 1000 + fraction + shift).coerceAtLeast(0), words)
            }
        }.sortedBy { it.timeMs }.toList()
    }

    /** Last timestamp at or before the audible position; empty rows mark instrumental gaps. */
    fun activeIndex(lines: List<LyricLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) low = mid + 1 else high = mid
        }
        return low - 1
    }
}
