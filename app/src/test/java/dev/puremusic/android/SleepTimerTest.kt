package dev.puremusic.android

import dev.puremusic.android.domain.SLEEP_TIMER_OPTIONS
import dev.puremusic.android.domain.formatSleepRemaining
import dev.puremusic.android.domain.nextSleepTimerMinutes
import dev.puremusic.android.domain.sleepTimerLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class SleepTimerTest {
    @Test
    fun `sleep timer options cycle and labels`() {
        assertEquals(listOf(0, 15, 30, 45, 60, 90), SLEEP_TIMER_OPTIONS)
        assertEquals(15, nextSleepTimerMinutes(0))
        assertEquals(30, nextSleepTimerMinutes(15))
        assertEquals(0, nextSleepTimerMinutes(90))
        assertEquals("Выкл", sleepTimerLabel(0))
        assertEquals("45 мин", sleepTimerLabel(45))
    }

    @Test
    fun `remaining time formats minutes and seconds rounding up`() {
        assertEquals("0:00", formatSleepRemaining(0L))
        assertEquals("0:01", formatSleepRemaining(1L))
        assertEquals("1:05", formatSleepRemaining(64_200L))
        assertEquals("44:59", formatSleepRemaining(2_699_000L))
        assertEquals("90:00", formatSleepRemaining(90L * 60_000L))
    }
}
