package dev.puremusic.android.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.puremusic.android.MainActivity
import dev.puremusic.android.R
import dev.puremusic.android.domain.trackVolumeFactor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null

    private var fadePlayer: ExoPlayer? = null
    private var fadeFromIndex = -1
    private var fadeToIndex = -1
    private var fadeDurationMs = 0L
    private var switchingToPrimary = false
    private var alignAttempts = 0
    private var alignLeadMs = HANDOFF_LEAD_MS
    private var fadeStarted = false
    private var fadeRunMs = 0L
    private var handoffStartNanos = 0L
    private var handoffAuxVolume = 1f

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "player error ${error.errorCodeName}", error)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val exoPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(EqRenderersFactory(this, DspEqualizer.processor))
            .setAudioAttributes(audioAttributes, true)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSourceFactory()))
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer.addListener(playerListener)
        player = exoPlayer
        val notificationManager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            PureMusicNotificationProvider.CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Управление воспроизведением"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        notificationManager?.createNotificationChannel(channel)
        setMediaNotificationProvider(PureMusicNotificationProvider(this))
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setId("puremusic")
            .setSessionActivity(sessionActivity)
            .build()
        serviceScope.launch {
            while (isActive) {
                delay(50)
                tickTransition()
                player?.let {
                    LiveCoverSignal.clock(
                        0,
                        it.currentPosition.coerceAtLeast(0),
                        it.playbackParameters.speed,
                        it.isPlaying,
                        it.volume,
                    )
                }
                val aux = fadePlayer
                LiveCoverSignal.clock(
                    1,
                    aux?.currentPosition?.coerceAtLeast(0) ?: 0,
                    aux?.playbackParameters?.speed ?: 1f,
                    aux?.isPlaying == true,
                    aux?.volume ?: 0f,
                )
            }
        }
        Log.d(TAG, "session created")
    }

    private fun dataSourceFactory(): DataSource.Factory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("PureMusicAndroid/0.1")
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(45_000)
            .setAllowCrossProtocolRedirects(true)
        return DefaultDataSource.Factory(
            this,
            CacheDataSource.Factory()
                .setCache(StreamCache.get(this))
                .setUpstreamDataSourceFactory(httpFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
        )
    }

    private fun buildFadePlayer(): ExoPlayer = ExoPlayer.Builder(this)
        .setRenderersFactory(EqRenderersFactory(this, DspEqualizer.createSecondaryProcessor(), deck = 1))
        .setAudioAttributes(audioAttributes, false)
        .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSourceFactory()))
        .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    private fun tickTransition() {
        val p = player ?: return
        val normalization = VolumeCoordinator.normalization.coerceIn(0f, 1f)
        val aux = fadePlayer

        if (aux != null) {
            val fadeMs = fadeDurationMs.coerceAtLeast(1L)
            if (switchingToPrimary) {
                if (!p.playWhenReady || p.currentMediaItemIndex != fadeToIndex) {
                    log("handoff cancel: playWhenReady=${p.playWhenReady} index=${p.currentMediaItemIndex}")
                    releaseFadePlayer()
                    p.volume = normalization
                    return
                }
                if (aux.playbackState == Player.STATE_ENDED) {
                    log("handoff aux ended")
                    releaseFadePlayer()
                    p.volume = normalization
                    return
                }
                aux.volume = (aux.volume + 0.02f).coerceAtMost(1f)
                if (p.playbackState == Player.STATE_READY && p.isPlaying) {
                    val difference = p.currentPosition - aux.currentPosition
                    if (abs(difference) > ALIGN_TOLERANCE_MS && alignAttempts < 6) {
                        alignAttempts++
                        handoffStartNanos = 0L
                        p.volume = 0f
                        // Учитываем задержку запуска после seek: цель — позиция aux с опережением.
                        alignLeadMs = (alignLeadMs - difference).coerceIn(0L, 400L)
                        val target = (aux.currentPosition + alignLeadMs).coerceAtLeast(0L)
                        log("align attempt=$alignAttempts diff=$difference lead=$alignLeadMs p=${p.currentPosition} aux=${aux.currentPosition} target=$target")
                        p.seekTo(fadeToIndex, target)
                        p.play()
                    } else if (handoffStartNanos == 0L) {
                        handoffStartNanos = System.nanoTime()
                        handoffAuxVolume = aux.volume.coerceIn(0.2f, 1f)
                        p.volume = 0f
                        log("handoff start diff=$difference attempts=$alignAttempts lead=$alignLeadMs auxVol=$handoffAuxVolume")
                    } else {
                        val elapsedMs = (System.nanoTime() - handoffStartNanos) / 1_000_000f
                        val t = (elapsedMs / HANDOFF_MS).coerceIn(0f, 1f)
                        p.volume = (normalization * t).coerceIn(0f, 1f)
                        aux.volume = (handoffAuxVolume * (1f - t)).coerceIn(0f, 1f)
                        if (t >= 1f) {
                            log("handoff done")
                            p.volume = normalization
                            releaseFadePlayer()
                        }
                    }
                } else {
                    log("handoff wait pState=${p.playbackState} pPlaying=${p.isPlaying}")
                }
                return
            }
            if (VolumeCoordinator.transitionFadeMs <= 0L || !p.isPlaying || p.currentMediaItemIndex != fadeFromIndex) {
                if (VolumeCoordinator.transitionFadeMs > 0L && p.isPlaying && p.currentMediaItemIndex == fadeToIndex &&
                    (aux.playbackState == Player.STATE_READY || aux.isPlaying)
                ) {
                    // Primary already advanced on its own: attach it to the aux position instead of restarting the mix.
                    switchingToPrimary = true
                    alignAttempts = 0
                    alignLeadMs = HANDOFF_LEAD_MS
                    p.volume = 0f
                    val target = (aux.currentPosition + alignLeadMs).coerceAtLeast(0L)
                    log("primary auto-advanced; attach aux pos=${aux.currentPosition} target=$target")
                    p.seekTo(fadeToIndex, target)
                    p.prepare()
                    p.play()
                    return
                }
                log("xfade cancel: fade disabled or index changed")
                releaseFadePlayer()
                p.volume = normalization
                return
            }
            val duration = p.duration
            val position = p.currentPosition
            val remaining = if (duration > 0L) (duration - position).coerceAtLeast(0L) else 0L
            if (duration > 0L && remaining > fadeDurationMs + PRELOAD_MARGIN_MS + 250L) {
                log("xfade cancel: seeked away")
                releaseFadePlayer()
                p.volume = normalization
                return
            }
            if (!fadeStarted) {
                aux.volume = 0f
                p.volume = normalization
                val auxReady = aux.playbackState == Player.STATE_READY || aux.isPlaying
                if (remaining <= fadeMs && auxReady) {
                    if (remaining < MIN_FADE_START_MS) {
                        log("xfade cancel: too late remaining=$remaining")
                        releaseFadePlayer()
                        p.volume = normalization
                    } else {
                        fadeRunMs = minOf(fadeMs, remaining)
                        fadeStarted = true
                        aux.volume = 0f
                        aux.play()
                        log("fade start remaining=$remaining fadeRunMs=$fadeRunMs auxState=${aux.playbackState}")
                    }
                } else if (remaining <= 0L || aux.playbackState == Player.STATE_ENDED) {
                    releaseFadePlayer()
                    p.volume = normalization
                }
                return
            }
            if (aux.playbackState == Player.STATE_ENDED || aux.playbackState == Player.STATE_IDLE) {
                log("xfade aux ended early")
                releaseFadePlayer()
                p.volume = normalization
                return
            }
            val run = fadeRunMs.coerceAtLeast(1L)
            val elapsed = (run - remaining).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / run).coerceIn(0f, 1f)
            if (progress >= SWITCH_PROGRESS || remaining <= 0L) {
                val targetIndex = fadeToIndex
                val targetPosition = aux.currentPosition.coerceAtLeast(0L)
                if (targetIndex !in 0 until p.mediaItemCount) {
                    releaseFadePlayer()
                    p.volume = normalization
                    return
                }
                switchingToPrimary = true
                alignAttempts = 0
                alignLeadMs = HANDOFF_LEAD_MS
                p.volume = 0f
                val target = (targetPosition + alignLeadMs).coerceAtLeast(0L)
                log("switch primary progress=$progress auxPos=$targetPosition fadeRun=$run")
                p.seekTo(targetIndex, target)
                p.prepare()
                p.play()
                return
            }
            p.volume = (normalization * (1f - smoothStep(progress))).coerceIn(0f, 1f)
            aux.volume = smoothStep(progress).coerceIn(0f, 1f)
            return
        }

        val fadeMs = VolumeCoordinator.transitionFadeMs
        if (!p.isPlaying || p.mediaItemCount == 0) {
            p.volume = normalization
            return
        }
        val duration = p.duration
        val position = p.currentPosition
        val currentIndex = p.currentMediaItemIndex
        if (duration <= 0L || currentIndex < 0) {
            p.volume = normalization
            return
        }
        val remaining = duration - position
        val hasNext = currentIndex < p.mediaItemCount - 1 || p.repeatMode != Player.REPEAT_MODE_OFF
        var factor = 1f
        if (fadeMs > 0L && hasNext && remaining <= fadeMs + PRELOAD_MARGIN_MS && remaining > 0L && p.playbackState == Player.STATE_READY) {
            val nextIndex = when {
                currentIndex < p.mediaItemCount - 1 -> currentIndex + 1
                p.repeatMode == Player.REPEAT_MODE_ALL -> 0
                p.repeatMode == Player.REPEAT_MODE_ONE -> currentIndex
                else -> -1
            }
            if (nextIndex >= 0 && startCrossfade(p, nextIndex, fadeMs)) return
        } else if (fadeMs > 0L && !hasNext && remaining <= fadeMs) {
            val linear = (remaining.coerceAtLeast(0L).toFloat() / fadeMs).coerceIn(0f, 1f)
            factor = linear * linear * (3f - 2f * linear)
        }
        p.volume = (normalization * factor).coerceIn(0f, 1f)
    }

    private fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun startCrossfade(p: ExoPlayer, nextIndex: Int, fadeMs: Long): Boolean {
        val item = runCatching { p.getMediaItemAt(nextIndex) }.getOrNull() ?: return false
        val aux = runCatching { buildFadePlayer() }.getOrNull() ?: return false
        fadePlayer = aux
        fadeFromIndex = p.currentMediaItemIndex
        fadeToIndex = nextIndex
        fadeDurationMs = fadeMs
        switchingToPrimary = false
        alignAttempts = 0
        alignLeadMs = HANDOFF_LEAD_MS
        fadeStarted = false
        fadeRunMs = 0L
        handoffStartNanos = 0L
        aux.setMediaItem(item, 0L)
        aux.volume = 0f
        aux.prepare()
        log("xfade preload from=$fadeFromIndex to=$nextIndex fadeMs=$fadeMs")
        return true
    }

    private fun releaseFadePlayer() {
        val aux = fadePlayer ?: return
        fadePlayer = null
        fadeFromIndex = -1
        fadeToIndex = -1
        fadeDurationMs = 0L
        switchingToPrimary = false
        alignAttempts = 0
        alignLeadMs = HANDOFF_LEAD_MS
        fadeStarted = false
        fadeRunMs = 0L
        handoffStartNanos = 0L
        runCatching {
            aux.stop()
            aux.release()
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "service destroyed")
        serviceScope.cancel()
        releaseFadePlayer()
        val p = player
        player = null
        mediaSession?.run {
            p?.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun log(message: String) {
        Log.e(XFADE_TAG, message)
    }

    companion object {
        private const val TAG = "PureMusicPlayback"
        private const val XFADE_TAG = "PureMusicXfade"
        private const val HANDOFF_MS = 260f
        private const val ALIGN_TOLERANCE_MS = 15L
        private const val HANDOFF_LEAD_MS = 60L
        private const val PRELOAD_MARGIN_MS = 700L
        private const val MIN_FADE_START_MS = 250L
        private const val SWITCH_PROGRESS = 0.90f
    }
}
