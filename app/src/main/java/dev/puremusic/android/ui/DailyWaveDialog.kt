package dev.puremusic.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.domain.DailyWave
import dev.puremusic.android.domain.DailyWaveEntry
import java.time.LocalDate

/**
 * Экран «На каждый день»: собранная на сегодня подборка (знакомые / забытые /
 * библиотека) и порядок по дуге энергии. Тап по строке играет с этого места.
 */
@Composable
fun DailyWaveDialog(
    entries: List<DailyWaveEntry>,
    tracks: List<TrackEntity>,
    loading: Boolean,
    error: String?,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val byUri = remember(tracks) { tracks.associateBy { it.uri } }
    val totalMs = entries.sumOf { it.durationMs }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0B0C)) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "На каждый день",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            listOf(
                                DailyWave.dayTitle(LocalDate.now().toString()),
                                "${entries.size} треков",
                                formatTotalDuration(totalMs),
                            ).filter { it.isNotBlank() && it != "0:00" }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF8E8E93),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Закрыть", tint = Color.White)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(enabled = entries.isNotEmpty(), onClick = onPlayAll)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Text("Слушать", color = Color.Black, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable(enabled = entries.isNotEmpty(), onClick = onShuffle)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Filled.Shuffle, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Перемешать", color = Color.White, fontWeight = FontWeight.Medium)
                    }
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Обновить подборку", tint = Color.White)
                        }
                    }
                }
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9F0A),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (entries.isEmpty() && !loading) {
                    EmptyState("Пока пусто", error ?: "Импортируйте музыку, чтобы собрать подборку на день.")
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(entries, key = { _, entry -> entry.uri }) { index, entry ->
                            val track = byUri[entry.uri]
                            GlassCard(onClick = { if (track != null) onPlayAt(index) }) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Artwork(
                                        path = track?.artworkPath,
                                        modifier = Modifier.size(46.dp),
                                        cornerRadius = 10.dp,
                                        iconSize = 20.dp,
                                        seed = entry.uri,
                                    )
                                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                        Text(
                                            entry.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            listOf(entry.artist, formatDuration(entry.durationMs))
                                                .filter { it.isNotBlank() && it != "0:00" }.joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFB8B8BE),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        entry.kind.badge?.let { badge ->
                                            Text(
                                                badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (track == null) {
                                        Text("нет в библиотеке", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8E8E93))
                                    } else {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = "Играть", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** «1 ч 32 мин» / «48 мин» для подписей подборки. */
fun formatTotalDuration(ms: Long): String {
    val totalMinutes = (ms.coerceAtLeast(0L) / 60_000L)
    if (totalMinutes <= 0L) return ""
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours <= 0L -> "$minutes мин"
        minutes <= 0L -> "$hours ч"
        else -> "$hours ч $minutes мин"
    }
}
