package dev.puremusic.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import dev.puremusic.android.AppViewModel
import dev.puremusic.android.BuildConfig
import dev.puremusic.android.data.TrackEntity

private data class MainTab(val label: String, val icon: ImageVector)

private val MAIN_TABS = listOf(
    MainTab("Главная", Icons.Outlined.Home),
    MainTab("Поиск", Icons.Outlined.Search),
    MainTab("Моё", Icons.Outlined.LibraryMusic),
    MainTab("Настройки", Icons.Outlined.Settings),
)

@Composable
fun AppRoot(vm: AppViewModel) {
    val tracks by vm.tracks.collectAsState()
    val dailyState by vm.dailyState.collectAsState()
    val styleRender by vm.styleRender.collectAsState()
    val stemModel by vm.stemModel.collectAsState()
    val stemSeparation by vm.stemSeparation.collectAsState()
    val folderImport by vm.folderImport.collectAsState()
    val mashupRender by vm.mashupRender.collectAsState()
    val waveMood by vm.waveMood.collectAsState()
    val mashupPreview by vm.mashupPreview.collectAsState()
    val mashupProjects by vm.mashupProjects.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val playlistTracks by vm.playlistTracks.collectAsState()
    val selectedPlaylistId by vm.selectedPlaylistId.collectAsState()
    val player by vm.player.collectAsState()
    val eqState by vm.eqState.collectAsState()
    val autoEqState by vm.autoEqState.collectAsState()
    val connectedDeviceName by vm.connectedDeviceName.collectAsState()
    val lyricsState by vm.lyricsState.collectAsState()
    val providerSettings by vm.providerSettings.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val updateDownload by vm.updateDownload.collectAsState()
    val updateChecking by vm.updateChecking.collectAsState()
    val analyses by vm.analyses.collectAsState()
    val listeningStats by vm.listeningStats.collectAsState()
    val playbackProgress by vm.playbackProgress.collectAsState()
    val normalizationMode by vm.normalizationMode.collectAsState()
    val analyzingUri by vm.analyzingUri.collectAsState()
    val autoAnalysisEnabled by vm.autoAnalysisEnabled.collectAsState()
    val reanalysisStatus by vm.reanalysisStatus.collectAsState()
    val autoCoversEnabled by vm.autoCoversEnabled.collectAsState()
    val coverStatus by vm.coverStatus.collectAsState()
    val missingCoverCount = remember(tracks) { tracks.count { it.artworkPath.isNullOrBlank() } }
    val podcastThresholdMinutes by vm.podcastThresholdMinutes.collectAsState()
    val streamCacheSize by vm.streamCacheSize.collectAsState()
    val crossfadeSeconds by vm.crossfadeSeconds.collectAsState()
    val sleepTimerMinutes by vm.sleepTimerMinutes.collectAsState()
    val sleepRemainingMs by vm.sleepRemainingMs.collectAsState()
    val message by vm.message.collectAsState()
    val analyzingTitle = tracks.firstOrNull { it.uri == analyzingUri }?.title
    val pendingAnalysisCount = remember(tracks, analyses) {
        tracks.count { track ->
            (track.uri.startsWith("content://") || track.uri.startsWith("file://")) && analyses[track.uri] == null
        }
    }

    LaunchedEffect(player.queue, player.currentIndex, player.artworkPath) {
        val index = player.currentIndex
        val paths = buildList {
            add(player.artworkPath)
            if (index in player.queue.indices) {
                add(player.queue.getOrNull(index + 1)?.artworkPath)
                add(player.queue.getOrNull(index + 2)?.artworkPath)
                add(player.queue.getOrNull(index - 1)?.artworkPath)
            }
        }
        paths.filterNotNull().filter { it.isNotBlank() }.distinct().forEach { preloadArtwork(it) }
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showDaily by rememberSaveable { mutableStateOf(false) }
    var styleTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var mashupTrackA by remember { mutableStateOf<TrackEntity?>(null) }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    var showWaveMood by rememberSaveable { mutableStateOf(false) }
    var showTasteCalibration by rememberSaveable { mutableStateOf(false) }
    var tasteCalibrationBase by remember { mutableStateOf<List<Float>>(emptyList()) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var trackForPlaylist by remember { mutableStateOf<TrackEntity?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val contentLayer = rememberGraphicsLayer()
    val lastBackdropRecordNs = remember { LongArray(1) }
    var sourcePosition by remember { mutableStateOf(Offset.Zero) }
    val appContext = LocalContext.current
    val permissionScope = rememberCoroutineScope()
    // Потянуть мини-плеер вверх — экран воспроизведения плавно поднимается.
    val miniLift = remember { mutableFloatStateOf(0f) }
    // Свайп влево/вправо по нижней панели — переключение трека.
    val miniSwipe = remember { mutableFloatStateOf(0f) }
    fun settleMiniSwipe() {
        val start = miniSwipe.floatValue
        permissionScope.launch {
            val anim = Animatable(start)
            anim.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) {
                miniSwipe.floatValue = value
            }
        }
    }
    fun settleMiniLift() {
        val start = miniLift.floatValue
        permissionScope.launch {
            val anim = Animatable(start)
            anim.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) {
                miniLift.floatValue = value
            }
        }
    }
    fun notificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    fun openNotificationSettings() {
        runCatching {
            appContext.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    var notificationsGranted by remember { mutableStateOf(notificationPermissionGranted()) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsGranted = notificationPermissionGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsGranted = granted
        if (!granted) {
            permissionScope.launch {
                val result = snackbarHostState.showSnackbar(
                    "Уведомления выключены: значок PureMusic не появится в статус-баре",
                    actionLabel = "Настройки",
                    withDismissAction = true,
                    duration = androidx.compose.material3.SnackbarDuration.Long,
                )
                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    openNotificationSettings()
                }
            }
        }
    }
    LaunchedEffect(player.hasMedia) {
        if (player.hasMedia && !notificationsGranted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importUris(uris)
    }
    val launchImport = { importer.launch(arrayOf("audio/*")) }
    val folderImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::importFolder)
    }
    val launchFolderImport = { folderImporter.launch(null) }
    val backupExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(vm::exportBackup)
    }
    val backupImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importBackup)
    }
    val autoEqImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importAutoEq)
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearMessage()
        }
    }

    // «На каждый день»: собрать или прочитать сегодняшнюю подборку, когда библиотека готова.
    LaunchedEffect(tracks) {
        if (tracks.isNotEmpty()) vm.ensureDailyWave()
    }

    val currentTrack = tracks.firstOrNull { it.uri == player.mediaId }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                Column(
                    Modifier.fillMaxWidth()
                        // Soft scrim behind the floating pills: content fades out instead of
                        // showing sharp, bright fragments between and below the panels.
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.30f to Color.Black.copy(alpha = 0.36f),
                                1f to Color.Black.copy(alpha = 0.90f),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(top = 20.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedVisibility(
                        visible = player.hasMedia,
                        enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
                        exit = slideOutVertically(tween(160)) { it } + fadeOut(tween(160)),
                    ) {
                        val miniShape = RoundedCornerShape(24.dp)
                        GlassSurface(
                            contentLayer = contentLayer,
                            sourcePosition = sourcePosition,
                            modifier = Modifier.fillMaxWidth()
                                .graphicsLayer {
                                    translationY = -miniLift.floatValue
                                    translationX = miniSwipe.floatValue
                                    val scale = 1f + miniLift.floatValue / 800f
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .pointerInput(Unit) {
                                    val threshold = 56.dp.toPx()
                                    val limit = threshold * 2.5f
                                    var dx = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { dx = 0f },
                                        onHorizontalDrag = { change, dragAmount ->
                                            dx += dragAmount
                                            miniSwipe.floatValue = dx.coerceIn(-limit, limit)
                                            change.consume()
                                        },
                                        onDragEnd = {
                                            val total = miniSwipe.floatValue
                                            if (kotlin.math.abs(total) >= threshold) {
                                                if (total < 0f) vm.skipNext() else vm.skipPrevious()
                                            }
                                            settleMiniSwipe()
                                            dx = 0f
                                        },
                                        onDragCancel = {
                                            settleMiniSwipe()
                                            dx = 0f
                                        },
                                    )
                                }
                                .pointerInput(Unit) {
                                    val threshold = 48.dp.toPx()
                                    val maxLift = 24.dp.toPx()
                                    var upward = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { upward = 0f },
                                        onVerticalDrag = { change, dragAmount ->
                                            upward = (upward - dragAmount).coerceAtLeast(0f)
                                            miniLift.floatValue = (
                                                maxLift * (1f - kotlin.math.exp(-upward / (threshold * 1.5f)))
                                                ).coerceAtMost(maxLift)
                                            change.consume()
                                        },
                                        onDragEnd = {
                                            if (upward >= threshold) {
                                                miniLift.floatValue = 0f
                                                showNowPlaying = true
                                            } else {
                                                settleMiniLift()
                                            }
                                            upward = 0f
                                        },
                                        onDragCancel = {
                                            settleMiniLift()
                                            upward = 0f
                                        },
                                    )
                                },
                            shape = miniShape,
                            scrimColor = Color(0xFF0C0C0E).copy(alpha = 0.72f),
                        ) {
                            MiniPlayer(
                                player = player,
                                onOpen = { showNowPlaying = true },
                                onTogglePlay = vm::togglePlayPause,
                                onNext = vm::skipNext,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val navShape = RoundedCornerShape(36.dp)
                    GlassSurface(
                        contentLayer = contentLayer,
                        sourcePosition = sourcePosition,
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        shape = navShape,
                        scrimColor = Color(0xFF0C0C0E).copy(alpha = 0.76f),
                    ) {
                        NavigationBar(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                        ) {
                            MAIN_TABS.forEachIndexed { index, item ->
                                NavigationBarItem(
                                    selected = tab == index,
                                    onClick = { tab = index },
                                    icon = { Icon(item.icon, contentDescription = item.label, modifier = Modifier.size(26.dp)) },
                                    alwaysShowLabel = false,
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = Color.Transparent,
                                        unselectedIconColor = Color(0xFFB8B8BE),
                                        unselectedTextColor = Color(0xFFB8B8BE),
                                    ),
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            val screenPadding = PaddingValues(top = padding.calculateTopPadding())
            Box(
                Modifier.fillMaxSize()
                    .onGloballyPositioned { sourcePosition = it.positionInWindow() }
                    .drawWithContent {
                        // Стеклянные панели (навигация, мини-плеер) читают размытый фон из
                        // contentLayer. Перезаписываем слой не чаще ~60 Гц: на 120 Гц каждый второй
                        // кадр рисует контент напрямую, а размытие берёт предыдущий кадр (разница
                        // в 8 мс под блюром незаметна) — это вдвое дешевле для UI и GPU.
                        val now = System.nanoTime()
                        val lastRecord = lastBackdropRecordNs[0]
                        if (lastRecord == 0L || now - lastRecord >= BACKDROP_RECORD_INTERVAL_NS) {
                            lastBackdropRecordNs[0] = now
                            contentLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(contentLayer)
                        } else {
                            drawContent()
                        }
                    },
            ) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 14 }) togetherWith fadeOut(tween(140))
                },
                label = "mainTabs",
            ) { targetTab ->
                when (targetTab) {
            0 -> HomeScreen(
                padding = screenPadding,
                tracks = tracks,
                analyses = analyses,
                progress = playbackProgress,
                playlistsCount = playlists.size,
                player = player,
                onPlayAll = { vm.playAll() },
                onPlayWave = vm::playMyWave,
                onPlayDaily = { vm.playDaily() },
                onOpenDaily = { showDaily = true },
                dailyEntries = dailyState.entries,
                onPlayTrack = { track, list -> vm.playTrack(track, list) },
                onImport = launchImport,
                onImportFolder = launchFolderImport,
                onToggleLike = vm::toggleLike,
                onAddToPlaylist = { trackForPlaylist = it },
                onPlayNext = vm::playNext,
                onAddToQueue = vm::addToQueue,
                onOpenLibrary = { tab = 2 },
                waveMood = waveMood,
                onOpenWaveSettings = { showWaveMood = true },
                // Когда экран закрыт полноэкранным диалогом/плеером, блик на карточке не
                // анимируем: скрытый экран не должен рендерить 120 кадров/с впустую.
                waveAnimationsEnabled = !showNowPlaying && !showDaily && !showEqualizer &&
                    !showLyrics && !showWaveMood && !showTasteCalibration &&
                    styleTrack == null && mashupTrackA == null && trackForPlaylist == null,
            )
            1 -> SearchScreen(
                padding = screenPadding,
                tracks = tracks,
                player = player,
                vm = vm,
                onPlayTrack = { track, list -> vm.playTrack(track, list) },
                onToggleLike = vm::toggleLike,
                onAddToPlaylist = { trackForPlaylist = it },
                onPlayNext = vm::playNext,
                onAddToQueue = vm::addToQueue,
            )
            2 -> LibraryScreen(
                padding = screenPadding,
                vm = vm,
                tracks = tracks,
                playlists = playlists,
                playlistTracks = playlistTracks,
                selectedPlaylistId = selectedPlaylistId,
                player = player,
                onImport = launchImport,
                onImportFolder = launchFolderImport,
                folderImport = folderImport,
                onCancelFolderImport = vm::cancelFolderImport,
                onOpenSearch = { tab = 1 },
                onPlayWave = vm::playMyWave,
            )
            else -> SettingsScreen(
                padding = screenPadding,
                tracks = tracks,
                playlists = playlists,
                player = player,
                onToggleShuffle = vm::toggleShuffle,
                onCycleRepeat = vm::cycleRepeatMode,
                onExportBackup = { backupExporter.launch("puremusic-backup.json") },
                onImportBackup = { backupImporter.launch(arrayOf("application/json", "text/plain")) },
                onOpenEqualizer = { showEqualizer = true },
                settings = providerSettings,
                onSaveProviderSettings = vm::saveProviderSettings,
                stats = listeningStats,
                normalizationMode = normalizationMode,
                onCycleNormalization = vm::cycleNormalizationMode,
                autoAnalysisEnabled = autoAnalysisEnabled,
                analyzingTitle = analyzingTitle,
                pendingAnalysisCount = pendingAnalysisCount,
                onToggleAutoAnalysis = vm::setAutoAnalysis,
                reanalysisStatus = reanalysisStatus,
                onReanalyzeAll = vm::reanalyzeAllTracks,
                autoCoversEnabled = autoCoversEnabled,
                coverStatus = coverStatus,
                missingCoverCount = missingCoverCount,
                onToggleAutoCovers = vm::setAutoCovers,
                onFetchMissingCovers = vm::fetchMissingCovers,
                notificationsEnabled = notificationsGranted,
                onOpenNotificationSettings = { openNotificationSettings() },
                podcastThresholdMinutes = podcastThresholdMinutes,
                onCyclePodcastThreshold = vm::cyclePodcastThreshold,
                onApplyPodcastRule = vm::applyPodcastRuleToLibrary,
                streamCacheSizeBytes = streamCacheSize,
                onClearStreamCache = vm::clearStreamCache,
                crossfadeSeconds = crossfadeSeconds,
                onCycleCrossfade = vm::cycleCrossfade,
                sleepTimerMinutes = sleepTimerMinutes,
                sleepRemainingMs = sleepRemainingMs,
                onCycleSleepTimer = vm::cycleSleepTimer,
                onShareLibraryCard = vm::shareLibraryCard,
                stemModel = stemModel,
                stemSeparation = stemSeparation,
                onDownloadStemModel = vm::downloadStemModel,
                onCancelStemDownload = vm::cancelStemModelDownload,
                onDeleteStemModel = vm::deleteStemModel,
                onClearStemCache = vm::clearStemCache,
                onCancelStemSeparation = vm::cancelStemSeparation,
                updateChecking = updateChecking,
                onCheckUpdates = vm::checkForUpdatesNow,
                )
            }
            }
            }
        }
        if (showNowPlaying && player.hasMedia) {
            NowPlayingDialog(
                player = player,
                onDismiss = { showNowPlaying = false },
                onTogglePlay = vm::togglePlayPause,
                onPrevious = vm::skipPrevious,
                onNext = vm::skipNext,
                onSeek = vm::seekTo,
                onSeekBy = vm::seekBy,
                onCycleSpeed = vm::cycleSpeed,
                onToggleShuffle = vm::toggleShuffle,
                onCycleRepeat = vm::cycleRepeatMode,
                onPlayAt = vm::playQueueAt,
                onRemoveFromQueue = vm::removeQueueItem,
                onSaveQueueAsPlaylist = vm::saveQueueAsPlaylist,
                onOpenEqualizer = { showEqualizer = true },
                onOpenLyrics = {
                    vm.fetchLyrics()
                    showLyrics = true
                },
                onPlayRadio = vm::playMyWave,
                onOpenStyles = {
                    if (currentTrack != null) {
                        vm.clearStyleRender()
                        styleTrack = currentTrack
                    } else {
                        vm.notify("Стили доступны для треков из библиотеки")
                    }
                },
                onOpenMashup = {
                    if (currentTrack != null) {
                        vm.clearMashupRender()
                        mashupTrackA = currentTrack
                    } else {
                        vm.notify("Миксап доступен для треков из библиотеки")
                    }
                },
                isLiked = currentTrack?.liked == true,
                onToggleLike = { currentTrack?.let { vm.toggleLike(it.uri) } },
                qualityLabel = currentTrack?.let { track ->
                    track.mime?.substringAfter('/')?.uppercase() ?: "Локальный файл"
                } ?: "Поток",
            )
        }
    }

    updateInfo?.let { info ->
        val uriHandler = LocalUriHandler.current
        val updateContext = LocalContext.current
        var resumeTick by remember { mutableIntStateOf(0) }
        DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        val canInstall = remember(resumeTick) { canInstallUpdates(updateContext) }
        // APK скачан — сразу открываем системный установщик (без внешнего браузера).
        LaunchedEffect(updateDownload.filePath, resumeTick) {
            val path = updateDownload.filePath ?: return@LaunchedEffect
            if (installUpdateApk(updateContext, path)) {
                vm.clearUpdateDownload()
                vm.dismissUpdate()
            }
        }
        AlertDialog(
            onDismissRequest = { if (!updateDownload.downloading) vm.dismissUpdate() },
            containerColor = Color(0xFF1C1C1E),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFB8B8BE),
            title = { Text("Вышла версия ${info.version}") },
            text = {
                Column {
                    when {
                        updateDownload.downloading -> {
                            Text("Загрузка обновления… ${updateDownload.progress}%")
                            LinearProgressIndicator(
                                progress = { updateDownload.progress / 100f },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            )
                        }
                        updateDownload.filePath != null -> {
                            Text("Обновление скачано. Установщик откроется автоматически.")
                            if (!canInstall) {
                                Text(
                                    "Разрешите установку неизвестных приложений для PureMusic и вернитесь в приложение.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFFF9F0A),
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                        else -> Text("У вас установлена версия ${BuildConfig.VERSION_NAME}. Обновление скачается внутри приложения.")
                    }
                    updateDownload.error?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFF9F0A),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    val prettyNotes = info.notes.replace(Regex("(?m)^#{1,6}\\s*"), "")
                    if (prettyNotes.isNotBlank() && !updateDownload.downloading) {
                        Text(
                            prettyNotes,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                when {
                    updateDownload.downloading -> {
                        TextButton(onClick = vm::cancelUpdateDownload) { Text("Отменить загрузку") }
                    }
                    updateDownload.filePath != null -> {
                        Button(onClick = {
                            if (canInstall) {
                                val path = updateDownload.filePath.orEmpty()
                                if (installUpdateApk(updateContext, path)) {
                                    vm.clearUpdateDownload()
                                    vm.dismissUpdate()
                                } else {
                                    vm.notify("Не удалось открыть установщик")
                                }
                            } else {
                                openUnknownSourcesSettings(updateContext)
                            }
                        }) { Text(if (canInstall) "Установить" else "Разрешить установку") }
                    }
                    info.downloadUrl == null -> {
                        Button(onClick = {
                            runCatching { uriHandler.openUri(info.releaseUrl) }
                            vm.dismissUpdate()
                        }) { Text("Открыть релиз") }
                    }
                    else -> {
                        Button(onClick = vm::downloadUpdateApk) { Text("Скачать") }
                    }
                }
            },
            dismissButton = {
                if (!updateDownload.downloading && updateDownload.filePath == null) {
                    TextButton(onClick = vm::dismissUpdate) { Text("Позже") }
                }
            },
        )
    }

    styleTrack?.let { track ->
        key(track.uri) {
            TrackStyleDialog(
                track = track,
                state = styleRender,
                gridAvailable = analyses[track.uri]?.beatTimesMs?.isNotBlank() == true,
                modelInstalled = stemModel.installed,
                stemsReady = track.uri in stemSeparation.readyUris,
                stemsBusy = stemSeparation.busy && stemSeparation.trackUri == track.uri,
                stemsProgress = if (stemSeparation.trackUri == track.uri) stemSeparation.progress else 0f,
                stemsError = if (stemSeparation.trackUri == track.uri) stemSeparation.error else null,
                onSeparateStems = { vm.separateStems(track) },
                onCancelStems = vm::cancelStemSeparation,
                onStart = { style, intensity -> vm.renderTrackStyle(track, style, intensity) },
                onDismiss = {
                    styleTrack = null
                    vm.clearStyleRender()
                },
            )
        }
    }

    mashupTrackA?.let { trackA ->
        key(trackA.uri) {
            MashupDialog(
                source = trackA,
                candidates = tracks,
                analyses = analyses,
                state = mashupRender,
                preview = mashupPreview,
                projects = mashupProjects,
                onPreview = { trackB, plan -> vm.previewMashup(trackA, trackB, plan) },
                onStopPreview = vm::stopMashupPreview,
                onSaveProject = { name, plan -> vm.saveMashupProject(name, plan) },
                onDeleteProject = vm::deleteMashupProject,
                onStart = { trackB, plan -> vm.renderMashup(trackA, trackB, plan) },
                onDismiss = {
                    vm.clearMashupRender()
                    mashupTrackA = null
                },
            )
        }
    }

    if (showEqualizer) {
        EqualizerDialog(
            eq = eqState,
            onToggle = vm::setEqEnabled,
            onPreampChange = vm::setEqPreamp,
            onPreset = vm::setEqPreset,
            onBandChange = vm::setEqBand,
            onSelectProfile = vm::setEqProfile,
            onToggleAutoSwitch = vm::setEqAutoSwitch,
            onToggleLimiter = vm::setEqLimiter,
            onToggleCrossfeed = vm::setEqCrossfeed,
            onToggleMaximizer = vm::setEqMaximizer,
            onToggleLoudnessComp = vm::setEqLoudnessComp,
            onResetProfile = vm::resetEqProfile,
            onAutoPreamp = vm::autoEqPreamp,
            onCopyToCustom = vm::copyEqToCustom,
            onOpenTasteCalibration = {
                tasteCalibrationBase = eqState.taste
                showTasteCalibration = true
            },
            onTasteChange = vm::setEqTaste,
            onImportAutoEq = { autoEqImporter.launch(arrayOf("text/plain", "*/*")) },
            connectedDeviceName = connectedDeviceName,
            autoEqState = autoEqState,
            onAutoEqQuery = vm::searchAutoEq,
            onApplyAutoEq = vm::applyOnlineAutoEq,
            onDismiss = { showEqualizer = false },
        )
    }

    val audiblePositionMs = remember(player.mediaId, player.positionMs, player.positionSampledAtMs, player.isPlaying, player.playbackSpeed) { mutableLongStateOf(player.positionMs) }
    LaunchedEffect(player.mediaId, player.positionMs, player.positionSampledAtMs, player.isPlaying, player.playbackSpeed) {
        while (true) {
            audiblePositionMs.longValue = player.positionMs + if (player.isPlaying) ((android.os.SystemClock.elapsedRealtime() - player.positionSampledAtMs) * player.playbackSpeed).toLong() else 0L
            kotlinx.coroutines.delay(33)
        }
    }
    val lyrics = lyricsState
    if (showWaveMood) {
        WaveMoodDialog(
            initialMood = waveMood,
            analyzedCount = tracks.count { analyses[it.uri] != null },
            totalCount = tracks.size,
            onApply = { mood ->
                vm.setWaveMood(mood)
                showWaveMood = false
                vm.playMyWave()
            },
            onDismiss = { showWaveMood = false },
        )
    }
    if (showTasteCalibration) {
        TasteCalibrationDialog(
            initialTaste = tasteCalibrationBase,
            onPreview = vm::previewEqTaste,
            onApply = { taste ->
                vm.applyEqTaste(taste)
                showTasteCalibration = false
            },
            onCancel = { original ->
                vm.previewEqTaste(original)
                showTasteCalibration = false
            },
        )
    }
    androidx.compose.runtime.LaunchedEffect(showLyrics, player.mediaId) {
        if (showLyrics && player.mediaId != null && lyricsState?.mediaId != player.mediaId) vm.fetchLyrics()
    }
    if (showLyrics && lyrics != null) {
        LyricsDialog(
            state = lyrics,
            positionMs = if (lyrics.mediaId == player.mediaId) audiblePositionMs.longValue else 0,
            onSeek = { if (lyrics.mediaId == player.mediaId) vm.seekTo(it) },
            onRetry = vm::retryLyrics,
            onDismiss = {
                vm.closeLyrics()
                showLyrics = false
            },
        )
    }

    if (showDaily) {
        DailyWaveDialog(
            entries = dailyState.entries,
            tracks = tracks,
            loading = dailyState.loading,
            error = dailyState.error,
            onPlayAll = {
                vm.playDaily()
                showDaily = false
            },
            onShuffle = {
                vm.playDaily(shuffled = true)
                showDaily = false
            },
            onPlayAt = { index ->
                vm.playDaily(startAt = index)
                showDaily = false
            },
            onRefresh = vm::refreshDailyWave,
            onDismiss = { showDaily = false },
        )
    }

    trackForPlaylist?.let { track ->
        AddToPlaylistDialog(
            track = track,
            playlists = playlists,
            onAdd = { playlistId -> vm.addToPlaylist(playlistId, track) },
            onCreateAndAdd = { name -> vm.createPlaylistWithTrack(name, track) },
            onDismiss = { trackForPlaylist = null },
        )
    }
}

private const val BACKDROP_RECORD_INTERVAL_NS = 14_000_000L

private fun canInstallUpdates(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

private fun installUpdateApk(context: android.content.Context, path: String): Boolean =
    runCatching {
        val file = java.io.File(path)
        require(file.isFile)
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.isSuccess

private fun openUnknownSourcesSettings(context: android.content.Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
