package dev.puremusic.android

import dev.puremusic.android.separation.ChunkPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StemChunkPlanTest {
    private val segment = ChunkPlan.SEGMENT
    private val overlap = ChunkPlan.OVERLAP
    private val stride = ChunkPlan.STRIDE

    @Test
    fun chunkCountMatchesStrideCeil() {
        assertEquals(0, ChunkPlan.chunkCount(0))
        assertEquals(1, ChunkPlan.chunkCount(1))
        assertEquals(1, ChunkPlan.chunkCount(stride.toLong()))
        assertEquals(2, ChunkPlan.chunkCount(stride + 1L))
        // Один полный сегмент шире шага, значит по плану это два куска (второй добирает хвост).
        assertEquals(2, ChunkPlan.chunkCount(segment.toLong()))
        assertEquals(2, ChunkPlan.chunkCount(segment + 1L))
        assertEquals(2, ChunkPlan.chunkCount(stride * 2L))
        assertEquals(3, ChunkPlan.chunkCount(stride * 2L + 1L))
        assertEquals("7.8 s at 44.1 kHz", 343_980, segment)
        assertEquals(segment / 4, overlap)
        assertEquals(segment - overlap, stride)
    }

    @Test
    fun chunksCoverTrackAndOverlapByQuarter() {
        val total = segment * 2L + 10_000L
        val chunks = ChunkPlan.chunks(total)
        assertEquals(ChunkPlan.chunkCount(total), chunks.size)
        assertEquals(0L, chunks.first().start)
        for (i in 0 until chunks.lastIndex) {
            assertEquals(segment, chunks[i].length)
            assertEquals(chunks[i].start + stride, chunks[i + 1].start)
            val end = chunks[i].start + chunks[i].length
            assertEquals(overlap.toLong(), end - chunks[i + 1].start)
        }
        val last = chunks.last()
        assertEquals(total, last.start + last.length)
        assertTrue(last.length <= segment)
        // Каждый кадр покрыт хотя бы одним куском.
        for (frame in listOf(0L, overlap.toLong(), stride.toLong(), total - 1, total / 2)) {
            assertTrue(chunks.any { frame >= it.start && frame < it.start + it.length })
        }
    }

    @Test
    fun windowIsSymmetricAndSumsToOneOverLap() {
        val w = ChunkPlan.window()
        assertEquals(segment, w.size)
        assertEquals(0f, w[0], 1e-6f)
        assertEquals(1f, w[overlap], 1e-6f)
        assertEquals(1f, w[segment - overlap - 1], 1e-6f)
        assertEquals(0f, w[segment - 1], 1e-6f)
        for (t in overlap until segment - overlap) assertEquals(1f, w[t], 1e-6f)
        for (j in 0 until overlap) {
            val head = w[j]
            val tail = w[segment - overlap + j]
            assertEquals(1f, head + tail, 1e-5f)
            // Подъём слева, спад справа.
            assertEquals(w[segment - 1 - j], head, 1e-5f)
        }
    }

    @Test
    fun shortTrackGetsSinglePaddedChunk() {
        val chunks = ChunkPlan.chunks(95_000)
        assertEquals(1, chunks.size)
        assertEquals(0L, chunks[0].start)
        assertEquals(95_000, chunks[0].length)
    }

    @Test
    fun outOfRangeChunkIsRejected() {
        val error = runCatching { ChunkPlan.chunkAt(100_000, 1) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
