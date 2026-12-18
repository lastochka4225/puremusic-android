package dev.puremusic.android

import dev.puremusic.android.audio.ChopPlan
import dev.puremusic.android.audio.ChopperEffect
import dev.puremusic.android.domain.StylePresets
import dev.puremusic.android.domain.TrackStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class StyleChopTest {
    private val sampleRate = 48_000
    private val bar = 96_000
    private val beat = 24_000

    private fun downbeats(bars: Int): List<Int> = (0..bars).map { it * bar }

    private fun chop(
        input: FloatArray,
        plan: ChopPlan,
    ): FloatArray {
        val left = input.copyOf()
        val right = input.copyOf()
        ChopperEffect(plan).process(left, right, input.size, 0L)
        return left
    }

    @Test
    fun `plan chops the last bar of each group and can stutter`() {
        val plan = ChopPlan.make(downbeats(12), meter = 4, everyBars = 4, stutter = false, sampleRate = sampleRate)
        val expected = listOf(3, 7, 11).flatMap { k ->
            listOf(
                ChopPlan.Switch(k * bar + beat, beat),
                ChopPlan.Switch((k + 1) * bar, 0),
            )
        }
        assertEquals(expected, plan.switches)
        assertEquals(beat, plan.maxDelay)

        val stutter = ChopPlan.make(downbeats(4), meter = 4, everyBars = 2, stutter = true, sampleRate = sampleRate)
        val stuttered = listOf(1, 3).flatMap { k ->
            listOf(
                ChopPlan.Switch(k * bar + beat / 2, beat / 2),
                ChopPlan.Switch(k * bar + beat, beat),
                ChopPlan.Switch((k + 1) * bar, 0),
            )
        }
        assertEquals(stuttered, stutter.switches)
    }

    @Test
    fun `plan follows bar length meter and rejects implausible beats`() {
        val drifting = ChopPlan.make(listOf(0, 96_000, 200_000), meter = 4, everyBars = 2, stutter = false, sampleRate = sampleRate)
        assertEquals(
            listOf(ChopPlan.Switch(96_000 + 26_000, 26_000), ChopPlan.Switch(200_000, 0)),
            drifting.switches,
        )
        val waltz = ChopPlan.make(listOf(0, 72_000, 144_000), meter = 3, everyBars = 2, stutter = false, sampleRate = sampleRate)
        assertEquals(ChopPlan.Switch(72_000 + 24_000, 24_000), waltz.switches.first())
        assertTrue(
            ChopPlan.make(listOf(0, 9_600, 19_200), meter = 4, everyBars = 2, stutter = true, sampleRate = sampleRate)
                .switches.isEmpty(),
        )
        assertTrue(ChopPlan.make(listOf(0), meter = 4, everyBars = 2, stutter = false, sampleRate = sampleRate).switches.isEmpty())
    }

    @Test
    fun `chopping repeats the first beat and keeps the next bar intact`() {
        val bars = 3
        val total = bars * bar
        val input = FloatArray(total) { frame -> (frame / beat + 1).toFloat() * 0.01f }
        val plan = ChopPlan.make(downbeats(bars), meter = 4, everyBars = 2, stutter = false, sampleRate = sampleRate)
        val output = chop(input, plan)
        fun value(frame: Int): Int = (output[frame] * 100f).roundToInt()
        val mid = beat / 2 + 300

        assertEquals(listOf(1, 2, 3, 4), (0 until 4).map { value(it * beat + mid) })
        assertEquals(listOf(5, 5, 6, 7), (0 until 4).map { value(bar + it * beat + mid) })
        assertEquals(9, value(2 * bar + mid))
    }

    @Test
    fun `stutter repeats halves of the first beat and switches are ramped`() {
        val bars = 3
        val total = bars * bar
        val numbered = FloatArray(total) { frame -> (frame / beat + 1).toFloat() * 0.01f }
        val stutterPlan = ChopPlan.make(downbeats(bars), meter = 4, everyBars = 2, stutter = true, sampleRate = sampleRate)
        val stuttered = chop(numbered, stutterPlan)
        fun value(frame: Int): Int = (stuttered[frame] * 100f).roundToInt()
        assertEquals(5, value(bar + 2_000))
        assertEquals(5, value(bar + beat / 2 + 2_000))
        assertEquals(5, value(bar + beat / 2 + 300))

        val sine = FloatArray(4 * bar) { i -> (0.5 * sin(2 * PI * 220.0 * i / sampleRate)).toFloat() }
        val smooth = chop(sine, ChopPlan.make(downbeats(4), meter = 4, everyBars = 2, stutter = true, sampleRate = sampleRate))
        val step = (0.5 * 2 * PI * 220.0 / sampleRate).toFloat()
        var worst = 0f
        for (i in 1 until smooth.size) worst = maxOf(worst, abs(smooth[i] - smooth[i - 1]))
        assertTrue("step=$worst limit=${step * 1.5f}", worst < step * 1.5f)
    }

    @Test
    fun `chopped and screwed preset speeds down and needs a beat grid`() {
        val style = TrackStyle.CHOPPED_SCREWED
        assertTrue(style.supported)
        assertTrue(style.needsGrid)
        assertFalse(TrackStyle.NIGHTCORE.needsGrid)

        val mid = StylePresets.params(style, 0.5f)
        assertEquals(0.75, mid.speed, 1e-9)
        assertEquals(4, mid.chop!!.everyBars)
        assertFalse(mid.chop!!.stutter)

        val strong = StylePresets.params(style, 1f)
        assertEquals(0.68, strong.speed, 1e-9)
        assertEquals(2, strong.chop!!.everyBars)
        assertTrue(strong.chop!!.stutter)

        val soft = StylePresets.params(style, 0f)
        assertEquals(8, soft.chop!!.everyBars)
        assertFalse(soft.chop!!.stutter)
    }
}
