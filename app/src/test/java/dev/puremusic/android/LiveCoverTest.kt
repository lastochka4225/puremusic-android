package dev.puremusic.android

import dev.puremusic.android.domain.CoverMeter
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class LiveCoverTest {
    @Test fun `silence never creates motion`() {
        val meter = CoverMeter(48000)
        var level = 0f
        repeat(48000) { meter.sample(0.0)?.let { level = it.bass } }
        assertEquals(0f, level, 0.0001f)
    }
    @Test fun `bass drives cover more than treble and all values are finite`() {
        fun measure(hz: Double): Float {
            val meter = CoverMeter(48000)
            var sum = 0f
            repeat(48000) { i ->
                meter.sample(0.5 * sin(2 * PI * hz * i / 48000))?.let {
                    assertTrue(it.bass.isFinite() && it.bass in 0f..1f)
                    assertTrue(it.low in 0f..1f && it.mid in 0f..1f && it.high in 0f..1f)
                    sum += it.bass
                }
            }
            return sum
        }
        assertTrue(measure(70.0) > measure(4000.0) * 3)
    }
    @Test fun `bass envelope returns to rest after silence`() {
        val meter = CoverMeter(48000)
        repeat(48000) { i -> meter.sample(0.5 * sin(2 * PI * 70 * i / 48000)) }
        var last = 1f
        repeat(48000 * 2) { meter.sample(0.0)?.let { last = it.bass } }
        assertTrue(last < 0.01f)
    }
}
