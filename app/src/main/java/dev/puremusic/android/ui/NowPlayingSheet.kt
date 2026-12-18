package dev.puremusic.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CallMerge
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.playback.PlayerUiState
import kotlinx.coroutines.launch

@Composable
fun NowPlayingDialog(
    player: PlayerUiState,
    onDismiss: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onSaveQueueAsPlaylist: (String) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenLyrics: () -> Unit,
    onPlayRadio: () -> Unit,
    onOpenStyles: () -> Unit,
    onOpenMashup: () -> Unit,
    isLiked: Boolean,
    onToggleLike: (() -> Unit)?,
    qualityLabel: String?,
) {
    var showSavePlaylistDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Свайп вниз сворачивает плеер: тянем экран с сопротивлением, когда список в самом верху.
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val dismissAtPx = with(density) { 92.dp.toPx() }
    val maxPullPx = with(density) { 240.dp.toPx() }
    val dismissTravelPx = with(density) { configuration.screenHeightDp.dp.toPx() } + maxPullPx
    var rawPullPx by remember { mutableFloatStateOf(0f) }
    var pullOffsetPx by remember { mutableFloatStateOf(0f) }
    val closing = remember { mutableStateOf(false) }
    val enterOffset = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        enterOffset.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
    }
    // Свайп по обложке: влево — следующий трек, вправо — предыдущий.
    val coverThresholdPx = with(density) { 56.dp.toPx() }
    val coverSwipeScope = rememberCoroutineScope()
    var coverSwipePx by remember { mutableFloatStateOf(0f) }
    fun applyPull(raw: Float) {
        rawPullPx = raw.coerceIn(0f, maxPullPx * 2.5f)
        // Сопротивление: чем сильнее тянем, тем меньше ход (плавно, без «жёсткого» края).
        pullOffsetPx = maxPullPx * (1f - kotlin.math.exp(-rawPullPx / maxPullPx))
    }
    val pullConnection = remember(listState) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || closing.value) return Offset.Zero
                val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                if (available.y > 0f && (atTop || rawPullPx > 0f)) {
                    applyPull(rawPullPx + available.y)
                    return Offset(0f, available.y)
                }
                if (available.y < 0f && rawPullPx > 0f) {
                    applyPull(rawPullPx + available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (rawPullPx <= 0f) return Velocity.Zero
                val strongFling = kotlin.math.abs(available.y) > 1100f && pullOffsetPx > dismissAtPx * 0.30f
                if (pullOffsetPx >= dismissAtPx || strongFling) {
                    closing.value = true
                    rawPullPx = 0f
                    val anim = Animatable(pullOffsetPx)
                    anim.animateTo(dismissTravelPx, tween(210, easing = FastOutSlowInEasing)) { pullOffsetPx = value }
                    onDismiss()
                } else {
                    rawPullPx = 0f
                    val anim = Animatable(pullOffsetPx)
                    anim.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)) { pullOffsetPx = value }
                }
                return Velocity.Zero
            }
        }
    }

    val fallbackScene = remember(player.mediaId, player.title) {
        sceneColorFor(player.mediaId ?: player.title.ifBlank { "PureMusic" })
    }
    val scene by produceState(initialValue = fallbackScene, key1 = player.artworkPath) {
        val path = player.artworkPath
        if (path.isNullOrBlank()) {
            value = fallbackScene
        } else {
            value = artworkSceneColor(path) ?: fallbackScene
        }
    }
    val sceneAnimated by animateColorAsState(scene, tween(600), label = "scene")
    val liveCover = rememberLiveCoverSettings()
    var showLiveCoverSettings by remember { mutableStateOf(false) }
    val trackKey = TrackTransitionKey(
        mediaId = player.mediaId,
        queueIndex = player.currentIndex,
        queueSize = player.queue.size,
        title = player.title,
        artist = player.artist,
        album = player.album,
        artworkPath = player.artworkPath,
    )

    val queueHeaderIndex = 6 + (if (player.isPodcast) 1 else 0)

    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize()
            .nestedScroll(pullConnection)
            .background(
                Brush.verticalGradient(listOf(sceneAnimated, Color(0xFF08080A))),
            ),
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .graphicsLayer {
                    val enter = enterOffset.value
                    translationY = pullOffsetPx + enter * 64.dp.toPx()
                    alpha = (1f - (pullOffsetPx / (maxPullPx * 1.9f)).coerceIn(0f, 0.4f)) * (1f - enter * 0.35f)
                },
        ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundGlassButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Свернуть", tint = Color.White)
                    }
                    Text(
                        "Сейчас играет",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    RoundGlassButton(onClick = onOpenEqualizer) {
                        Icon(Icons.Outlined.Equalizer, contentDescription = "Эквалайзер", tint = Color.White)
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 28.dp),
                ) {
                    item(key = "cover") {
                        Column(
                            Modifier.fillMaxWidth().padding(bottom = 18.dp, top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AnimatedContent(
                                targetState = trackKey,
                                transitionSpec = {
                                    if (initialState.mediaId == targetState.mediaId) {
                                        fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                                    } else {
                                        val forward = movesForward(initialState, targetState)
                                        val enter = fadeIn(tween(300)) +
                                            scaleIn(
                                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                                                initialScale = 0.92f,
                                            ) +
                                            slideInVertically(
                                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                                            ) { if (forward) it / 14 else -it / 14 }
                                        val exit = fadeOut(tween(200)) +
                                            scaleOut(
                                                animationSpec = tween(260),
                                                targetScale = 0.96f,
                                            ) +
                                            slideOutVertically(animationSpec = tween(260)) {
                                                if (forward) -it / 18 else it / 18
                                            }
                                        enter togetherWith exit
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(0.90f).aspectRatio(1f)
                                    .graphicsLayer {
                                        translationX = coverSwipePx
                                        alpha = (
                                            1f - (kotlin.math.abs(coverSwipePx) / (coverThresholdPx * 5f))
                                                .coerceIn(0f, 0.5f)
                                            )
                                    }
                                    .pointerInput(Unit) {
                                        val threshold = 56.dp.toPx()
                                        val limit = threshold * 3f
                                        var drag = 0f
                                        fun settle() {
                                            val start = coverSwipePx
                                            coverSwipeScope.launch {
                                                val anim = Animatable(start)
                                                anim.animateTo(
                                                    0f,
                                                    spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                                                ) { coverSwipePx = value }
                                            }
                                        }
                                        detectHorizontalDragGestures(
                                            onDragStart = { drag = 0f },
                                            onHorizontalDrag = { change, dragAmount ->
                                                drag += dragAmount
                                                coverSwipePx = drag.coerceIn(-limit, limit)
                                                change.consume()
                                            },
                                            onDragEnd = {
                                                val total = coverSwipePx
                                                if (kotlin.math.abs(total) >= threshold) {
                                                    if (total < 0f) onNext() else onPrevious()
                                                }
                                                settle()
                                                drag = 0f
                                            },
                                            onDragCancel = {
                                                settle()
                                                drag = 0f
                                            },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                                label = "coverTransition",
                            ) { key ->
                                if (key == trackKey) {
                                    LiveArtwork(
                                        player = player.copy(
                                            mediaId = key.mediaId,
                                            artworkPath = key.artworkPath,
                                            title = key.title,
                                        ),
                                        tint = sceneAnimated,
                                        style = liveCover.style,
                                        intensity = liveCover.intensity,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Artwork(
                                            path = key.artworkPath,
                                            modifier = Modifier.fillMaxSize(0.88f),
                                            cornerRadius = if (liveCover.style == CoverStyle.VINYL) 1000.dp else 28.dp,
                                            iconSize = 88.dp,
                                            seed = key.mediaId ?: key.title,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                onClick = { showLiveCoverSettings = true },
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.30f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            ) {
                                Row(
                                    Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Tune,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        "Живая обложка · ${liveCover.style.title}",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "title") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            AnimatedContent(
                                targetState = trackKey,
                                transitionSpec = {
                                    if (initialState.mediaId == targetState.mediaId) {
                                        fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                                    } else {
                                        val forward = movesForward(initialState, targetState)
                                        val enter = fadeIn(tween(280)) +
                                            slideInVertically(
                                                animationSpec = tween(380, easing = FastOutSlowInEasing),
                                            ) { if (forward) it / 3 else -it / 3 }
                                        val exit = fadeOut(tween(180)) +
                                            slideOutVertically(animationSpec = tween(240)) {
                                                if (forward) -it / 3 else it / 3
                                            }
                                        enter togetherWith exit
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = "titleTransition",
                            ) { key ->
                                Column(Modifier.fillMaxWidth()) {
                                    Text(
                                        key.title.ifBlank { "Ничего не играет" },
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Start,
                                    )
                                    Text(
                                        listOf(key.artist, key.album).filter { it.isNotBlank() }.joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.65f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                            if (onToggleLike != null) {
                                IconButton(onClick = onToggleLike) {
                                    Icon(
                                        if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = if (isLiked) "Убрать из избранного" else "В избранное",
                                        tint = if (isLiked) Color(0xFFFF453A) else Color.White.copy(alpha = 0.75f),
                                    )
                                }
                            }
                        }
                    }

                    item(key = "progress") {
                        val duration = player.durationMs
                        var dragging by remember(player.mediaId) { mutableStateOf<Float?>(null) }
                        val positionMs = dragging ?: player.positionMs.toFloat()
                        Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                            Slider(
                                value = if (duration > 0) (positionMs / duration).coerceIn(0f, 1f) else 0f,
                                onValueChange = { dragging = it * duration },
                                onValueChangeFinished = {
                                    dragging?.let { onSeek(it.toLong()) }
                                    dragging = null
                                },
                                enabled = duration > 0,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    formatDuration(positionMs.toLong()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f),
                                )
                                if (!qualityLabel.isNullOrBlank()) {
                                    Text(
                                        qualityLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.45f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Box(Modifier.weight(1f))
                                }
                                Text(
                                    formatDuration(duration),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }

                    item(key = "controls") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 12.dp),
                        ) {
                            IconButton(onClick = onToggleShuffle) {
                                Icon(
                                    Icons.Outlined.Shuffle,
                                    contentDescription = "Перемешивание",
                                    tint = if (player.shuffle) Color.White else Color.White.copy(alpha = 0.55f),
                                )
                            }
                            IconButton(onClick = onPrevious) {
                                Icon(
                                    Icons.Outlined.SkipPrevious,
                                    contentDescription = "Предыдущий трек",
                                    tint = Color.White,
                                    modifier = Modifier.size(38.dp),
                                )
                            }
                            Box(
                                Modifier.size(74.dp).clip(CircleShape)
                                    .background(Color.White)
                                    .clickable(onClick = onTogglePlay),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (player.showPauseButton) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (player.showPauseButton) "Пауза" else "Играть",
                                    tint = Color.Black,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                            IconButton(onClick = onNext) {
                                Icon(
                                    Icons.Outlined.SkipNext,
                                    contentDescription = "Следующий трек",
                                    tint = Color.White,
                                    modifier = Modifier.size(38.dp),
                                )
                            }
                            IconButton(onClick = onCycleRepeat) {
                                Icon(
                                    if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                                    contentDescription = "Повтор",
                                    tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) Color.White else Color.White.copy(alpha = 0.55f),
                                )
                            }
                        }
                    }

                    if (player.isPodcast) {
                        item(key = "podcast-controls") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 2.dp),
                            ) {
                                TextButton(onClick = { onSeekBy(-15_000L) }) { Text("−15 с", color = Color.White) }
                                TextButton(onClick = { onSeekBy(30_000L) }) { Text("+30 с", color = Color.White) }
                                TextButton(onClick = onCycleSpeed) { Text("${formatSpeed(player.playbackSpeed)}×", color = Color.White) }
                            }
                        }
                    }

                    item(key = "tiles") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PlayerTile(Icons.Outlined.Subtitles, "Текст", Modifier.weight(1f)) {
                                onOpenLyrics()
                            }
                            PlayerTile(Icons.Outlined.QueueMusic, "Очередь", Modifier.weight(1f)) {
                                scope.launch {
                                    val target = queueHeaderIndex.coerceIn(0, (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                                    listState.animateScrollToItem(target)
                                }
                            }
                            PlayerTile(Icons.Outlined.Equalizer, "Эквалайзер", Modifier.weight(1f)) {
                                onOpenEqualizer()
                            }
                            PlayerTile(Icons.Outlined.MusicNote, "Радио", Modifier.weight(1f)) {
                                onPlayRadio()
                            }
                        }
                    }

                    item(key = "style") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PlayerTile(Icons.Outlined.AutoAwesome, "Версия", Modifier.weight(1f)) {
                                onOpenStyles()
                            }
                            PlayerTile(Icons.Outlined.CallMerge, "Миксап", Modifier.weight(1f)) {
                                onOpenMashup()
                            }
                        }
                    }

                    if (player.queue.isNotEmpty()) {
                        item(key = "queue-header") {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Очередь · ${player.queue.size}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showSavePlaylistDialog = true }) {
                                    Text("В плейлист", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        itemsIndexed(player.queue, key = { _, item -> item.mediaId }) { index, item ->
                            val current = index == player.currentIndex
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(if (current) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                                    .clickable { onPlayAt(index) }
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (current) {
                                    Icon(
                                        Icons.Outlined.MusicNote,
                                        null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else {
                                    Text(
                                        "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.5f),
                                        modifier = Modifier.width(18.dp),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(
                                        item.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (current) MaterialTheme.colorScheme.primary else Color.White,
                                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    Text(
                                        item.artist,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.55f),
                                    )
                                }
                                if (player.queue.size > 1) {
                                    IconButton(onClick = { onRemoveFromQueue(index) }) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Убрать из очереди",
                                            tint = Color.White.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    if (showSavePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showSavePlaylistDialog = false },
            title = { Text("Сохранить очередь в плейлист") },
            text = {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    label = { Text("Название плейлиста") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveQueueAsPlaylist(playlistName)
                        playlistName = ""
                        showSavePlaylistDialog = false
                    },
                    enabled = playlistName.isNotBlank(),
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showSavePlaylistDialog = false }) { Text("Отмена") }
            },
        )
    }
    if (showLiveCoverSettings) {
        LiveCoverSettingsDialog(
            state = liveCover,
            onDismiss = { showLiveCoverSettings = false },
        )
    }
}

private data class TrackTransitionKey(
    val mediaId: String?,
    val queueIndex: Int,
    val queueSize: Int,
    val title: String,
    val artist: String,
    val album: String,
    val artworkPath: String?,
)

private fun movesForward(from: TrackTransitionKey, to: TrackTransitionKey): Boolean {
    if (to.queueIndex > from.queueIndex) return true
    if (to.queueIndex < from.queueIndex) {
        return from.queueIndex == from.queueSize - 1 && to.queueIndex == 0
    }
    return true
}

@Composable
private fun RoundGlassButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.32f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun PlayerTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.30f))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
        Text(
            label,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatSpeed(speed: Float): String =
    if (kotlin.math.abs(speed - speed.toInt()) < 0.001f) {
        speed.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    }

