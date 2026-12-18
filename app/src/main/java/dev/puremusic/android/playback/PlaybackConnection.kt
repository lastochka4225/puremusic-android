package dev.puremusic.android.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.source.InternetArchiveSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random
import java.io.File

data class QueueItem(
    val mediaId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val artworkPath: String? = null,
    val album: String = "",
    val isPodcast: Boolean = false,
)

val PODCAST_SPEEDS = listOf(1f, 1.25f, 1.5f, 1.75f, 2f)

fun nextPlaybackSpeed(current: Float): Float =
    PODCAST_SPEEDS.firstOrNull { it > current + 0.01f } ?: PODCAST_SPEEDS.first()

data class PlayerUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val hasMedia: Boolean = false,
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkPath: String? = null,
    val isPodcast: Boolean = false,
    val playbackSpeed: Float = 1f,
    val positionMs: Long = 0,
    val positionSampledAtMs: Long = 0,
    val durationMs: Long = 0,
    val playbackState: Int = Player.STATE_IDLE,
    val playWhenReady: Boolean = false,
    val queue: List<QueueItem> = emptyList(),
    val currentIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
) {
    val isBuffering: Boolean get() = playbackState == Player.STATE_BUFFERING

    /** Кнопка плей/пауза следует намерению playWhenReady, чтобы не мигать во время буферизации. */
    val showPauseButton: Boolean get() = playWhenReady && playbackState != Player.STATE_ENDED
}

/**
 * Owns the MediaController connection to [PlaybackService].
 * UI state is published as immutable snapshots; no Android player objects leak into Compose.
 */
