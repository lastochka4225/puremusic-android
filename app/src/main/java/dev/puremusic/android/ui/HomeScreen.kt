package dev.puremusic.android.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.PowerManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.PlaybackProgressEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.CoverMeterFrame
import dev.puremusic.android.domain.DailyWaveEntry
import dev.puremusic.android.domain.WaveMood
import dev.puremusic.android.playback.LiveCoverSignal
import dev.puremusic.android.playback.PlayerUiState
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun HomeScreen(
    padding: PaddingValues,
    tracks: List<TrackEntity>,
    analyses: Map<String, AnalysisEntity>,
    progress: Map<String, PlaybackProgressEntity>,
    playlistsCount: Int,
    player: PlayerUiState,
    onPlayAll: () -> Unit,
    onPlayWave: () -> Unit,
    onPlayDaily: () -> Unit,
    onOpenDaily: () -> Unit,
    dailyEntries: List<DailyWaveEntry>,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onImport: () -> Unit,
    onToggleLike: (String) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onOpenLibrary: () -> Unit,
    waveMood: WaveMood = WaveMood(),
    onOpenWaveSettings: () -> Unit,
) {
    val liked = remember(tracks) { tracks.filter { it.liked } }
    val recent = remember(tracks) { tracks.sortedByDescending { it.addedAt } }
    val continueTracks = remember(tracks, progress) {
        tracks.filter { track ->
            val p = progress[track.uri] ?: return@filter false
            p.positionMs >= 3_000L && (p.durationMs <= 0L || p.positionMs < p.durationMs - 5_000L)
        }.sortedByDescending { progress[it.uri]?.updatedAt ?: 0L }.take(5)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 200.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column {
                Text(
                    "Главная",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    fontSize = 34.sp,
                    color = Color.White,
                )
                Text(
                    "${tracks.size} треков · ${liked.size} в избранном · $playlistsCount плейлистов",
                    color = Color(0xFF8E8E93),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        item {
            WaveHeroCard(
                hasTracks = tracks.isNotEmpty(),
                subtitle = waveMood.summary(),
                playing = player.isPlaying && !player.isBuffering,
                onPlay = onPlayWave,
                onTune = onOpenWaveSettings,
            )
        }

        item {
            DailyPlaylistCard(
                dateLabel = todayLabel(),
                count = dailyEntries.size,
                durationMs = dailyEntries.sumOf { it.durationMs },
                onOpen = onOpenDaily,
                onPlay = onPlayDaily,
            )
        }

        if (recent.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Недавнее",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenLibrary) {
                        Text("Все", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(end = 4.dp),
                ) {
                    items(recent.take(12), key = { "recent-${it.uri}" }) { track ->
                        Column(
                            Modifier.width(132.dp).clickable { onPlayTrack(track, tracks) },
                        ) {
                            Artwork(
                                path = track.artworkPath,
                                modifier = Modifier.size(132.dp),
                                cornerRadius = 22.dp,
                                iconSize = 34.dp,
                                seed = track.uri,
                            )
                            Text(
                                track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Text(
                                track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF8E8E93),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (continueTracks.isNotEmpty()) {
            item {
                Text(
                    "Продолжить",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            items(continueTracks, key = { "continue-${it.uri}" }) { track ->
                val fraction = progress[track.uri]?.let { p ->
                    if (p.durationMs > 0L) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else null
                }
                TrackRow(
                    track = track,
                    isCurrent = track.uri == player.mediaId,
                    analysis = analyses[track.uri],
                    progressFraction = fraction,
                    onClick = { onPlayTrack(track, tracks) },
                    onToggleLike = { onToggleLike(track.uri) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                )
            }
        }

        if (tracks.isEmpty()) {
            item {
                EmptyState(
                    "Пока пусто",
                    "Импортируйте MP3, M4A, FLAC, WAV или Opus — файлы останутся на устройстве, а библиотека сохранит только метаданные и доступ к ним.",
                )
            }
        }
    }
}

@Composable
private fun WaveHeroCard(
    hasTracks: Boolean,
    subtitle: String,
    playing: Boolean,
    onPlay: () -> Unit,
    onTune: () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF3B3208), Color(0xFF1A170B), Color(0xFF101012)),
                ),
            )
            .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp)),
    ) {
        Box(
            Modifier.align(Alignment.TopEnd).size(210.dp).padding(top = 12.dp)
                .background(
                    Brush.radialGradient(listOf(Color(0x55FFD60A), Color.Transparent)),
                    RoundedCornerShape(120.dp),
                ),
        )
        WaveHeroSheen(playing = playing, modifier = Modifier.matchParentSize())
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                subtitle,
                color = Color.White.copy(alpha = 0.62f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Моя волна",
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary)
                        .clickable(enabled = hasTracks, onClick = onPlay).padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(20.dp),
                    )
                    Text("Слушать", color = Color.Black, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .clickable(onClick = onTune)
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                ) {
                    Text("Настроить", color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun DailyPlaylistCard(
    dateLabel: String,
    count: Int,
    durationMs: Long,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
) {
    GlassCard(onClick = onOpen) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(86.dp).clip(RoundedCornerShape(20.dp))) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        Artwork(null, Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp, seed = "daily-1")
                        Artwork(null, Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp, seed = "daily-2")
                    }
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        Artwork(null, Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp, seed = "daily-3")
                        Artwork(null, Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp, seed = "daily-4")
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "На каждый день",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    listOf(dateLabel, "$count треков", formatTotalDuration(durationMs))
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    color = Color(0xFF8E8E93),
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                        .clickable(enabled = count > 0, onClick = onPlay)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "Слушать",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun todayLabel(): String {
    val date = LocalDate.now()
    val months = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )
    return "${date.dayOfMonth} ${months[date.monthValue - 1]}"
}

private fun reducedMotion(context: Context): Boolean {
    if (!ValueAnimator.areAnimatorsEnabled()) return true
    val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return power?.isPowerSaveMode == true
}

/**
 * Блик на фоне карточки «Моя волна»: мягкое золотое пятно и диагональная полоса света
 * медленно плывут по кругу (плавный перелив). Когда музыка играет, движение становится
 * быстрее и ярче, а сила свечения следует за басом/серединой/верхом через [LiveCoverSignal].
 * При выключенной анимации или режиме экономии — статичный блик по центру.
 */
@Composable
private fun WaveHeroSheen(playing: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val active = playing && foreground
    var levels by remember { mutableStateOf(CoverMeterFrame(0f, 0f, 0f, 0f)) }
    var reduced by remember { mutableStateOf(reducedMotion(context)) }

    DisposableEffect(active) {
        if (active) LiveCoverSignal.retain()
        onDispose { if (active) LiveCoverSignal.release() }
    }
    LaunchedEffect(active) {
        if (!active) {
            levels = CoverMeterFrame(0f, 0f, 0f, 0f)
            return@LaunchedEffect
        }
        LiveCoverSignal.clear()
        while (true) {
            levels = LiveCoverSignal.current()
            delay(33)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            reduced = reducedMotion(context)
            delay(1_000)
        }
    }
    val energy by animateFloatAsState(
        if (active) {
            (levels.bass * 0.6f + levels.low * 0.15f + levels.mid * 0.15f + levels.high * 0.1f).coerceIn(0f, 1f)
        } else {
            0f
        },
        tween(if (reduced) 240 else 90),
        label = "wave-sheen-energy",
    )

    var phase by remember { mutableFloatStateOf(0f) }
    val speed = if (active) 0.10f + energy * 0.38f else 0.045f
    val currentSpeed by rememberUpdatedState(speed)
    LaunchedEffect(reduced, foreground) {
        if (reduced || !foreground) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.1)
            last = now
            phase = (phase + (dt * currentSpeed).toFloat()) % 1f
        }
    }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = if (reduced) 0.58f else phase
        val e = energy.coerceIn(0f, 1f)

        // 1) Мягкое золотое пятно, плывущее по кругу.
        val glowAlpha = if (active) 0.20f + e * 0.40f else 0.12f
        val cx = w * (-0.15f + 1.3f * p)
        val cy = h * (0.26f + 0.18f * sin((p + 0.2f) * 2f * PI.toFloat()))
        val radius = w * (0.42f + 0.10f * e)
        val center = Offset(cx, cy)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF3B0).copy(alpha = glowAlpha * 0.9f),
                    Color(0xFFFFD60A).copy(alpha = glowAlpha * 0.45f),
                    Color.Transparent,
                ),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )

        // 2) Диагональная полоса-блик, идущая слева направо поверх фона.
        val streakCenter = w * (-0.35f + 1.7f * p)
        val halfWidth = w * (0.16f + 0.10f * e)
        val streakAlpha = if (active) 0.16f + e * 0.42f else 0.10f
        rotate(degrees = -28f, pivot = Offset(w / 2f, h / 2f)) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFFFFD60A).copy(alpha = streakAlpha * 0.45f),
                        Color(0xFFFFF7D6).copy(alpha = streakAlpha),
                        Color(0xFFFFD60A).copy(alpha = streakAlpha * 0.45f),
                        Color.Transparent,
                    ),
                    start = Offset(streakCenter - halfWidth, 0f),
                    end = Offset(streakCenter + halfWidth, 0f),
                ),
                topLeft = Offset(streakCenter - halfWidth, -h),
                size = Size(halfWidth * 2f, h * 3f),
            )
        }

        // 3) Тонкий пульсирующий ободок, когда звучит музыка.
        if (active && e > 0.02f) {
            drawRect(
                color = Color(0xFFFFD60A).copy(alpha = 0.08f + e * 0.20f),
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }
    }
}
