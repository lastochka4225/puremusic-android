package dev.puremusic.android.playback

/**
 * Shared between the UI ViewModel (normalization gain, beat-aligned transition length)
 * and PlaybackService (which owns the actual ExoPlayer volumes and crossfade decks).
 */
object VolumeCoordinator {
    @Volatile var normalization: Float = 1f
    @Volatile var transitionFadeMs: Long = 0L
}