class PlaybackConnection(
    context: Context,
    private val onTrackStarted: (String, String, String) -> Unit = { _, _, _ -> },
    private val onError: (String) -> Unit = {},
) {
    private val tag = "PureMusicPlayback"
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var pendingPlay: PendingPlay? = null
    private var pendingRestore: PendingRestore? = null
    private var released = false

    private data class PendingPlay(val tracks: List<TrackEntity>, val startIndex: Int, val startPositionMs: Long = 0L)
    private data class PendingRestore(val tracks: List<TrackEntity>, val startIndex: Int, val positionMs: Long)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val id = mediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
            onTrackStarted(
                id,
                mediaItem.mediaMetadata.title?.toString().orEmpty(),
                mediaItem.mediaMetadata.artist?.toString().orEmpty(),
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(tag, "playback error ${error.errorCodeName}: ${error.message}", error)
            if (tryArchiveServeFallback()) return
            onError(error.errorCodeName + (error.message?.let { ": $it" } ?: ""))
        }
    }

    private val archiveFallbackAttempted = mutableSetOf<String>()

    /**
     * archive.org/download redirects to a CDN host (often dn*.ca.archive.org).
     * If that stream fails, retry the same file through archive.org/serve, which
     * redirects to the main ia*.us.archive.org servers instead.
     */
    private fun tryArchiveServeFallback(): Boolean {
        val c = controller ?: return false
        val item = c.currentMediaItem ?: return false
        val mediaId = item.mediaId
        if (archiveFallbackAttempted.contains(mediaId)) return false
        val original = item.localConfiguration?.uri?.toString() ?: return false
        val fallback = InternetArchiveSource.serveFallbackUrl(original) ?: return false
        archiveFallbackAttempted.add(mediaId)
        val index = c.currentMediaItemIndex
        val position = c.currentPosition.coerceAtLeast(0L)
        Log.w(tag, "retrying archive stream via serve endpoint: $fallback")
        c.replaceMediaItem(index, item.buildUpon().setUri(fallback).build())
        c.seekTo(index, position)
        c.prepare()
        c.play()
        return true
    }

    private val executor = ContextCompat.getMainExecutor(appContext)
    private val controllerFuture = MediaController.Builder(
        appContext,
        SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java)),
    ).buildAsync()

    init {
        controllerFuture.addListener({
            if (released) return@addListener
            runCatching { controllerFuture.get() }.onSuccess { c ->
                controller = c
                c.addListener(listener)
                pendingPlay?.let { pending ->
                    pendingPlay = null
                    applyQueue(c, pending.tracks, pending.startIndex, pending.startPositionMs)
                } ?: pendingRestore?.let { pending ->
                    pendingRestore = null
                    if (c.mediaItemCount == 0) applyRestore(c, pending.tracks, pending.startIndex, pending.positionMs)
                }
                publish(c)
            }.onFailure { error ->
                Log.e(tag, "controller connection failed", error)
                onError("не удалось подключиться к сервису воспроизведения")
            }
        }, executor)
    }

    fun restoreQueue(tracks: List<TrackEntity>, startIndex: Int, positionMs: Long) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val safePosition = positionMs.coerceAtLeast(0L)
        val c = controller
        if (c == null) {
            pendingRestore = PendingRestore(tracks, safeIndex, safePosition)
        } else if (c.mediaItemCount == 0) {
            applyRestore(c, tracks, safeIndex, safePosition)
        }
    }

    private fun applyRestore(controller: MediaController, tracks: List<TrackEntity>, startIndex: Int, positionMs: Long) {
        Log.d(tag, "restore queue size=${tracks.size} index=$startIndex position=$positionMs")
        archiveFallbackAttempted.clear()
        controller.setMediaItems(tracks.map(::mediaItem), startIndex, positionMs)
        controller.prepare()
        publish(controller)
    }

    fun playQueue(tracks: List<TrackEntity>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        pendingRestore = null
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val c = controller
        if (c == null) {
            pendingPlay = PendingPlay(tracks, safeIndex, startPositionMs.coerceAtLeast(0L))
        } else {
            applyQueue(c, tracks, safeIndex, startPositionMs.coerceAtLeast(0L))
        }
    }

    fun playSingle(track: TrackEntity) = playQueue(listOf(track), 0)

    fun playNext(track: TrackEntity) {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            playQueue(listOf(track), 0)
            return
        }
        val insertAt = (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)
        c.addMediaItem(insertAt, mediaItem(track))
        publish(c)
    }

    fun addToQueue(track: TrackEntity) {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            playQueue(listOf(track), 0)
            return
        }
        c.addMediaItem(mediaItem(track))
        publish(c)
    }

    /** Дописать треки в конец очереди, не прерывая воспроизведение (бесконечная «Моя волна»). */
    fun appendToQueue(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            playQueue(tracks, 0)
            return
        }
        c.addMediaItems(tracks.map(::mediaItem))
        publish(c)
    }

    private fun applyQueue(
        controller: MediaController,
        tracks: List<TrackEntity>,
        startIndex: Int,
        startPositionMs: Long = 0L,
    ) {
        Log.d(tag, "playQueue size=${tracks.size} start=$startIndex position=$startPositionMs")
        archiveFallbackAttempted.clear()
        val items = tracks.map(::mediaItem)
        controller.setMediaItems(items, startIndex, startPositionMs.coerceAtLeast(0L))
        if (!tracks[startIndex].isPodcast) controller.setPlaybackSpeed(1f)
        controller.prepare()
        controller.play()
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.playbackState == Player.STATE_ENDED) {
            if (c.mediaItemCount > 0) {
                c.seekTo(c.currentMediaItemIndex.coerceAtLeast(0), 0L)
                c.play()
            }
        } else if (c.playWhenReady) {
            c.pause()
        } else {
            if (c.mediaItemCount == 0) {
                pendingPlay?.let { pending ->
                    pendingPlay = null
                    applyQueue(c, pending.tracks, pending.startIndex, pending.startPositionMs)
                }
            } else {
                c.play()
            }
        }
        publish(c)
    }

    fun pause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
            publish(c)
        }
    }

    fun seekTo(positionMs: Long) {
        val c = controller ?: return
        val duration = c.duration.takeIf { it > 0 } ?: return
        c.seekTo(positionMs.coerceIn(0L, duration))
        publish(c)
    }

    fun setVolume(volume: Float) {
        VolumeCoordinator.normalization = volume.coerceIn(0f, 1f)
    }

    fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        val duration = c.duration
        val target = (c.currentPosition + deltaMs).coerceAtLeast(0L).let { position ->
            if (duration > 0L) position.coerceAtMost(duration) else position
        }
        c.seekTo(target)
        publish(c)
    }

    fun cyclePlaybackSpeed() {
        val c = controller ?: return
        val next = nextPlaybackSpeed(c.playbackParameters.speed)
        c.setPlaybackSpeed(next)
        publish(c)
    }

    fun skipNext() {
        val c = controller ?: return
        val count = c.mediaItemCount
        if (count == 0) return
        val next = if (c.shuffleModeEnabled && count > 1) {
            var candidate = c.currentMediaItemIndex
            while (candidate == c.currentMediaItemIndex) candidate = Random.nextInt(count)
            candidate
        } else {
            (c.currentMediaItemIndex + 1) % count
        }
        c.seekTo(next, 0L)
        c.play()
        publish(c)
    }

    fun skipPrevious() {
        val c = controller ?: return
        if (c.currentPosition > 3_000L) {
            c.seekTo(0L)
        } else if (c.mediaItemCount > 0) {
            val previous = (c.currentMediaItemIndex - 1 + c.mediaItemCount) % c.mediaItemCount
            c.seekTo(previous, 0L)
            c.play()
        }
        publish(c)
    }

    fun playAt(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, 0L)
        c.play()
        publish(c)
    }

    fun removeQueueItem(index: Int) {
        val c = controller ?: return
        if (c.mediaItemCount <= 1 || index !in 0 until c.mediaItemCount) return
        c.removeMediaItem(index)
        publish(c)
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        publish(c)
    }

    fun cycleRepeatMode() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        publish(c)
    }

    /** Polled by the UI while playing so progress updates without flooding events. */
    fun refreshProgress() {
        controller?.let(::publish)
    }

    private fun mediaItem(track: TrackEntity): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setDisplayTitle(track.title)
            .setArtist(track.artist)
            .setSubtitle(track.artist)
            .setAlbumTitle(track.album)
            .setDescription(track.album)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(Bundle().apply { putBoolean("is_podcast", track.isPodcast) })
            .apply {
                if (!track.artworkPath.isNullOrBlank()) {
                    setArtworkUri(Uri.fromFile(File(track.artworkPath)))
                }
            }
            .build()
        return MediaItem.Builder()
            .setUri(track.uri)
            .setMediaId(track.uri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun publish(player: Player) {
        val items = (0 until player.mediaItemCount).map { index ->
            val item = player.getMediaItemAt(index)
            QueueItem(
                mediaId = item.mediaId,
                uri = item.localConfiguration?.uri?.toString().orEmpty(),
                title = item.mediaMetadata.title?.toString().orEmpty(),
                artist = item.mediaMetadata.artist?.toString().orEmpty(),
                artworkPath = item.mediaMetadata.artworkUri?.takeIf { it.scheme == "file" }?.path,
                album = item.mediaMetadata.albumTitle?.toString().orEmpty(),
                isPodcast = item.mediaMetadata.extras?.getBoolean("is_podcast", false) ?: false,
            )
        }
        val current = player.currentMediaItem
        _state.value = PlayerUiState(
            connected = true,
            isPlaying = player.isPlaying,
            hasMedia = current != null,
            mediaId = current?.mediaId,
            title = current?.mediaMetadata?.title?.toString().orEmpty(),
            artist = current?.mediaMetadata?.artist?.toString().orEmpty(),
            album = current?.mediaMetadata?.albumTitle?.toString().orEmpty(),
            artworkPath = current?.mediaMetadata?.artworkUri?.takeIf { it.scheme == "file" }?.path,
            isPodcast = current?.mediaMetadata?.extras?.getBoolean("is_podcast", false) ?: false,
            playbackSpeed = player.playbackParameters.speed,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            positionSampledAtMs = android.os.SystemClock.elapsedRealtime(),
            durationMs = player.duration.takeIf { it > 0L } ?: 0L,
            playbackState = player.playbackState,
            playWhenReady = player.playWhenReady,
            queue = items,
            currentIndex = player.currentMediaItemIndex,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
        )
    }

    fun release() {
        released = true
        controllerFuture.cancel(true)
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }
}
