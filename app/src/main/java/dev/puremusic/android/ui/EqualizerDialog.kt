package dev.puremusic.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.puremusic.android.AutoEqUiState
import dev.puremusic.android.playback.DspEqState
import dev.puremusic.android.playback.EQ_BAND_COUNT
import dev.puremusic.android.playback.EQ_BAND_FREQUENCIES
import dev.puremusic.android.playback.EQ_MAX_DB
import dev.puremusic.android.playback.EQ_MIN_DB
import dev.puremusic.android.playback.EQ_PREAMP_MAX_DB
import dev.puremusic.android.playback.EQ_PREAMP_MIN_DB
import dev.puremusic.android.playback.EQ_PRESETS
import dev.puremusic.android.playback.EQ_TASTE_COUNT
import dev.puremusic.android.playback.EQ_TASTE_LABELS
import dev.puremusic.android.playback.EQ_TASTE_MAX_DB
import dev.puremusic.android.playback.EQ_TASTE_MIN_DB
import dev.puremusic.android.playback.effectiveGains
import dev.puremusic.android.source.AutoEqEntry
import kotlinx.coroutines.delay
import java.util.Locale

private val EQ_TABS = listOf("Полосы", "Звук", "AutoEQ", "Вкус")

@Composable
fun EqualizerDialog(
    eq: DspEqState,
    onToggle: (Boolean) -> Unit,
    onPreampChange: (Float) -> Unit,
    onPreset: (Int) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    onSelectProfile: (String) -> Unit,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onToggleLimiter: (Boolean) -> Unit,
    onToggleCrossfeed: (Boolean) -> Unit,
    onToggleMaximizer: (Boolean) -> Unit,
    onToggleLoudnessComp: (Boolean) -> Unit,
    onResetProfile: () -> Unit,
    onAutoPreamp: () -> Unit,
    onCopyToCustom: () -> Unit,
    onOpenTasteCalibration: () -> Unit,
    onTasteChange: (Int, Float) -> Unit,
    onImportAutoEq: () -> Unit,
    connectedDeviceName: String?,
    autoEqState: AutoEqUiState,
    onAutoEqQuery: (String) -> Unit,
    onApplyAutoEq: (AutoEqEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    var autoEqQuery by remember { mutableStateOf("") }

    LaunchedEffect(connectedDeviceName) {
        if (autoEqQuery.isBlank() && !connectedDeviceName.isNullOrBlank()) {
            autoEqQuery = connectedDeviceName
        }
    }
    LaunchedEffect(autoEqQuery) {
        if (autoEqQuery.isBlank()) {
            onAutoEqQuery("")
        } else {
            delay(350)
            onAutoEqQuery(autoEqQuery)
        }
    }
    LaunchedEffect(tab) {
        scrollState.scrollTo(0)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Эквалайзер",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "10-полосный DSP · изменения слышны сразу",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = eq.enabled, onCheckedChange = onToggle)
                }

                EqGraph(
                    effectiveGains(eq.gainsDb, eq.taste),
                    Modifier.fillMaxWidth().height(104.dp).padding(vertical = 4.dp),
                )

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    EQ_TABS.forEachIndexed { index, label ->
                        FilterChip(
                            selected = tab == index,
                            onClick = { tab = index },
                            label = { Text(label) },
                        )
                    }
                }

                Column(
                    Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(scrollState)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    when (tab) {
                        0 -> BandsTab(eq, onPreampChange, onPreset, onBandChange, onAutoPreamp, onResetProfile)
                        1 -> SoundTab(
                            eq,
                            onSelectProfile,
                            onToggleAutoSwitch,
                            onToggleLimiter,
                            onToggleCrossfeed,
                            onToggleMaximizer,
                            onToggleLoudnessComp,
                            onCopyToCustom,
                        )
                        2 -> AutoEqTab(
                            eq = eq,
                            connectedDeviceName = connectedDeviceName,
                            autoEqState = autoEqState,
                            autoEqQuery = autoEqQuery,
                            onAutoEqQuery = { autoEqQuery = it },
                            onImportAutoEq = onImportAutoEq,
                            onApplyAutoEq = onApplyAutoEq,
                        )
                        else -> TasteTab(eq, onTasteChange, onOpenTasteCalibration)
                    }
                }

                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
            }
        }
    }
}

