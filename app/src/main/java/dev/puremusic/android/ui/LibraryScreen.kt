package dev.puremusic.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import dev.puremusic.android.domain.TrackSelection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.puremusic.android.AppViewModel
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.FolderImportUiState
import dev.puremusic.android.data.PlaylistEntity
import dev.puremusic.android.data.PlaybackProgressEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.TrackExporter
import dev.puremusic.android.domain.TrackGroup
import dev.puremusic.android.domain.albumGroups
import dev.puremusic.android.domain.artistGroups
import dev.puremusic.android.domain.TrackSort
import dev.puremusic.android.domain.searchTracks
import dev.puremusic.android.domain.sortTracks
import dev.puremusic.android.playback.PlayerUiState

private enum class LibraryFilter(val label: String) { ALL("Все"), LIKED("Нравится"), PODCASTS("Подкасты"), ALBUMS("Альбомы"), ARTISTS("Исполнители"), PLAYLISTS("Плейлисты") }

@Composable
fun LibraryScreen(
    padding: PaddingValues,
    vm: AppViewModel,
    tracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    playlistTracks: List<TrackEntity>,
    selectedPlaylistId: Long?,
    player: PlayerUiState,
    onImport: () -> Unit,
    onImportFolder: () -> Unit,
    folderImport: FolderImportUiState,
    onCancelFolderImport: () -> Unit,
    onOpenSearch: () -> Unit,
    onPlayWave: () -> Unit,
) {
    var trackForPlaylist by remember { mutableStateOf<TrackEntity?>(null) }
    var trackToEdit by remember { mutableStateOf<TrackEntity?>(null) }
    var trackToAnalyze by remember { mutableStateOf<TrackEntity?>(null) }
    var playlistToDelete by remember { mutableStateOf<PlaylistEntity?>(null) }
    var pendingExport by remember { mutableStateOf<TrackEntity?>(null) }
    var selectedAlbumKey by remember { mutableStateOf<String?>(null) }
    var selectedArtistKey by remember { mutableStateOf<String?>(null) }
    val albums = remember(tracks) { albumGroups(tracks) }
    val artists = remember(tracks) { artistGroups(tracks) }
    val selectedGroup = selectedArtistKey?.let { key -> artists.firstOrNull { it.key == key } }
        ?: selectedAlbumKey?.let { key -> albums.firstOrNull { it.key == key } }
    val analyses by vm.analyses.collectAsState()
    val analyzingUri by vm.analyzingUri.collectAsState()
    val analysisProgress by vm.analysisProgress.collectAsState()
    val progress by vm.playbackProgress.collectAsState()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/*")) { uri ->
        val track = pendingExport
        pendingExport = null
        if (uri != null && track != null) vm.exportTrackTo(track, uri)
    }

    val selectedPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
    if (selectedGroup != null) {
        GroupDetail(
            padding = padding,
            group = selectedGroup,
            player = player,
            analyses = analyses,
            onBack = { selectedAlbumKey = null; selectedArtistKey = null },
            onPlayAll = { vm.playTrack(selectedGroup.tracks.first(), selectedGroup.tracks) },
            onPlayTrack = { track -> vm.playTrack(track, selectedGroup.tracks) },
            onToggleLike = vm::toggleLike,
            onAddToPlaylist = { trackForPlaylist = it },
            onPlayNext = vm::playNext,
            onAddToQueue = vm::addToQueue,
            playlists = playlists,
            onBulkAddToQueue = vm::addTracksToQueue,
            onBulkAddToPlaylist = vm::addTracksToPlaylist,
            onBulkSetLiked = vm::setTracksLiked,
            onBulkDelete = vm::deleteTracks,
        )
    } else if (selectedPlaylist != null) {
        PlaylistDetail(
            padding = padding,
            playlist = selectedPlaylist,
            tracks = playlistTracks,
            player = player,
            onBack = vm::closePlaylist,
            onPlayAll = vm::playPlaylist,
            onPlayTrack = { track -> vm.playTrack(track, playlistTracks) },
            onToggleLike = vm::toggleLike,
            onAddToPlaylist = { trackForPlaylist = it },
            onPlayNext = vm::playNext,
            onAddToQueue = vm::addToQueue,
            onRemove = { track -> vm.removeFromPlaylist(selectedPlaylist.id, track) },
            onDelete = { playlistToDelete = selectedPlaylist },
            playlists = playlists,
            onBulkAddToQueue = vm::addTracksToQueue,
            onBulkAddToPlaylist = vm::addTracksToPlaylist,
            onBulkSetLiked = vm::setTracksLiked,
        )
    } else {
        LibraryRoot(
            padding = padding,
            tracks = tracks,
            playlists = playlists,
            albums = albums,
            artists = artists,
            analyses = analyses,
            player = player,
            onOpenAlbum = { selectedAlbumKey = it },
            onOpenArtist = { selectedArtistKey = it },
            onOpenSearch = onOpenSearch,
            onPlayWave = onPlayWave,
            onImport = onImport,
            onImportFolder = onImportFolder,
            folderImport = folderImport,
            onCancelFolderImport = onCancelFolderImport,
            onPlayTrack = vm::playTrack,
            onPlayAll = vm::playAll,
            onToggleLike = vm::toggleLike,
            onAddToPlaylist = { trackForPlaylist = it },
            onPlayNext = vm::playNext,
            onAddToQueue = vm::addToQueue,
            onAnalyzeTrack = { trackToAnalyze = it },
            onTogglePodcast = vm::togglePodcast,
            progress = progress,
            onShareTrack = vm::shareTrack,
            onShareCardTrack = vm::shareTrackCard,
            onExportTrack = { track ->
                pendingExport = track
                exportLauncher.launch(TrackExporter.suggestedFileName(track))
            },
            onEditTrack = { trackToEdit = it },
            onDeleteTrack = vm::deleteTrack,
            onOpenPlaylist = vm::openPlaylist,
            onDeletePlaylist = { playlistToDelete = it },
            onCreatePlaylist = vm::createPlaylist,
            onBulkAddToQueue = vm::addTracksToQueue,
            onBulkAddToPlaylist = vm::addTracksToPlaylist,
            onBulkSetLiked = vm::setTracksLiked,
            onBulkDelete = vm::deleteTracks,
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
    trackToEdit?.let { track ->
        EditTrackDialog(
            track = track,
            onSave = { title, artist, album -> vm.updateMetadata(track, title, artist, album) },
            onDismiss = { trackToEdit = null },
        )
    }
    playlistToDelete?.let { playlist ->
        ConfirmDialog(
            title = "Удалить плейлист?",
            text = "«${playlist.name}» будет удалён. Треки останутся в библиотеке.",
            confirmLabel = "Удалить",
            onConfirm = { vm.deletePlaylist(playlist.id) },
            onDismiss = { playlistToDelete = null },
        )
    }
    trackToAnalyze?.let { track ->
        AnalysisDialog(
            track = track,
            analysis = analyses[track.uri],
            analyzing = analyzingUri == track.uri,
            progress = if (analyzingUri == track.uri) analysisProgress else null,
            onAnalyze = { vm.analyzeTrack(track) },
            onDismiss = { trackToAnalyze = null },
        )
    }
}

@Composable
private fun LibraryRoot(
    padding: PaddingValues,
    tracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    albums: List<TrackGroup>,
    artists: List<TrackGroup>,
    analyses: Map<String, AnalysisEntity>,
    player: PlayerUiState,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onPlayWave: () -> Unit,
    onImport: () -> Unit,
    onImportFolder: () -> Unit,
    folderImport: FolderImportUiState,
    onCancelFolderImport: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayAll: (List<TrackEntity>) -> Unit,
    onToggleLike: (String) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onAnalyzeTrack: (TrackEntity) -> Unit,
    onTogglePodcast: (TrackEntity) -> Unit,
    progress: Map<String, PlaybackProgressEntity>,
    onShareTrack: (TrackEntity) -> Unit,
    onShareCardTrack: (TrackEntity) -> Unit,
    onExportTrack: (TrackEntity) -> Unit,
    onEditTrack: (TrackEntity) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onDeletePlaylist: (PlaylistEntity) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onBulkAddToQueue: (List<TrackEntity>) -> Unit,
    onBulkAddToPlaylist: (Long, List<TrackEntity>) -> Unit,
    onBulkSetLiked: (List<TrackEntity>, Boolean) -> Unit,
    onBulkDelete: (List<TrackEntity>) -> Unit,
) {
    var filterName by rememberSaveable { mutableStateOf(LibraryFilter.ALL.name) }
    var sortName by rememberSaveable { mutableStateOf(TrackSort.RECENT.name) }
    var sortMenu by remember { mutableStateOf(false) }
    var newPlaylistName by rememberSaveable { mutableStateOf("") }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }
    fun finishSelection() {
        selectionMode = false
        selectedUris = emptySet()
    }
    val filter = LibraryFilter.valueOf(filterName)
    val sort = TrackSort.valueOf(sortName)
    LaunchedEffect(filter) { finishSelection() }

    Column(Modifier.fillMaxSize().padding(padding)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(onClick = onImport) {
                Icon(Icons.Outlined.Add, contentDescription = "Импортировать музыку", tint = Color.White)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            CircleIconButton(onClick = onImportFolder) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = "Импортировать папку с музыкой", tint = Color.White)
            }
            Text(
                "Моё",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            CircleIconButton(onClick = onOpenSearch) {
                Icon(Icons.Outlined.Search, contentDescription = "Поиск", tint = Color.White)
            }
            Box(Modifier.size(42.dp))
        }
        if (folderImport.running) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (folderImport.total > 0) "Импорт папки: ${folderImport.done} из ${folderImport.total}" else "Сканирование папки…",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancelFolderImport) { Text("Отменить") }
                }
                if (folderImport.total > 0) {
                    LinearProgressIndicator(
                        progress = { folderImport.done.toFloat() / folderImport.total.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (folderImport.currentName.isNotBlank()) {
                    Text(
                        folderImport.currentName,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8E8E93),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                .height(62.dp).clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onPlayWave)
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Column {
                Text(
                    "Моя волна по коллекции",
                    color = Color.Black.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(22.dp))
                    Text("Моё", color = Color.Black, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibraryFilter.entries.forEach { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = { filterName = item.name },
                    label = { Text(item.label) },
                )
            }
        }

        if (filter == LibraryFilter.ALBUMS || filter == LibraryFilter.ARTISTS) {
            val groups = if (filter == LibraryFilter.ALBUMS) albums else artists
            if (groups.isEmpty()) {
                EmptyState(
                    if (filter == LibraryFilter.ALBUMS) "Нет альбомов" else "Нет исполнителей",
                    "Импортируйте треки с метаданными альбома/исполнителя.",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(groups, key = { it.key }) { group ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (filter == LibraryFilter.ALBUMS) onOpenAlbum(group.key) else onOpenArtist(group.key)
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(group.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(group.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        } else if (filter == LibraryFilter.PLAYLISTS) {
            PlaylistsPane(
                playlists = playlists,
                newName = newPlaylistName,
                onNameChange = { newPlaylistName = it },
                onCreate = {
                    if (newPlaylistName.isNotBlank()) {
                        onCreatePlaylist(newPlaylistName)
                        newPlaylistName = ""
                    }
                },
                onOpen = onOpenPlaylist,
                onDelete = onDeletePlaylist,
            )
        } else {
            val base = when (filter) {
                LibraryFilter.LIKED -> tracks.filter { it.liked }
                LibraryFilter.PODCASTS -> tracks.filter { it.isPodcast }
                else -> tracks
            }
            val shown = remember(base, sort, analyses) { sortTracks(base, sort, analyses) }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    Text(
                        "Выбрано: ${shown.count { it.uri in selectedUris }}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF8E8E93),
                        modifier = Modifier.weight(1f),
                    )
                    if (shown.isNotEmpty()) {
                        TextButton(onClick = {
                            selectedUris = TrackSelection.toggleAll(selectedUris, shown.map { it.uri })
                        }) {
                            Text(if (shown.all { it.uri in selectedUris }) "Снять" else "Все")
                        }
                    }
                    TextButton(onClick = { finishSelection() }) { Text("Отмена") }
                } else {
                    Text(
                        "Треков: ${shown.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF8E8E93),
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        TextButton(onClick = { sortMenu = true }) { Text(sort.label, color = MaterialTheme.colorScheme.primary) }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            TrackSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    onClick = { sortName = option.name; sortMenu = false },
                                )
                            }
                        }
                    }
                    if (shown.isNotEmpty()) {
                        TextButton(onClick = { selectionMode = true }) { Text("Выбрать") }
                    }
                }
            }
            if (shown.isNotEmpty()) {
                BulkSelectionControls(
                    selectionMode = selectionMode,
                    showHeader = false,
                    selectedUris = selectedUris,
                    shownTracks = shown,
                    playlists = playlists,
                    destructiveLabel = "Удалить",
                    destructiveConfirmTitle = "Удалить из библиотеки?",
                    destructiveConfirmText = { count -> "Будет удалено треков: $count. Импортированные копии файлов также удаляются." },
                    destructiveConfirmLabel = "Удалить",
                    onSelectionModeChange = { enabled ->
                        selectionMode = enabled
                        if (!enabled) selectedUris = emptySet()
                    },
                    onSelectionChange = { selectedUris = it },
                    onBulkAddToQueue = onBulkAddToQueue,
                    onBulkAddToPlaylist = onBulkAddToPlaylist,
                    onBulkSetLiked = onBulkSetLiked,
                    onBulkDestructive = onBulkDelete,
                )
            }
            if (shown.isEmpty()) {
                EmptyState(
                    when {
                        tracks.isEmpty() -> "Библиотека пуста"
                        filter == LibraryFilter.LIKED -> "Нет избранных треков"
                        filter == LibraryFilter.PODCASTS -> "Нет подкастов"
                        else -> "Нет треков"
                    },
                    when {
                        tracks.isEmpty() -> "Нажмите «+» и выберите аудиофайлы или кнопку с папкой, чтобы импортировать всю папку."
                        filter == LibraryFilter.LIKED -> "Добавляйте треки в избранное через меню «⋯»."
                        filter == LibraryFilter.PODCASTS -> "Отметьте длинные записи как подкаст в меню «⋯»."
                        else -> "Добавьте музыку через импорт."
                    },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 190.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(shown, key = { it.uri }) { track ->
                        TrackRow(
                            track = track,
                            isCurrent = track.uri == player.mediaId,
                            analysis = analyses[track.uri],
                            progressFraction = progress[track.uri]?.let { p ->
                                if (p.durationMs > 0L) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else null
                            },
                            onClick = { onPlayTrack(track, shown) },
                            onToggleLike = { onToggleLike(track.uri) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onAnalyze = { onAnalyzeTrack(track) },
                            onTogglePodcast = { onTogglePodcast(track) },
                            onShare = { onShareTrack(track) },
                            onShareCard = { onShareCardTrack(track) },
                            onExport = { onExportTrack(track) },
                            onEdit = { onEditTrack(track) },
                            onDelete = { onDeleteTrack(track) },
                            selectionMode = selectionMode,
                            selected = track.uri in selectedUris,
                            onToggleSelect = { selectedUris = TrackSelection.toggle(selectedUris, track.uri) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsPane(
    playlists: List<PlaylistEntity>,
    newName: String,
    onNameChange: (String) -> Unit,
    onCreate: () -> Unit,
    onOpen: (Long) -> Unit,
    onDelete: (PlaylistEntity) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = onNameChange,
                label = { Text("Новый плейлист") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onCreate, enabled = newName.isNotBlank()) { Text("Создать") }
        }
        if (playlists.isEmpty()) {
            EmptyState("Плейлистов пока нет", "Создайте плейлист и добавляйте в него треки из библиотеки через меню «⋯».")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 190.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(playlists, key = { it.id }) { playlist ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(playlist.id) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Плейлист", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onDelete(playlist) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Удалить плейлист")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupDetail(
    padding: PaddingValues,
    group: TrackGroup,
    player: PlayerUiState,
    analyses: Map<String, AnalysisEntity>,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onToggleLike: (String) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    playlists: List<PlaylistEntity>,
    onBulkAddToQueue: (List<TrackEntity>) -> Unit,
    onBulkAddToPlaylist: (Long, List<TrackEntity>) -> Unit,
    onBulkSetLiked: (List<TrackEntity>, Boolean) -> Unit,
    onBulkDelete: (List<TrackEntity>) -> Unit,
) {
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }
    fun finishSelection() {
        selectionMode = false
        selectedUris = emptySet()
    }
    LaunchedEffect(group.key) { finishSelection() }
    Column(Modifier.fillMaxSize().padding(padding)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Назад") }
            Column(Modifier.weight(1f)) {
                Text(
                    group.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    group.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Треков: ${group.tracks.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onPlayAll, enabled = group.tracks.isNotEmpty()) { Text("Слушать всё") }
        }
        if (group.tracks.isNotEmpty()) {
            BulkSelectionControls(
                selectionMode = selectionMode,
                selectedUris = selectedUris,
                shownTracks = group.tracks,
                playlists = playlists,
                destructiveLabel = "Удалить",
                destructiveConfirmTitle = "Удалить из библиотеки?",
                destructiveConfirmText = { count -> "Будет удалено треков: $count. Импортированные копии файлов также удаляются." },
                destructiveConfirmLabel = "Удалить",
                onSelectionModeChange = { enabled ->
                    selectionMode = enabled
                    if (!enabled) selectedUris = emptySet()
                },
                onSelectionChange = { selectedUris = it },
                onBulkAddToQueue = onBulkAddToQueue,
                onBulkAddToPlaylist = onBulkAddToPlaylist,
                onBulkSetLiked = onBulkSetLiked,
                onBulkDestructive = onBulkDelete,
            )
        }
        if (group.tracks.isEmpty()) {
            EmptyState("Нет треков", "В этой группе пока нет композиций.")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 190.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(group.tracks, key = { it.uri }) { track ->
                    TrackRow(
                        track = track,
                        isCurrent = track.uri == player.mediaId,
                        analysis = analyses[track.uri],
                        onClick = { onPlayTrack(track) },
                        onToggleLike = { onToggleLike(track.uri) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        selectionMode = selectionMode,
                        selected = track.uri in selectedUris,
                        onToggleSelect = { selectedUris = TrackSelection.toggle(selectedUris, track.uri) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CircleIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape)
            .background(Color(0xFF1C1C1E))
            .border(0.5.dp, Color.White.copy(alpha = 0.08f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun PlaylistDetail(
    padding: PaddingValues,
    playlist: PlaylistEntity,
    tracks: List<TrackEntity>,
    player: PlayerUiState,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onToggleLike: (String) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onRemove: (TrackEntity) -> Unit,
    onDelete: () -> Unit,
    playlists: List<PlaylistEntity>,
    onBulkAddToQueue: (List<TrackEntity>) -> Unit,
    onBulkAddToPlaylist: (Long, List<TrackEntity>) -> Unit,
    onBulkSetLiked: (List<TrackEntity>, Boolean) -> Unit,
) {
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }
    fun finishSelection() {
        selectionMode = false
        selectedUris = emptySet()
    }
    LaunchedEffect(playlist.id) { finishSelection() }
    Column(Modifier.fillMaxSize().padding(padding)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Назад") }
            Text(
                playlist.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, contentDescription = "Удалить плейлист") }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Треков: ${tracks.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onPlayAll, enabled = tracks.isNotEmpty()) { Text("Слушать плейлист") }
        }
        if (tracks.isNotEmpty()) {
            BulkSelectionControls(
                selectionMode = selectionMode,
                selectedUris = selectedUris,
                shownTracks = tracks,
                playlists = playlists,
                destructiveLabel = "Убрать",
                destructiveConfirmTitle = "Убрать из плейлиста?",
                destructiveConfirmText = { count -> "Будет убрано треков: $count. Треки останутся в библиотеке." },
                destructiveConfirmLabel = "Убрать",
                onSelectionModeChange = { enabled ->
                    selectionMode = enabled
                    if (!enabled) selectedUris = emptySet()
                },
                onSelectionChange = { selectedUris = it },
                onBulkAddToQueue = onBulkAddToQueue,
                onBulkAddToPlaylist = onBulkAddToPlaylist,
                onBulkSetLiked = onBulkSetLiked,
                onBulkDestructive = { items -> items.forEach { onRemove(it) } },
            )
        }
        if (tracks.isEmpty()) {
            EmptyState("Плейлист пуст", "Добавьте треки из библиотеки через меню «⋯» → «В плейлист».")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 190.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(tracks, key = { it.uri }) { track ->
                    TrackRow(
                        track = track,
                        isCurrent = track.uri == player.mediaId,
                        onClick = { onPlayTrack(track) },
                        onToggleLike = { onToggleLike(track.uri) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onRemove = { onRemove(track) },
                        selectionMode = selectionMode,
                        selected = track.uri in selectedUris,
                        onToggleSelect = { selectedUris = TrackSelection.toggle(selectedUris, track.uri) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BulkSelectionControls(
    selectionMode: Boolean,
    showHeader: Boolean = true,
    selectedUris: Set<String>,
    shownTracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    destructiveLabel: String,
    destructiveConfirmTitle: String,
    destructiveConfirmText: (Int) -> String,
    destructiveConfirmLabel: String,
    onSelectionModeChange: (Boolean) -> Unit,
    onSelectionChange: (Set<String>) -> Unit,
    onBulkAddToQueue: (List<TrackEntity>) -> Unit,
    onBulkAddToPlaylist: (Long, List<TrackEntity>) -> Unit,
    onBulkSetLiked: (List<TrackEntity>, Boolean) -> Unit,
    onBulkDestructive: (List<TrackEntity>) -> Unit,
) {
    var playlistPicker by remember { mutableStateOf<List<TrackEntity>?>(null) }
    var destructiveConfirm by remember { mutableStateOf<List<TrackEntity>?>(null) }
    val selectedTracks = shownTracks.filter { it.uri in selectedUris }
    val allSelectedLiked = TrackSelection.allLiked(selectedTracks, selectedUris)
    fun finish() {
        onSelectionModeChange(false)
        onSelectionChange(emptySet())
    }
    if (showHeader) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                Text(
                    "Выбрано: ${selectedTracks.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    onSelectionChange(TrackSelection.toggleAll(selectedUris, shownTracks.map { it.uri }))
                }) {
                    Text(if (shownTracks.isNotEmpty() && shownTracks.all { it.uri in selectedUris }) "Снять" else "Все")
                }
                TextButton(onClick = { finish() }) { Text("Отмена") }
            } else {
                Box(Modifier.weight(1f))
                TextButton(onClick = { onSelectionModeChange(true) }) { Text("Выбрать") }
            }
        }
    }
    if (selectionMode) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onBulkAddToQueue(selectedTracks); finish() },
                    enabled = selectedTracks.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("В очередь", maxLines = 1) }
                OutlinedButton(
                    onClick = { playlistPicker = selectedTracks },
                    enabled = selectedTracks.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("В плейлист", maxLines = 1) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onBulkSetLiked(selectedTracks, !allSelectedLiked); finish() },
                    enabled = selectedTracks.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text(if (allSelectedLiked) "Из избранного" else "В избранное", maxLines = 1) }
                OutlinedButton(
                    onClick = { destructiveConfirm = selectedTracks },
                    enabled = selectedTracks.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text(destructiveLabel, color = Color(0xFFFF453A), maxLines = 1) }
            }
        }
    }
    playlistPicker?.let { picks ->
        AlertDialog(
            onDismissRequest = { playlistPicker = null },
            title = { Text("В плейлист (${picks.size})") },
            text = {
                if (playlists.isEmpty()) {
                    Text("Плейлистов пока нет — создайте его во вкладке «Плейлисты».")
                } else {
                    Column {
                        playlists.forEach { playlist ->
                            TextButton(
                                onClick = {
                                    onBulkAddToPlaylist(playlist.id, picks)
                                    playlistPicker = null
                                    finish()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(playlist.name, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPicker = null }) { Text("Закрыть") }
            },
        )
    }
    destructiveConfirm?.let { toHandle ->
        ConfirmDialog(
            title = destructiveConfirmTitle,
            text = destructiveConfirmText(toHandle.size),
            confirmLabel = destructiveConfirmLabel,
            onConfirm = {
                onBulkDestructive(toHandle)
                destructiveConfirm = null
                finish()
            },
            onDismiss = { destructiveConfirm = null },
        )
    }
}
