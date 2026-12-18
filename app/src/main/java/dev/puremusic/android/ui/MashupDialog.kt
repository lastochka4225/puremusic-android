package dev.puremusic.android.ui

import androidx.compose.ui.platform.LocalConfiguration

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.formatDuration
import dev.puremusic.android.domain.MashupLayerPlan
import dev.puremusic.android.domain.MashupPlan
import dev.puremusic.android.domain.MashupPlanner
import dev.puremusic.android.domain.MashupPreviewUiState
import dev.puremusic.android.domain.MashupRenderUiState
import dev.puremusic.android.domain.MashupTimelineEditor
import dev.puremusic.android.domain.MashupTrimAction
import dev.puremusic.android.domain.SavedMashupProject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * «Миксап»: свести текущий трек со вторым слоями. Темп проекта — по первому треку,
 * авто-подгонка ±16 % с учётом октавы, старт с первой доли по анализу.
 */
@Composable
fun MashupDialog(
    source: TrackEntity,
    candidates: List<TrackEntity>,
    analyses: Map<String, AnalysisEntity>,
    state: MashupRenderUiState,
    preview: MashupPreviewUiState = MashupPreviewUiState(),
    projects: List<SavedMashupProject> = emptyList(),
    onPreview: (TrackEntity, MashupPlan) -> Unit = { _, _ -> },
    onStopPreview: () -> Unit = {},
    onSaveProject: (String, MashupPlan) -> Unit = { _, _ -> },
    onDeleteProject: (String) -> Unit = {},
    onStart: (TrackEntity, MashupPlan) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosenUri by rememberSaveable { mutableStateOf<String?>(null) }
    var showSaveProjectDialog by remember { mutableStateOf(false) }
    var projectName by rememberSaveable { mutableStateOf("") }
    val chosen = candidates.firstOrNull { it.uri == chosenUri }
    val busy = state.running || state.doneTitle != null
    val basePlan = remember(source.uri, chosenUri, analyses, candidates) {
        chosen?.let { MashupPlanner.plan(source, analyses[source.uri], it, analyses[it.uri]) }
    }
    var plan by remember(basePlan) { mutableStateOf(basePlan) }
    var selectedLayer by remember(basePlan) { mutableIntStateOf(0) }
    val updatePlan: (MashupPlan) -> Unit = { next ->
        if (preview.loading || preview.playing) onStopPreview()
        plan = next
    }
    val filtered = remember(query, candidates, source.uri, chosenUri) {
        val q = query.trim().lowercase()
        candidates
            .filter { it.uri != source.uri && it.uri != chosenUri }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
            .sortedBy { it.title.lowercase() }
    }

    Dialog(
        onDismissRequest = { if (!state.running) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(
                max = minOf(780.dp, (LocalConfiguration.current.screenHeightDp * 0.9f).dp),
            ),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF161618),
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Миксап",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            source.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF8E8E93),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !state.running) {
                        Icon(Icons.Outlined.Close, contentDescription = "Закрыть", tint = Color.White)
                    }
                }

                if (chosen == null) {
                    Text(
                        "Выберите второй трек: слои идут параллельно, темп проекта — по первому треку, авто-подгонка до ±16 %.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB8B8BE),
                        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !busy,
                        label = { Text("Найти трек") },
                    )
                    if (filtered.isEmpty()) {
                        Text(
                            "В библиотеке нет других треков" + if (query.isNotBlank()) " по запросу" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF8E8E93),
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(filtered, key = { it.uri }) { track ->
                                GlassCard(onClick = {
                                    if (!busy) {
                                        onStopPreview()
                                        chosenUri = track.uri
                                    }
                                }) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Artwork(
                                            path = track.artworkPath,
                                            modifier = Modifier.size(42.dp),
                                            cornerRadius = 10.dp,
                                            iconSize = 18.dp,
                                            seed = track.uri,
                                        )
                                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                            Text(
                                                track.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val bpm = analyses[track.uri]?.bpm
                                            Text(
                                                listOf(track.artist, formatDuration(track.durationMs), bpm?.let { "$it BPM" }.orEmpty())
                                                    .filter { it.isNotBlank() && it != "0:00" }.joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFFB8B8BE),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 470.dp).verticalScroll(rememberScrollState())
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "${source.title}  ×  ${chosen.title}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        plan?.let { currentPlan ->
                            Text(
                                "Длительность микса: ${formatDuration(currentPlan.lengthMs)} · такт = ${currentPlan.beatsPerBar} доли",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFB8B8BE),
                            )
                            MashupTimelineView(
                                plan = currentPlan,
                                selectedLayer = selectedLayer,
                                enabled = !busy,
                                onSelectLayer = { selectedLayer = it },
                                onAdjust = { layerIndex, action, bars ->
                                    val latest = plan ?: currentPlan
                                    updatePlan(MashupTimelineEditor.adjust(latest, layerIndex, action, bars))
                                },
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                currentPlan.layers.forEachIndexed { index, layer ->
                                    val selected = index == selectedLayer
                                    Surface(
                                        onClick = { selectedLayer = index },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                            Text(
                                                "${if (index == 0) "A" else "B"} · ${layer.title}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "с ${formatDuration(MashupTimelineEditor.layerSourceStartMs(layer, currentPlan.bpm))} · звучит ${formatDuration(MashupTimelineEditor.layerOutputDurationMs(layer, currentPlan.bpm))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFB8B8BE),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            val layer = currentPlan.layers.getOrNull(selectedLayer.coerceIn(0, currentPlan.layers.lastIndex))
                            if (layer != null) {
                                val barCount = currentPlan.beatsPerBar.coerceAtLeast(1)
                                TrimControlRow(
                                    label = "Старт в миксе",
                                    value = barsLabel(layer.atBeats, barCount),
                                    enabled = !busy,
                                    onMinus = { updatePlan(MashupTimelineEditor.adjust(plan ?: currentPlan, selectedLayer, MashupTrimAction.POSITION, -1)) },
                                    onPlus = { updatePlan(MashupTimelineEditor.adjust(plan ?: currentPlan, selectedLayer, MashupTrimAction.POSITION, 1)) },
                                )
                                TrimControlRow(
                                    label = "Начало источника",
                                    value = barsLabel(layer.trimStartBeats, barCount),
                                    enabled = !busy,
                                    onMinus = { updatePlan(MashupTimelineEditor.adjust(plan ?: currentPlan, selectedLayer, MashupTrimAction.TRIM_START, -1)) },
                                    onPlus = { updatePlan(MashupTimelineEditor.adjust(plan ?: currentPlan, selectedLayer, MashupTrimAction.TRIM_START, 1)) },
                                )
                                TrimControlRow(
                                    label = "Длина",
                                    value = barsLabel(layer.lengthBeats, barCount),
                                    enabled = !busy,
                                    onMinus = { updatePlan(MashupTimelineEditor.adjust(plan ?: currentPlan, selectedLayer, MashupTrimAction.LENGTH, -1)) },
                                    onPlus = { updatePlan(MashupTimelineEditor.adjust(plan ?: currentPlan, selectedLayer, MashupTrimAction.LENGTH, 1)) },
                                )
                                TrimControlRow(
                                    label = "Тон",
                                    value = pitchLabel(layer.pitchSemitones),
                                    step = "полутон",
                                    enabled = !busy,
                                    onMinus = { updatePlan(MashupTimelineEditor.adjustPitch(plan ?: currentPlan, selectedLayer, -1)) },
                                    onPlus = { updatePlan(MashupTimelineEditor.adjustPitch(plan ?: currentPlan, selectedLayer, 1)) },
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (basePlan != null && currentPlan != basePlan) {
                                    OutlinedButton(
                                        onClick = { basePlan?.let(updatePlan) },
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f),
                                    ) { Text("Сбросить") }
                                }
                                OutlinedButton(
                                    onClick = {
                                        projectName = "${currentPlan.layers[0].title} × ${currentPlan.layers[1].title}"
                                        showSaveProjectDialog = true
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                ) { Text("Сохранить проект") }
                            }
                            val matchingProjects = projects.filter { saved ->
                                val savedLayers = saved.plan.layers
                                savedLayers.size == 2 &&
                                    savedLayers[0].uri == currentPlan.layers[0].uri &&
                                    savedLayers[1].uri == currentPlan.layers[1].uri
                            }
                            if (matchingProjects.isNotEmpty()) {
                                Text(
                                    "Сохранённые проекты",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                                matchingProjects.forEach { saved ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                saved.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "${formatDuration(saved.plan.lengthMs)} · слой A: ${saved.plan.layers[0].pitchSemitones} пт, B: ${saved.plan.layers[1].pitchSemitones} пт",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF8E8E93),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                updatePlan(saved.plan)
                                                selectedLayer = 0
                                            },
                                            enabled = !busy,
                                        ) { Text("Загрузить") }
                                        IconButton(
                                            onClick = { onDeleteProject(saved.id) },
                                            enabled = !busy,
                                        ) {
                                            Icon(
                                                Icons.Outlined.Delete,
                                                contentDescription = "Удалить проект ${saved.name}",
                                                tint = Color(0xFFB8B8BE),
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                "Тяните полосу для сдвига, её левый край — для обрезки начала, правый — для длины. Кнопки «−/+» двигают шагом такт, «Тон» — полутон.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF8E8E93),
                            )
                            currentPlan.notes.forEach { note ->
                                Text(
                                    note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFB8B8BE),
                                )
                            }
                        }
                    }
                    val currentPlanForPreview = plan
                    if (chosen != null && currentPlanForPreview != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (preview.loading || preview.playing) {
                                        onStopPreview()
                                    } else {
                                        onPreview(chosen, currentPlanForPreview)
                                    }
                                },
                                enabled = !state.running,
                            ) {
                                Text(
                                    when {
                                        preview.loading -> "Готовим превью…"
                                        preview.playing -> "Остановить превью"
                                        else -> "Прослушать 20 с"
                                    },
                                )
                            }
                            if (preview.playing) {
                                Text(
                                    "Играет фрагмент",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF34C759),
                                )
                            }
                        }
                        preview.error?.let { error ->
                            Text(
                                error,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFF9F0A),
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    if (state.running) {
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                        Text(
                            "Сводим… ${(state.progress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB8B8BE),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { plan?.let { onStart(chosen, it) } },
                            enabled = !busy && plan != null && plan!!.lengthMs > 0L,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (state.running) "Сводим…" else "Смешать")
                        }
                        OutlinedButton(
                            onClick = {
                                onStopPreview()
                                chosenUri = null
                            },
                            enabled = !busy,
                        ) { Text("Другой трек") }
                    }
                }

                state.error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9F0A),
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                state.doneTitle?.let {
                    Text(
                        "Готово: $it — добавлено в библиотеку",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF34C759),
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.padding(top = 10.dp),
                    ) { Text("Закрыть") }
                }
            }
        }
    }
    if (showSaveProjectDialog) {
        AlertDialog(
            onDismissRequest = { showSaveProjectDialog = false },
            title = { Text("Сохранить проект") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it },
                        singleLine = true,
                        label = { Text("Название") },
                    )
                    plan?.let { savedPlan ->
                        Text(
                            "Длительность ${formatDuration(savedPlan.lengthMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF8E8E93),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        plan?.let { onSaveProject(projectName, it) }
                        showSaveProjectDialog = false
                    },
                    enabled = projectName.isNotBlank(),
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveProjectDialog = false }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun MashupTimelineView(
    plan: MashupPlan,
    selectedLayer: Int,
    enabled: Boolean,
    onSelectLayer: (Int) -> Unit,
    onAdjust: (Int, MashupTrimAction, Int) -> Unit,
) {
    val latestPlan by rememberUpdatedState(plan)
    val latestSelect by rememberUpdatedState(onSelectLayer)
    val latestAdjust by rememberUpdatedState(onAdjust)
    val totalBeats = MashupTimelineEditor.timelineBeats(plan).coerceAtLeast(1.0)
    val bars = plan.beatsPerBar.coerceAtLeast(1)
    val colors = listOf(Color(0xFFFFD60A), Color(0xFF64D2FF))
    Canvas(
        Modifier.fillMaxWidth().height(132.dp)
            .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .pointerInput(enabled) {
                if (enabled) {
                    detectTapGestures { offset ->
                        val lane = if (offset.y < size.height / 2f) 0 else 1
                        latestSelect(lane)
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var dragLayer = 0
                var dragAction: MashupTrimAction? = null
                var dragPx = 0f
                var appliedBars = 0
                var pxPerBar = 1f
                detectDragGestures(
                    onDragStart = { offset ->
                        val current = latestPlan
                        val lane = if (offset.y < size.height / 2f) 0 else 1
                        dragLayer = lane
                        dragPx = 0f
                        appliedBars = 0
                        val layer = current.layers.getOrNull(lane)
                        if (layer == null) {
                            dragAction = null
                        } else {
                            latestSelect(lane)
                            val pad = 8.dp.toPx()
                            val usable = (size.width - pad * 2).coerceAtLeast(1f)
                            val total = MashupTimelineEditor.timelineBeats(current).coerceAtLeast(1.0)
                            val barBeats = current.beatsPerBar.coerceAtLeast(1).toDouble()
                            pxPerBar = (usable / (total / barBeats).toFloat()).coerceAtLeast(1f)
                            val left = pad + (layer.atBeats / total).toFloat() * usable
                            val right = left + (layer.lengthBeats / total).toFloat() * usable
                            val handleZone = 26.dp.toPx()
                                .coerceAtMost(((right - left) / 3f).coerceAtLeast(12.dp.toPx()))
                            val leftDist = abs(offset.x - left)
                            val rightDist = abs(offset.x - right)
                            dragAction = when {
                                leftDist <= handleZone && leftDist <= rightDist -> MashupTrimAction.LEFT_EDGE
                                rightDist <= handleZone -> MashupTrimAction.LENGTH
                                offset.x in left..right -> MashupTrimAction.POSITION
                                else -> null
                            }
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val action = dragAction
                        if (action != null) {
                            dragPx += dragAmount.x
                            val desiredBars = (dragPx / pxPerBar).roundToInt()
                            val delta = desiredBars - appliedBars
                            if (delta != 0) {
                                appliedBars = desiredBars
                                latestAdjust(dragLayer, action, delta)
                            }
                        }
                    },
                    onDragEnd = { dragAction = null; dragPx = 0f; appliedBars = 0 },
                    onDragCancel = { dragAction = null; dragPx = 0f; appliedBars = 0 },
                )
            },
    ) {
        val padX = 8.dp.toPx()
        val padY = 8.dp.toPx()
        val laneGap = 8.dp.toPx()
        val laneHeight = ((size.height - padY * 2 - laneGap) / 2f).coerceAtLeast(1f)
        val usableWidth = (size.width - padX * 2).coerceAtLeast(1f)
        val totalBars = totalBeats / bars
        val barStep = kotlin.math.ceil(totalBars / 16.0).toInt().coerceAtLeast(1)
        var bar = 0
        while (bar <= totalBars + 0.001) {
            val x = padX + (bar * bars / totalBeats).toFloat() * usableWidth
            drawLine(
                color = Color.White.copy(alpha = if (bar % 4 == 0) 0.16f else 0.07f),
                start = Offset(x, padY),
                end = Offset(x, size.height - padY),
                strokeWidth = 1.dp.toPx(),
            )
            bar += barStep
        }
        plan.layers.forEachIndexed { index, layer ->
            val top = padY + index * (laneHeight + laneGap)
            val startFraction = (layer.atBeats / totalBeats).toFloat().coerceIn(0f, 1f)
            val lengthFraction = (layer.lengthBeats / totalBeats).toFloat().coerceIn(0f, 1f)
            val left = padX + startFraction * usableWidth
            val right = (left + lengthFraction * usableWidth).coerceAtMost(size.width - padX)
            val color = colors.getOrElse(index) { Color.White }
            val selected = index == selectedLayer
            if (right - left > 0.5f) {
                drawRoundRect(
                    color = color.copy(alpha = if (selected) 0.9f else 0.5f),
                    topLeft = Offset(left, top),
                    size = Size((right - left).coerceAtLeast(2.dp.toPx()), laneHeight),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                )
                if (selected) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.85f),
                        topLeft = Offset(left + 1.dp.toPx(), top + 1.dp.toPx()),
                        size = Size((right - left - 2.dp.toPx()).coerceAtLeast(1f), laneHeight - 2.dp.toPx()),
                        cornerRadius = CornerRadius(7.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                    )
                    val handleWidth = 5.dp.toPx()
                    val handleHeight = (laneHeight * 0.56f).coerceAtLeast(10.dp.toPx())
                    val handleTop = top + (laneHeight - handleHeight) / 2f
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.9f),
                        topLeft = Offset(left, handleTop),
                        size = Size(handleWidth, handleHeight),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.9f),
                        topLeft = Offset((right - handleWidth).coerceAtLeast(left), handleTop),
                        size = Size(handleWidth, handleHeight),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrimControlRow(
    label: String,
    value: String,
    enabled: Boolean,
    step: String = "такт",
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8B8BE))
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        IconButton(onClick = onMinus, enabled = enabled) {
            Icon(Icons.Outlined.Remove, contentDescription = "$label: минус $step", tint = Color.White)
        }
        IconButton(onClick = onPlus, enabled = enabled) {
            Icon(Icons.Outlined.Add, contentDescription = "$label: плюс $step", tint = Color.White)
        }
    }
}

private fun barsLabel(beats: Double, beatsPerBar: Int): String {
    val count = beats / beatsPerBar.coerceAtLeast(1)
    val formatted = if (abs(count - count.roundToInt()) < 0.05) count.roundToInt().toString() else String.format(java.util.Locale.US, "%.1f", count)
    return "$formatted такт."
}

private fun pitchLabel(semitones: Int): String = when {
    semitones == 0 -> "0 (без сдвига)"
    abs(semitones) == 1 -> (if (semitones > 0) "+" else "−") + "1 полутон"
    semitones > 0 -> "+$semitones полутона"
    else -> "$semitones полутона"
}
