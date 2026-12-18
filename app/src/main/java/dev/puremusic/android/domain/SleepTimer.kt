package dev.puremusic.android.domain

val SLEEP_TIMER_OPTIONS = listOf(0, 15, 30, 45, 60, 90)

fun nextSleepTimerMinutes(current: Int): Int {
    val index = SLEEP_TIMER_OPTIONS.indexOf(current)
    return SLEEP_TIMER_OPTIONS[(index + 1).mod(SLEEP_TIMER_OPTIONS.size)]
}

fun sleepTimerLabel(minutes: Int): String = if (minutes <= 0) "Выкл" else "$minutes мин"

fun formatSleepRemaining(remainingMs: Long): String {
    val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}
