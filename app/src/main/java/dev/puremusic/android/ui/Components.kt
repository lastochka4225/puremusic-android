package dev.puremusic.android.ui

import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.foundation.gestures.detectVerticalDragGestures

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.playback.PlayerUiState

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val base = modifier.fillMaxWidth().clip(shape)
        .background(Color(0xFF1C1C1E).copy(alpha = 0.94f))
        .background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.0f)),
            ),
        )
        .border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
    Column(if (onClick != null) base.clickable(onClick = onClick) else base, content = content)
}

@Composable
fun EmptyState(title: String, detail: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun TrackRow(
    track: TrackEntity,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    analysis: AnalysisEntity? = null,
    progressFraction: Float? = null,
    onToggleLike: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onTogglePodcast: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onShareCard: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    onAnalyze: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val hasMenu = onAddToPlaylist != null || onPlayNext != null || onAddToQueue != null ||
        onToggleLike != null || onTogglePodcast != null || onShare != null || onShareCard != null ||
        onExport != null || onAnalyze != null || onEdit != null || onDelete != null || onRemove != null
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (isCurrent) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            path = track.artworkPath,
            modifier = Modifier.size(54.dp),
            cornerRadius = 12.dp,
            iconSize = 24.dp,
            placeholderColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            iconTint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            seed = track.uri,
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White,
            )
            val subtitle = buildList {
                add(track.artist)
                if (track.durationMs > 0) add(formatDuration(track.durationMs))
                if (track.isPodcast) add("Подкаст")
                analysis?.bpm?.let { add("$it BPM") }
                analysis?.keyName?.let { key ->
                    add(key + (analysis.camelot?.let { " ($it)" } ?: ""))
                }
            }.joinToString(" · ")
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progressFraction != null) {
                Box(
                    Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp)
                        .clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier.fillMaxWidth(progressFraction.coerceIn(0.001f, 1f)).height(3.dp)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        if (hasMenu) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Действия с треком", tint = Color(0xFF8E8E93))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (onToggleLike != null) {
                        DropdownMenuItem(
                            text = { Text(if (track.liked) "Убрать из избранного" else "В избранное") },
                            leadingIcon = { Icon(if (track.liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, null) },
                            onClick = { menuOpen = false; onToggleLike() },
                        )
                    }
                    if (onAddToPlaylist != null) {
                        DropdownMenuItem(
                            text = { Text("В плейлист") },
                            leadingIcon = { Icon(Icons.Outlined.PlaylistAdd, null) },
                            onClick = { menuOpen = false; onAddToPlaylist() },
                        )
                    }
                    if (onPlayNext != null) {
                        DropdownMenuItem(
                            text = { Text("Играть следующим") },
                            leadingIcon = { Icon(Icons.Outlined.QueueMusic, null) },
                            onClick = { menuOpen = false; onPlayNext() },
                        )
                    }
                    if (onAddToQueue != null) {
                        DropdownMenuItem(
                            text = { Text("В очередь") },
                            leadingIcon = { Icon(Icons.Outlined.QueueMusic, null) },
                            onClick = { menuOpen = false; onAddToQueue() },
                        )
                    }
                    if (onTogglePodcast != null) {
                        DropdownMenuItem(
                            text = { Text(if (track.isPodcast) "Убрать из подкастов" else "Отметить как подкаст") },
                            leadingIcon = { Icon(Icons.Outlined.MusicNote, null) },
                            onClick = { menuOpen = false; onTogglePodcast() },
                        )
                    }
                    if (onShare != null) {
                        DropdownMenuItem(
                            text = { Text("Поделиться") },
                            leadingIcon = { Icon(Icons.Outlined.Share, null) },
                            onClick = { menuOpen = false; onShare() },
                        )
                    }
                    if (onShareCard != null) {
                        DropdownMenuItem(
                            text = { Text("Поделиться карточкой") },
                            leadingIcon = { Icon(Icons.Outlined.Image, null) },
                            onClick = { menuOpen = false; onShareCard() },
                        )
                    }
                    if (onExport != null) {
                        DropdownMenuItem(
                            text = { Text("Экспортировать файл") },
                            leadingIcon = { Icon(Icons.Outlined.Save, null) },
                            onClick = { menuOpen = false; onExport() },
                        )
                    }
                    if (onAnalyze != null) {
                        DropdownMenuItem(
                            text = { Text("Анализ трека") },
                            leadingIcon = { Icon(Icons.Outlined.MusicNote, null) },
                            onClick = { menuOpen = false; onAnalyze() },
                        )
                    }
                    if (onEdit != null) {
                        DropdownMenuItem(
                            text = { Text("Изменить") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                            onClick = { menuOpen = false; onEdit() },
                        )
                    }
                    if (onRemove != null) {
                        DropdownMenuItem(
                            text = { Text("Убрать из плейлиста") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menuOpen = false; onRemove() },
                        )
                    }
                    if (onDelete != null) {
                        DropdownMenuItem(
                            text = { Text("Удалить из библиотеки") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MiniPlayer(
    player: PlayerUiState,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
) {
    val progress = if (player.durationMs > 0L) {
        (player.positionMs.toFloat() / player.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        Modifier.fillMaxWidth()
            .clickable(onClick = onOpen)
            // Потянуть мини-плеер вверх — развернуть экран воспроизведения.
            .pointerInput(onOpen) {
                val threshold = 48.dp.toPx()
                var upward = 0f
                detectVerticalDragGestures(
                    onDragStart = { upward = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        upward += -dragAmount
                        change.consume()
                    },
                    onDragEnd = {
                        if (upward >= threshold) onOpen()
                        upward = 0f
                    },
                    onDragCancel = { upward = 0f },
                )
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Artwork(
            path = player.artworkPath,
            modifier = Modifier.size(40.dp),
            cornerRadius = 8.dp,
            iconSize = 20.dp,
            placeholderColor = MaterialTheme.colorScheme.surface,
            iconTint = MaterialTheme.colorScheme.primary,
            seed = player.mediaId ?: player.title,
        )
        AnimatedContent(
            targetState = Triple(player.mediaId, player.title, player.artist),
            transitionSpec = {
                (fadeIn(tween(260)) + slideInVertically(tween(320)) { it / 3 }) togetherWith
                    (fadeOut(tween(180)) + slideOutVertically(tween(200)) { -it / 3 })
            },
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            label = "miniPlayerTrack",
        ) { (_, title, artist) ->
            Column {
                Text(
                    title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                Text(
                    artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f),
                )
            }
        }
        IconButton(onClick = onTogglePlay) {
            Icon(
                if (player.showPauseButton) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (player.showPauseButton) "Пауза" else "Играть",
                tint = Color.White,
            )
        }
        IconButton(onClick = onNext) {
            Icon(Icons.Outlined.SkipNext, contentDescription = "Следующий трек", tint = Color.White)
        }
        }
        if (progress > 0f) {
            Box(
                Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp)
                    .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.22f)),
            ) {
                Box(
                    Modifier.fillMaxWidth(progress).height(3.dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}
