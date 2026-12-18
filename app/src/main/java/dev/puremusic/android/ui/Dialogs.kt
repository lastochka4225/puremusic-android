package dev.puremusic.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import dev.puremusic.android.analysis.AudioAnalysis
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.data.PlaylistEntity
import dev.puremusic.android.data.TrackEntity

@Composable
fun AddToPlaylistDialog(
    track: TrackEntity,
    playlists: List<PlaylistEntity>,
    onAdd: (Long) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("В плейлист") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(track.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (playlists.isEmpty()) {
                    Text("Плейлистов пока нет — создайте первый ниже.", modifier = Modifier.padding(vertical = 8.dp))
                }
                playlists.forEach { playlist ->
                    TextButton(
                        onClick = { onAdd(playlist.id); onDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(playlist.name) }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Новый плейлист") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onCreateAndAdd(newName); onDismiss() },
                    enabled = newName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Создать и добавить") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

@Composable
fun EditTrackDialog(
    track: TrackEntity,
    onSave: (title: String, artist: String, album: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(track.uri) { mutableStateOf(track.title) }
    var artist by remember(track.uri) { mutableStateOf(track.artist) }
    var album by remember(track.uri) { mutableStateOf(track.album) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Изменить метаданные") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(artist, { artist = it }, label = { Text("Исполнитель") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(album, { album = it }, label = { Text("Альбом") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    "Меняются только записи в библиотеке, сам аудиофайл не перезаписывается.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, artist, album); onDismiss() }, enabled = title.isNotBlank()) {
                Text("Сохранить")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun AnalysisDialog(
    track: TrackEntity,
    analysis: AnalysisEntity?,
    analyzing: Boolean,
    progress: Float? = null,
    onAnalyze: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Анализ трека") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    analyzing -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val fraction = progress?.coerceIn(0f, 1f)
                        if (fraction != null) {
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                            Text("Декодирование и анализ: ${(fraction * 100).toInt()}%")
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Декодирование и анализ…")
                        }
                    }
                    analysis == null -> Text(
                        "Нажмите «Анализировать»: будут оценены BPM, тональность и Camelot по всему треку, построена сетка долей с сильной долей и посчитаны энергия по секциям, RMS, LUFS и пиковый уровень.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> {
                        Text("BPM: ${analysis.bpm ?: "—"}")
                        Text("Тональность: ${analysis.keyName ?: "—"}${analysis.camelot?.let { " · Camelot $it" } ?: ""}")
                        Text(String.format(Locale.US, "RMS: %.1f дБ · пик: %.1f дБ", analysis.loudnessDb, analysis.peakDb))
                        if (analysis.lufs > -100f) {
                            Text(
                                String.format(
                                    Locale.US,
                                    "LUFS (интегр., BS.1770): %.1f · true peak: %.1f дБ",
                                    analysis.lufs,
                                    analysis.truePeakDb,
                                ),
                            )
                        }
                        analysis.beatPeriodMs?.let { period ->
                            val beats = AudioAnalysis.decodeBeatTimes(analysis.beatTimesMs)
                            Text(
                                "Beat grid: ≈ $period мс/доля" +
                                    (if (beats.isNotEmpty()) " · долей: ${beats.size} · тактов: ${beats.size / analysis.meter.coerceAtLeast(1)}" else "") +
                                    (analysis.beatOffsetMs?.let { " · фаза $it мс" } ?: ""),
                            )
                            if (beats.isNotEmpty()) {
                                Text(
                                    "Сильная доля: ${analysis.downbeatPhase + 1}-я из ${analysis.meter} · уверенность ${(analysis.downbeatConfidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        val analyzedMs = analysis.analyzedDurationMs
                        val durationMs = track.durationMs
                        Text(
                            when {
                                analyzedMs <= 0L -> "Старый анализ: перезапустите, чтобы построить сетку по всему треку."
                                durationMs > 0L && analyzedMs < durationMs - 1_500L ->
                                    "Проанализировано ${formatDuration(analyzedMs)} из ${formatDuration(durationMs)} (лимит анализа — 20 мин)."
                                else -> "Проанализирован весь трек (${formatDuration(analyzedMs)})."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val sections = AudioAnalysis.decodeEnergySections(analysis.energySections)
                        if (sections.isNotEmpty()) {
                            Text("Энергия по секциям (15 с)", style = MaterialTheme.typography.labelLarge)
                            sections.forEach { section ->
                                Text(
                                    String.format(
                                        Locale.US,
                                        "%d–%d с: %.1f дБ",
                                        section.startMs / 1000,
                                        section.endMs / 1000,
                                        section.levelDb,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!analyzing) {
                TextButton(onClick = onAnalyze) { Text(if (analysis == null) "Анализировать" else "Повторить") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}
