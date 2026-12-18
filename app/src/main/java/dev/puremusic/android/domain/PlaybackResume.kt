package dev.puremusic.android.domain

/** Returns a saved position only when resuming is useful (not at the start or near the end). */
fun resumePositionMs(positionMs: Long, durationMs: Long): Long {
    if (positionMs < 3_000L) return 0L
    if (durationMs > 0L && positionMs >= durationMs - 5_000L) return 0L
    return positionMs
}
