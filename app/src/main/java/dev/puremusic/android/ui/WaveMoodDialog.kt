package dev.puremusic.android.ui

import androidx.compose.ui.platform.LocalConfiguration

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.puremusic.android.domain.WaveMood
import dev.puremusic.android.domain.WaveMoodPreset
import dev.puremusic.android.domain.WaveMoodPresets
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class MoodCardArt(val emoji: String, val colors: List<Color>)

private fun artFor(preset: WaveMoodPreset): MoodCardArt = when (preset.id) {
    "calm" -> MoodCardArt("🌊", listOf(Color(0xFF1E5B78), Color(0xFF0D2A3A)))
    "bright" -> MoodCardArt("☀️", listOf(Color(0xFFD7A42E), Color(0xFF7A4E0E)))
    "energetic" -> MoodCardArt("⚡", listOf(Color(0xFFD9455A), Color(0xFF561420)))
    "sad" -> MoodCardArt("🌧️", listOf(Color(0xFF48538F), Color(0xFF1A1F3F)))
    "night" -> MoodCardArt("🌙", listOf(Color(0xFF43307A), Color(0xFF100C24)))
    "new" -> MoodCardArt("✨", listOf(Color(0xFF2A8A76), Color(0xFF0D3A32)))
    "familiar" -> MoodCardArt("💛", listOf(Color(0xFFA56A45), Color(0xFF3E2116)))
    else -> MoodCardArt("🎚️", listOf(Color(0xFF3B4A5A), Color(0xFF141C24)))
}

/**
 * Настройка «Моей волны» карточками-пресетами настроения. Пресет меняет веса
 * ранжирования по анализу (BPM, громкость, лад) и знакомству треков.
 */
@Composable
fun WaveMoodDialog(
    initialMood: WaveMood,
    analyzedCount: Int,
    totalCount: Int,
    onApply: (WaveMood) -> Unit,
    onDismiss: () -> Unit,
) {
    val presets = WaveMoodPresets.presets
    var selected by remember(initialMood) {
        mutableStateOf(
            presets.firstOrNull { it.mood == initialMood.sanitized() } ?: presets.first(),
        )
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(
                max = minOf(800.dp, (LocalConfiguration.current.screenHeightDp * 0.9f).dp),
            ),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF161618),
        ) {
            Column(
                Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Настройка «Моей волны»",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            "Выберите настроение — подборка настроится по анализу треков",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF8E8E93),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Закрыть", tint = Color.White)
                    }
                }

                presets.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { preset ->
                            MoodPresetCard(
                                preset = preset,
                                selected = selected == preset,
                                onClick = { selected = preset },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }

                Text(
                    "Учитываются BPM, громкость и лад из анализа; для «Нового» и «Знакомого» — лайки и прослушивания. «Сбалансированное» возвращает прежний подбор.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8E8E93),
                )
                Text(
                    "С анализом: $analyzedCount из $totalCount треков",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF8E8E93),
                )

                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onApply(WaveMood()) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Сбросить") }
                    Button(
                        onClick = { onApply(selected.mood) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Применить") }
                }
            }
        }
    }
}

