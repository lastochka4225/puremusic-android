package dev.puremusic.android.domain

/** True when a track is long enough to be auto-classified as a podcast. */
fun shouldAutoMarkPodcast(durationMs: Long, thresholdMinutes: Int): Boolean =
    thresholdMinutes > 0 && durationMs >= thresholdMinutes * 60_000L

val PODCAST_THRESHOLD_OPTIONS = listOf(0, 15, 20, 30, 45, 60)

fun nextPodcastThreshold(current: Int): Int {
    val index = PODCAST_THRESHOLD_OPTIONS.indexOf(current)
    return PODCAST_THRESHOLD_OPTIONS[(index + 1).mod(PODCAST_THRESHOLD_OPTIONS.size)]
}

fun podcastThresholdLabel(minutes: Int): String =
    if (minutes <= 0) "Выкл" else "$minutes мин"
