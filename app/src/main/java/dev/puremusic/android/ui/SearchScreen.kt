package dev.puremusic.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.puremusic.android.AppViewModel
import dev.puremusic.android.DownloadUiState
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.domain.searchTracks
import dev.puremusic.android.playback.PlayerUiState
import dev.puremusic.android.source.OnlineTrack
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    padding: PaddingValues,
    tracks: List<TrackEntity>,
    player: PlayerUiState,
    vm: AppViewModel,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onToggleLike: (String) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var onlineSourceId by rememberSaveable { mutableStateOf("jamendo") }
    val results = remember(query, tracks) { searchTracks(tracks, query) }
    val yandexState by vm.yandexState.collectAsState()
    val onlineState by vm.onlineState.collectAsState()
    val providerSettings by vm.providerSettings.collectAsState()
    val downloadState by vm.downloadState.collectAsState()
    val analyses by vm.analyses.collectAsState()
    val searchHistory by vm.searchHistory.collectAsState()

    LaunchedEffect(mode) {
        // Opening the Yandex Music tab loads «Мне нравится» first.
        if (mode == 1) vm.loadYandexLikes()
    }

    LaunchedEffect(mode, query) {
        if (mode == 1) {
            if (query.trim().length >= 2) {
                delay(700)
                vm.searchYandex(query)
            } else {
                vm.searchYandex("")
            }
        }
    }

    LaunchedEffect(mode, query, onlineSourceId) {
        if (mode == 2) {
            if (query.trim().length >= 2) {
                delay(700)
                vm.searchOnline(onlineSourceId, query)
            } else {
                vm.searchOnline(onlineSourceId, "")
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
        Text(
            "Поиск",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) vm.addSearchQuery(query) }),
            label = { Text(when (mode) { 0 -> "Название, исполнитель или альбом" 1 -> "Поиск в Яндекс Музыке" else -> "Поиск в онлайн-каталогах" }) },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Локально") })
            FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Яндекс Музыка") })
            FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("Онлайн") })
        }
        if (query.isBlank() && searchHistory.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                searchHistory.forEach { term ->
                    FilterChip(selected = false, onClick = { query = term }, label = { Text(term) })
                }
                TextButton(onClick = vm::clearSearchHistory) { Text("Очистить") }
            }
        }

        if (mode == 0) {
            Text(
                if (query.isBlank()) "Все треки · ${results.size}" else "Найдено: ${results.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            if (tracks.isEmpty()) {
                EmptyState("Нет треков для поиска", "Сначала импортируйте аудио во вкладке «Моё».")
            } else if (results.isEmpty()) {
                EmptyState("Ничего не найдено", "Попробуйте другое написание, латиницу или кириллицу — поиск понимает транслитерацию, опечатки и раскладку.")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 190.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(results, key = { it.uri }) { track ->
                        TrackRow(
                            track = track,
                            isCurrent = track.uri == player.mediaId,
                            analysis = analyses[track.uri],
                            onClick = {
                                if (query.isNotBlank()) vm.addSearchQuery(query)
                                onPlayTrack(track, results)
                            },
                            onToggleLike = { onToggleLike(track.uri) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                        )
                    }
                }
            }
        } else if (mode == 1) {
            val searchingYandex = query.trim().length >= 2
            if (!searchingYandex) {
                // No query yet: show liked tracks from Yandex Music.
                when {
                    yandexState.likesLoading && yandexState.likes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    yandexState.likes.isEmpty() -> EmptyState(
                        "Любимые треки из Яндекс Музыки",
                        yandexState.likesError
                            ?: "В «Мне нравится» пока нет треков. Введите минимум 2 символа, чтобы искать по каталогу Яндекс Музыки.",
                    )
                    else -> {
                        if (yandexState.likesError != null) {
                            Text(
                                yandexState.likesError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        OnlineResults(
                            results = yandexState.likes,
                            resolvingId = yandexState.resolvingId,
                            playError = yandexState.playError,
                            downloadState = downloadState,
                            header = "Мне нравится · ${yandexState.likes.size}",
                            onDownload = vm::downloadYandexTrack,
                            onPlay = vm::playYandexTrack,
                        )
                    }
                }
            } else {
                when {
                    yandexState.searching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    yandexState.searchError != null -> EmptyState("Не удалось выполнить поиск", yandexState.searchError.orEmpty())
                    else -> OnlineResults(
                        results = yandexState.searchResults,
                        resolvingId = yandexState.resolvingId,
                        playError = yandexState.playError,
                        downloadState = downloadState,
                        onDownload = vm::downloadYandexTrack,
                        onPlay = { track ->
                            if (query.isNotBlank()) vm.addSearchQuery(query)
                            vm.playYandexTrack(track)
                        },
                    )
                }
            }
        } else {
            val currentSource = vm.onlineSourceList.firstOrNull { it.id == onlineSourceId }
            val configured = when (onlineSourceId) {
                "jamendo" -> providerSettings.jamendoClientId.isNotBlank()
                "soundcloud" -> providerSettings.soundcloudClientId.isNotBlank()
                "yandex" -> providerSettings.yandexToken.isNotBlank()
                else -> false
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                vm.onlineSourceList.forEach { source ->
                    FilterChip(
                        selected = onlineSourceId == source.id,
                        onClick = { onlineSourceId = source.id },
                        label = { Text(source.title) },
                    )
                }
            }
            when {
                !configured && query.trim().length >= 2 -> EmptyState(
                    "${currentSource?.title.orEmpty()} не настроен",
                    currentSource?.setupHint().orEmpty(),
                )
                query.trim().length < 2 -> EmptyState(
                    "Поиск в ${currentSource?.title.orEmpty()}",
                    currentSource?.setupHint().orEmpty() + " Введите минимум 2 символа.",
                )
                onlineState.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                onlineState.error != null -> EmptyState("Не удалось выполнить поиск", onlineState.error.orEmpty())
                else -> OnlineResults(
                    results = onlineState.results,
                    resolvingId = onlineState.resolvingId,
                    playError = onlineState.playError,
                    downloadState = downloadState,
                    onDownload = vm::downloadOnlineTrack,
                    onPlay = { track ->
                        if (query.isNotBlank()) vm.addSearchQuery(query)
                        vm.playOnlineTrack(track)
                    },
                )
            }
        }
    }
}

@Composable
private fun OnlineResults(
    results: List<OnlineTrack>,
    resolvingId: String?,
    playError: String?,
    downloadState: DownloadUiState,
    onDownload: (OnlineTrack) -> Unit,
    onPlay: (OnlineTrack) -> Unit,
    header: String = "Найдено треков: ${results.size}",
) {
    if (results.isEmpty()) {
        EmptyState("Ничего не найдено", "Попробуйте другой запрос или выберите другой источник.")
        return
    }
    if (playError != null) {
        Text(
            playError,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
    Text(
        header,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 190.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(results, key = { "${it.id}-${it.streamUrl}" }) { track ->
            GlassCard(onClick = { onPlay(track) }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(track.artist, track.album, formatDuration(track.durationMs))
                                .filter { it.isNotBlank() && it != "0:00" }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (resolvingId == track.id) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        val key = "online:${track.id}"
                        val downloading = downloadState.activeKey == key
                        if (downloading) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                Text("${downloadState.progress ?: 0}%", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            IconButton(onClick = { onDownload(track) }, enabled = downloadState.activeKey == null) {
                                Icon(
                                    if (downloadState.completedKeys.contains(key)) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
                                    contentDescription = "Скачать в библиотеку",
                                    tint = if (downloadState.completedKeys.contains(key)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