@Composable
private fun MoodPresetCard(
    preset: WaveMoodPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val art = artFor(preset)
    val shape = RoundedCornerShape(18.dp)
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .height(120.dp)
            .clip(shape)
            .background(Brush.linearGradient(art.colors))
            .border(
                width = if (selected) 2.5.dp else 0.8.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.16f),
                shape = shape,
            )
            .clickable(onClick = onClick),
    ) {
        Canvas(Modifier.fillMaxSize()) { drawMoodMotif(preset.id) }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp)
                    .clip(CircleShape).background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Text("✓", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(art.emoji, fontSize = 28.sp)
            Column {
                Text(
                    preset.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    preset.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Декоративная «картинка» настроения: волны, солнце, молния, дождь, звёзды, винил. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMoodMotif(id: String) {
    val w = size.width
    val h = size.height
    val line = Color.White.copy(alpha = 0.22f)
    val soft = Color.White.copy(alpha = 0.12f)
    when (id) {
        "calm" -> {
            for (k in 0..2) {
                val path = Path()
                val base = h * (0.42f + k * 0.11f)
                var x = 0f
                while (x <= w) {
                    val y = base + sin((x / w * 2 + k * 0.7) * PI * 2).toFloat() * 7.dp.toPx()
                    if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                    x += 5f
                }
                drawPath(path, line, style = Stroke(1.6.dp.toPx()))
            }
        }
        "bright" -> {
            val c = Offset(w * 0.82f, h * 0.24f)
            drawCircle(soft, 26.dp.toPx(), c)
            repeat(8) { i ->
                val a = i * PI / 4
                val r0 = 32.dp.toPx()
                val r1 = 42.dp.toPx()
                drawLine(
                    line,
                    c + Offset(cos(a).toFloat() * r0, sin(a).toFloat() * r0),
                    c + Offset(cos(a).toFloat() * r1, sin(a).toFloat() * r1),
                    2.dp.toPx(),
                )
            }
        }
        "energetic" -> {
            val bars = listOf(0.22f, 0.5f, 0.34f, 0.72f, 0.45f, 0.64f, 0.28f)
            bars.forEachIndexed { i, v ->
                val x = w * 0.08f + i * (w * 0.12f)
                drawLine(
                    line,
                    Offset(x, h * 0.60f),
                    Offset(x, h * 0.60f - h * v),
                    3.dp.toPx(),
                )
            }
        }
        "sad" -> {
            val c = Offset(w * 0.78f, h * 0.28f)
            drawCircle(soft, 18.dp.toPx(), c)
            drawCircle(soft, 13.dp.toPx(), c + Offset(14.dp.toPx(), 5.dp.toPx()))
            for (i in 0..4) {
                val x = w * 0.58f + i * 9.dp.toPx()
                val y = h * 0.38f + (i % 2) * 4.dp.toPx()
                drawLine(line, Offset(x, y), Offset(x - 5.dp.toPx(), y + 13.dp.toPx()), 1.6.dp.toPx())
            }
        }
        "night" -> {
            val c = Offset(w * 0.80f, h * 0.26f)
            drawCircle(Color(0xFFFFE08A).copy(alpha = 0.30f), 22.dp.toPx(), c)
            drawCircle(Color(0xFF2E2257), 18.dp.toPx(), c + Offset(8.dp.toPx(), -4.dp.toPx()))
            listOf(0.58f to 0.22f, 0.68f to 0.42f, 0.90f to 0.52f, 0.52f to 0.50f).forEach { (x, y) ->
                drawCircle(line, 1.6.dp.toPx(), Offset(w * x, h * y))
            }
        }
        "new" -> {
            listOf(0.72f to 0.24f, 0.86f to 0.42f, 0.60f to 0.42f).forEach { (x, y) ->
                val c = Offset(w * x, h * y)
                drawLine(line, c - Offset(6.dp.toPx(), 0f), c + Offset(6.dp.toPx(), 0f), 1.6.dp.toPx())
                drawLine(line, c - Offset(0f, 6.dp.toPx()), c + Offset(0f, 6.dp.toPx()), 1.6.dp.toPx())
            }
        }
        "familiar" -> {
            val c = Offset(w * 0.78f, h * 0.52f)
            repeat(4) { r ->
                drawCircle(soft, (12 + r * 6).dp.toPx(), c, style = Stroke(1.4.dp.toPx()))
            }
            drawCircle(Color(0xFFFFD60A).copy(alpha = 0.35f), 4.dp.toPx(), c)
        }
        else -> {
            repeat(3) { r ->
                drawCircle(soft, (16 + r * 12).dp.toPx(), Offset(w * 0.78f, h * 0.38f), style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}
