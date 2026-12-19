package dev.puremusic.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import dev.puremusic.android.BuildConfig
import dev.puremusic.android.CoverFetchStatus
import dev.puremusic.android.ProviderSettings
import dev.puremusic.android.ReanalysisStatus
import dev.puremusic.android.StemModelUiState
import dev.puremusic.android.StemSeparationUiState
import dev.puremusic.android.data.PlaylistEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.domain.ListeningStats
import dev.puremusic.android.domain.NormalizationMode
import dev.puremusic.android.domain.crossfadeLabel
import dev.puremusic.android.domain.formatSleepRemaining
import dev.puremusic.android.domain.podcastThresholdLabel
import dev.puremusic.android.domain.sleepTimerLabel
import dev.puremusic.android.playback.PlayerUiState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    padding: PaddingValues,
    tracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    player: PlayerUiState,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onOpenEqualizer: () -> Unit,
    settings: ProviderSettings,
    onSaveProviderSettings: (String, String, String) -> Unit,
    stats: ListeningStats,
    normalizationMode: NormalizationMode,
    onCycleNormalization: () -> Unit,
    autoAnalysisEnabled: Boolean,
    analyzingTitle: String?,
    pendingAnalysisCount: Int,
    onToggleAutoAnalysis: (Boolean) -> Unit,
    reanalysisStatus: ReanalysisStatus,
    onReanalyzeAll: () -> Unit,
    autoCoversEnabled: Boolean,
    coverStatus: CoverFetchStatus,
    missingCoverCount: Int,
    onToggleAutoCovers: (Boolean) -> Unit,
    onFetchMissingCovers: () -> Unit,
    notificationsEnabled: Boolean,
    onOpenNotificationSettings: () -> Unit,
    podcastThresholdMinutes: Int,
    onCyclePodcastThreshold: () -> Unit,
    onApplyPodcastRule: () -> Unit,
    streamCacheSizeBytes: Long,
    onClearStreamCache: () -> Unit,
    crossfadeSeconds: Int,
    onCycleCrossfade: () -> Unit,
    sleepTimerMinutes: Int,
    sleepRemainingMs: Long,
    onCycleSleepTimer: () -> Unit,
    onShareLibraryCard: () -> Unit,
    stemModel: StemModelUiState,
    stemSeparation: StemSeparationUiState,
    onDownloadStemModel: () -> Unit,
    onCancelStemDownload: () -> Unit,
    onDeleteStemModel: () -> Unit,
    onClearStemCache: () -> Unit,
    onCancelStemSeparation: () -> Unit,
    updateChecking: Boolean = false,
    onCheckUpdates: () -> Unit = {},
) {
    val likedCount = tracks.count { it.liked }
    val totalBytes = tracks.sumOf { it.sizeBytes }
    var jamendoKey by rememberSaveable { mutableStateOf(settings.jamendoClientId) }
    var soundcloudKey by rememberSaveable { mutableStateOf(settings.soundcloudClientId) }
    var yandexToken by rememberSaveable { mutableStateOf(settings.yandexToken) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 200.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, fontSize = 34.sp, color = Color.White)
                Text(
                    "PureMusic · локальная библиотека",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                )
            }
        }

        item {
            SettingsGroup(title = "Плеер", initiallyExpanded = true) {
                ToggleSetting("Случайный порядок", player.shuffle, { onToggleShuffle() })
                ActionSetting(
                    title = "Повтор",
                    value = when (player.repeatMode) {
                        Player.REPEAT_MODE_ALL -> "все треки"
                        Player.REPEAT_MODE_ONE -> "один трек"
                        else -> "выкл"
                    },
                    onClick = onCycleRepeat,
                )
                ActionSetting("Эквалайзер", "открыть", onOpenEqualizer)
                ActionSetting("Нормализация громкости", normalizationMode.label, onCycleNormalization)
                ActionSetting("Переходы между треками", crossfadeLabel(crossfadeSeconds), onCycleCrossfade)
                ActionSetting(
                    title = "Таймер сна",
                    value = if (sleepTimerMinutes > 0) formatSleepRemaining(sleepRemainingMs) else sleepTimerLabel(0),
                    onClick = onCycleSleepTimer,
                )
            }
        }

        item {
            SettingsGroup(title = "Библиотека") {
                InfoRow("Треков", tracks.size.toString())
                InfoRow("В избранном", likedCount.toString())
                InfoRow("Плейлистов", playlists.size.toString())
                InfoRow("Размер аудио", formatBytes(totalBytes))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) { Text("Экспорт") }
                    OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) { Text("Импорт") }
                }
                OutlinedButton(onClick = onShareLibraryCard, modifier = Modifier.fillMaxWidth()) {
                    Text("Поделиться карточкой библиотеки")
                }
                Text(
                    "Резервная копия содержит метаданные, избранное и плейлисты в JSON; аудиофайлы остаются на устройстве.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsGroup(title = "Анализ аудио") {
                ToggleSetting("Автоанализ новых треков", autoAnalysisEnabled, onToggleAutoAnalysis)
                Text(
                    when {
                        analyzingTitle != null -> "Анализируется: $analyzingTitle"
                        reanalysisStatus.remaining > 0 -> "Переанализ: ${reanalysisStatus.remaining} из ${reanalysisStatus.total}"
                        pendingAnalysisCount > 0 && autoAnalysisEnabled -> "В очереди: $pendingAnalysisCount"
                        autoAnalysisEnabled -> "Все локальные треки проанализированы"
                        else -> "Автоанализ выключен"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onReanalyzeAll,
                    enabled = reanalysisStatus.remaining == 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (reanalysisStatus.remaining > 0) {
                            "Переанализ: осталось ${reanalysisStatus.remaining} из ${reanalysisStatus.total}"
                        } else {
                            "Переанализировать все треки"
                        },
                    )
                }
            }
        }

        item {
            SettingsGroup(title = "Стемы") {
                Text(
                    when {
                        stemModel.downloading -> "Загрузка модели HTDemucs… ${stemModel.progress}%"
                        stemModel.installed -> "Модель HTDemucs v4: ${formatBytes(stemModel.sizeBytes)}"
                        else -> "Модель HTDemucs v4 не скачана (158 МБ)"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
                if (stemModel.downloading) {
                    LinearProgressIndicator(
                        progress = { stemModel.progress / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    OutlinedButton(
                        onClick = onCancelStemDownload,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text("Отменить загрузку") }
                } else if (stemModel.installed) {
                    OutlinedButton(
                        onClick = onDeleteStemModel,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text("Удалить модель") }
                } else {
                    Button(
                        onClick = onDownloadStemModel,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text("Скачать модель HTDemucs (158 МБ)") }
                }
                stemModel.error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9F0A),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    "Разделение на стемы идёт на устройстве без интернета: ударные, бас, остальное и вокал. " +
                        "Модель ONNX (MIT, StemSplit) скачивается один раз и проверяется по SHA-256.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (stemSeparation.busy) {
                    Text(
                        "Разделение: ${(stemSeparation.progress * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    LinearProgressIndicator(
                        progress = { stemSeparation.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    OutlinedButton(
                        onClick = onCancelStemSeparation,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text("Отменить разделение") }
                }
                stemSeparation.error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9F0A),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.padding(top = 6.dp))
                InfoRow("Кэш стемов", "${formatBytes(stemSeparation.cacheBytes)} · ${stemSeparation.cachedCount} трек(ов)")
                Button(
                    onClick = onClearStemCache,
                    enabled = stemSeparation.cachedCount > 0 && !stemSeparation.busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) { Text("Очистить кэш стемов") }
                Text(
                    "Стили «Минус» и «Акапелла» в «Сделать версию…» доступны после разделения трека на стемы.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        item {
            SettingsGroup(title = "Обложки") {
                ToggleSetting("Автозагрузка обложек", autoCoversEnabled, onToggleAutoCovers)
                Text(
                    when {
                        coverStatus.remaining > 0 -> "Загрузка обложек: осталось ${coverStatus.remaining} из ${coverStatus.total}"
                        missingCoverCount > 0 -> "Без обложки: $missingCoverCount"
                        else -> "У всех треков есть обложки"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                )
                Button(
                    onClick = onFetchMissingCovers,
                    enabled = coverStatus.remaining == 0 && missingCoverCount > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (coverStatus.remaining > 0) {
                            "Загрузка: осталось ${coverStatus.remaining} из ${coverStatus.total}"
                        } else {
                            "Загрузить недостающие обложки"
                        },
                    )
                }
                Text(
                    "Поиск по публичным каталогам Deezer и iTunes; обложка сохраняется только при совпадении названия и исполнителя.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                )
            }
        }

        item {
            SettingsGroup(title = "Подкасты") {
                ActionSetting("Порог автопометки", podcastThresholdLabel(podcastThresholdMinutes), onCyclePodcastThreshold)
                Button(
                    onClick = onApplyPodcastRule,
                    enabled = podcastThresholdMinutes > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Применить правило к библиотеке") }
            }
        }

        item {
            SettingsGroup(title = "Статистика прослушиваний") {
                InfoRow("За 7 дней", stats.playsLast7Days.toString())
                if (stats.activityByDay.isNotEmpty()) {
                    Text(
                        stats.activityByDay.joinToString("  ") { (day, count) -> "${day.dayOfMonth}.${day.monthValue}:$count" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                stats.topArtists.take(3).forEach { (artist, count) -> InfoRow(artist, count.toString()) }
                stats.topTracks.take(3).forEach { (track, count) -> InfoRow(track, count.toString()) }
                if (stats.playsLast7Days == 0) {
                    Text(
                        "Прослушивания появятся после воспроизведения треков.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SettingsGroup(title = "Онлайн-источники") {
                Text(
                    "Ключи хранятся только на устройстве. Используйте собственные ключи приложений Jamendo/SoundCloud и свой OAuth-токен Яндекса.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = jamendoKey,
                    onValueChange = { jamendoKey = it },
                    label = { Text("Jamendo client_id") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = soundcloudKey,
                    onValueChange = { soundcloudKey = it },
                    label = { Text("SoundCloud client_id") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = yandexToken,
                    onValueChange = { yandexToken = it },
                    label = { Text("Яндекс Музыка OAuth-токен") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onSaveProviderSettings(jamendoKey, soundcloudKey, yandexToken) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Сохранить ключи") }
            }
        }

        item {
            SettingsGroup(title = "Кэш потока") {
                InfoRow("Занято", formatBytes(streamCacheSizeBytes))
                Text(
                    "LRU-кэш до 512 МБ для HTTP-стриминга и HLS-сегментов; скачанные файлы сюда не входят.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onClearStreamCache,
                    enabled = streamCacheSizeBytes > 0L,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Очистить кэш потока") }
            }
        }

        item {
            SettingsGroup(title = "Уведомления") {
                Text(
                    if (notificationsEnabled) {
                        "Уведомления разрешены — медиа-уведомление и значок в статус-баре доступны"
                    } else {
                        "Уведомления выключены — медиа-карточка работает, но значок PureMusic в статус-баре и шторке не появится"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (notificationsEnabled) Color(0xFF34C759) else Color(0xFFFF9F0A),
                )
                Button(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                    Text("Открыть настройки уведомлений")
                }
                Text(
                    "На стандартном Android медиа-уведомление берёт значок из ic_stat_puremusic и показывает его в строке состояния, а карточку с обложкой и кнопками строит системный плеер уведомлений по MediaSession. Некоторые прошивки (например, OriginOS на vivo) подменяют значок уведомления «украшенной» иконкой приложения, а карточку на «атомном острове» показывают только для приложений из встроенного списка производителя — это ограничение системы, а не приложения.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                )
            }
        }

        item {
            SettingsGroup(title = "О приложении") {
                InfoRow("Версия", BuildConfig.VERSION_NAME)
                ActionSetting(
                    title = "Проверить обновления",
                    value = if (updateChecking) "Проверка…" else "",
                    onClick = { if (!updateChecking) onCheckUpdates() },
                )
                Text(
                    "PureMusic Android — открытый музыкальный плеер на Kotlin, Jetpack Compose, Room и Media3. Лицензия Apache-2.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "В разработке: распознавание музыки, Android Auto.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(220), label = "chevron")
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF8E8E93),
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Outlined.KeyboardArrowDown,
                contentDescription = if (expanded) "Свернуть" else "Развернуть",
                tint = Color(0xFF8E8E93),
                modifier = Modifier.rotate(rotation),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(240)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(140)),
        ) {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun ToggleSetting(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF34C759),
                uncheckedThumbColor = Color(0xFF8E8E93),
                uncheckedTrackColor = Color(0xFF3A3A3C),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun ActionSetting(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White, modifier = Modifier.weight(1f))
        Text(
            value,
            color = Color(0xFF8E8E93),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 2.dp),
        )
        Icon(Icons.Outlined.KeyboardArrowRight, contentDescription = null, tint = Color(0xFF8E8E93))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), color = Color(0xFF8E8E93))
        Text(value, fontWeight = FontWeight.Medium, color = Color.White)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 Б"
    val units = arrayOf("Б", "КБ", "МБ", "ГБ")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.US, if (index == 0) "%.0f %s" else "%.1f %s", value, units[index])
}