@Composable
private fun BandsTab(
    eq: DspEqState,
    onPreampChange: (Float) -> Unit,
    onPreset: (Int) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    onAutoPreamp: () -> Unit,
    onResetProfile: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Предусиление", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(88.dp))
        Slider(
            value = eq.preampDb.coerceIn(EQ_PREAMP_MIN_DB, EQ_PREAMP_MAX_DB),
            onValueChange = onPreampChange,
            valueRange = EQ_PREAMP_MIN_DB..EQ_PREAMP_MAX_DB,
            modifier = Modifier.weight(1f),
        )
        Text(
            String.format(Locale.US, "%+.1f", eq.preampDb),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp),
        )
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        EQ_PRESETS.forEachIndexed { index, preset ->
            FilterChip(
                selected = eq.presetIndex == index && eq.taste.all { kotlin.math.abs(it) < 0.01f },
                onClick = { onPreset(index) },
                label = { Text(preset.name) },
            )
        }
    }
    for (index in 0 until EQ_BAND_COUNT) {
        val gain = eq.gainsDb.getOrElse(index) { 0f }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatFrequency(EQ_BAND_FREQUENCIES.getOrElse(index) { 0 }),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.width(52.dp),
            )
            Slider(
                value = gain.coerceIn(EQ_MIN_DB, EQ_MAX_DB),
                onValueChange = { onBandChange(index, it) },
                valueRange = EQ_MIN_DB..EQ_MAX_DB,
                modifier = Modifier.weight(1f),
            )
            Text(
                String.format(Locale.US, "%+.1f", gain),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.End,
                modifier = Modifier.width(44.dp),
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedButton(onClick = onAutoPreamp) { Text("Авто-preamp") }
        OutlinedButton(onClick = onResetProfile) { Text("Сброс") }
    }
    Text(
        "«Авто-preamp» ставит минус максимальный подъём полос.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SoundTab(
    eq: DspEqState,
    onSelectProfile: (String) -> Unit,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onToggleLimiter: (Boolean) -> Unit,
    onToggleCrossfeed: (Boolean) -> Unit,
    onToggleMaximizer: (Boolean) -> Unit,
    onToggleLoudnessComp: (Boolean) -> Unit,
    onCopyToCustom: () -> Unit,
) {
    Text("Профиль вывода", style = MaterialTheme.typography.labelLarge)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        eq.profiles.forEach { profile ->
            FilterChip(
                selected = eq.activeProfileId == profile.id,
                onClick = { onSelectProfile(profile.id) },
                label = { Text(profile.name) },
            )
        }
    }
    ToggleRow("Автовыбор по устройству", eq.autoSwitch, onToggleAutoSwitch)
    ToggleRow("Лимитер пиков −1 дБ", eq.limiterEnabled, onToggleLimiter)
    ToggleRow("Кроссфид для наушников", eq.crossfeedEnabled, onToggleCrossfeed)
    ToggleRow("Максимизатор «Громче»", eq.maximizerEnabled, onToggleMaximizer)
    ToggleRow("Тонкомпенсация по громкости", eq.loudnessCompEnabled, onToggleLoudnessComp)
    OutlinedButton(onClick = onCopyToCustom, modifier = Modifier.fillMaxWidth()) {
        Text("Скопировать настройки в «Пользовательский»")
    }
    Text(
        "Лимитер защищает от клиппинга, кроссфид смягчает стерео, максимизатор поднимает бас и верх, тонкомпенсация усиливает края диапазона на низкой громкости.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AutoEqTab(
    eq: DspEqState,
    connectedDeviceName: String?,
    autoEqState: AutoEqUiState,
    autoEqQuery: String,
    onAutoEqQuery: (String) -> Unit,
    onImportAutoEq: () -> Unit,
    onApplyAutoEq: (AutoEqEntry) -> Unit,
) {
    OutlinedButton(onClick = onImportAutoEq, modifier = Modifier.fillMaxWidth()) {
        Text("Импортировать ParametricEQ.txt")
    }
    Text("Каталог AutoEq онлайн", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
    if (!connectedDeviceName.isNullOrBlank()) {
        Text(
            "Подключено: $connectedDeviceName — модель подставлена автоматически",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    OutlinedTextField(
        value = autoEqQuery,
        onValueChange = onAutoEqQuery,
        label = { Text("Модель наушников, например HD 650") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (autoEqState.loading) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("Загрузка каталога…", style = MaterialTheme.typography.bodySmall)
        }
    }
    autoEqState.error?.let { message ->
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    autoEqState.entries.forEach { entry ->
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = autoEqState.downloadingName == null) { onApplyAutoEq(entry) }
                .padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOf(entry.source, entry.rig).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (autoEqState.downloadingName == entry.name) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
    }
    Text(
        "Каталог: github.com/jaakkopasanen/AutoEq (MIT); измерения принадлежат их авторам. Кривая приближается 10 полосами текущего профиля.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TasteTab(
    eq: DspEqState,
    onTasteChange: (Int, Float) -> Unit,
    onOpenTasteCalibration: () -> Unit,
) {
    Text(
        "5 осей, ±6 дБ. Кривая вкуса добавляется к полосам и сохраняется в профиле.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (axis in 0 until EQ_TASTE_COUNT) {
        val value = eq.taste.getOrElse(axis) { 0f }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                EQ_TASTE_LABELS.getOrElse(axis) { "Ось" },
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.width(88.dp),
            )
            Slider(
                value = value.coerceIn(EQ_TASTE_MIN_DB, EQ_TASTE_MAX_DB),
                onValueChange = { onTasteChange(axis, it) },
                valueRange = EQ_TASTE_MIN_DB..EQ_TASTE_MAX_DB,
                modifier = Modifier.weight(1f),
            )
            Text(
                String.format(Locale.US, "%+.1f", value),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.End,
                modifier = Modifier.width(44.dp),
            )
        }
    }
    OutlinedButton(onClick = onOpenTasteCalibration, modifier = Modifier.fillMaxWidth()) {
        Text("Калибровка вкуса A/B")
    }
    Text(
        "До 10 слепых сравнений: приложение подбирает +/−3 дБ по каждой оси.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun formatFrequency(hz: Int): String = when {
    hz >= 1000 -> String.format(Locale.US, "%.0fк", hz / 1000f)
    else -> "$hz"
}

@Composable
private fun EqGraph(gains: List<Float>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val width = size.width
        val height = size.height
        val middle = height / 2f
        drawLine(gridColor, Offset(0f, middle), Offset(width, middle), strokeWidth = 1.5f)
        drawLine(gridColor, Offset(0f, height * 0.08f), Offset(width, height * 0.08f), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, height * 0.92f), Offset(width, height * 0.92f), strokeWidth = 1f)
        for (i in 0 until EQ_BAND_COUNT) {
            val x = width * (i + 0.5f) / EQ_BAND_COUNT
            drawLine(
                gridColor.copy(alpha = 0.25f),
                Offset(x, height * 0.08f),
                Offset(x, height * 0.92f),
                strokeWidth = 1f,
            )
        }
        val points = (0 until EQ_BAND_COUNT).map { index ->
            val x = width * (index + 0.5f) / EQ_BAND_COUNT
            val gain = gains.getOrElse(index) { 0f }.coerceIn(EQ_MIN_DB, EQ_MAX_DB)
            val y = middle - (gain / 12f) * (height * 0.42f)
            Offset(x, y)
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(
            path,
            color = lineColor,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        points.forEach { point -> drawCircle(lineColor, radius = 3.5.dp.toPx(), center = point) }
    }
}
