package dev.puremusic.android.ui

import androidx.compose.ui.platform.LocalConfiguration

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import dev.puremusic.android.domain.StyleRenderUiState
import dev.puremusic.android.domain.TrackStyle
import kotlin.math.roundToInt

/**
 * «Сделать версию…»: выбор стиля (Nightcore, Slowed + reverb, 8D, …) и силы,
 * затем офлайн-рендер файла в библиотеку с прогрессом.
 */
@Composable
fun TrackStyleDialog(
    track: TrackEntity,
    state: StyleRenderUiState,
    gridAvailable: Boolean = true,
    modelInstalled: Boolean = true,
    stemsReady: Boolean = false,
    stemsBusy: Boolean = false,
    stemsProgress: Float = 0f,
    stemsError: String? = null,
    onSeparateStems: () -> Unit = {},
    onCancelStems: () -> Unit = {},
    onStart: (TrackStyle, Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(TrackStyle.NIGHTCORE) }
    var intensity by rememberSaveable { mutableStateOf(TrackStyle.DEFAULT_INTENSITY) }
    val busy = state.running || state.doneTitle != null || stemsBusy
    val selectedAvailable = selected.supported && (!selected.needsGrid || gridAvailable) && (!selected.needsStems || stemsReady)
    Dialog(
        onDismissRequest = { if (!state.running) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(
                max = minOf(760.dp, (LocalConfiguration.current.screenHeightDp * 0.9f).dp),
            ),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF161618),
        ) {
            Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Сделать версию",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            track.title,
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
                Text(
                    "Стиль",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF8E8E93),
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                )
                TrackStyle.values().forEach { style ->
                    val isSelected = selected == style
                    val available = style.supported && (!style.needsGrid || gridAvailable) && (!style.needsStems || stemsReady)
                    val hint = when {
                        !style.supported -> style.hint
                        style.needsGrid && !gridAvailable -> "сначала нужен анализ с сеткой долей"
                        style.needsStems && !stemsReady -> when {
                            stemsBusy -> "разделение на стемы… ${(stemsProgress * 100).roundToInt()}%"
                            modelInstalled -> "нужны стемы — разделите трек"
                            else -> "нужна модель HTDemucs (Настройки → Стемы)"
                        }
                        else -> null
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                            .clickable(enabled = available && !busy) { selected = style }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { if (available && !busy) selected = style },
                            enabled = available && !busy,
                        )
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                style.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (available) Color.White else Color.White.copy(alpha = 0.45f),
                            )
                            Text(
                                hint?.let { "${style.subtitle} · $it" } ?: style.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (available) Color(0xFFB8B8BE) else Color(0xFF7A7A80),
                            )
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(12.dp),
                ) {
                    Text(
                        "Стемы",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF8E8E93),
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    when {
                            stemsBusy -> {
                                Text("Разделение на стемы… ${(stemsProgress * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                LinearProgressIndicator(
                                    progress = { stemsProgress },
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                )
                                Text(
                                    "HTDemucs работает на устройстве: трек делится на ударные, бас, остальное и вокал",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFB8B8BE),
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                OutlinedButton(onClick = onCancelStems, modifier = Modifier.padding(top = 8.dp)) {
                                    Text("Отменить разделение")
                                }
                            }
                            stemsReady -> {
                                Text(
                                    "Стемы готовы: «Минус» и «Акапелла» доступны",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF34C759),
                                )
                            }
                            else -> {
                                Button(
                                    onClick = onSeparateStems,
                                    enabled = modelInstalled && !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Разделить на стемы")
                                }
                                if (!modelInstalled) {
                                    Text(
                                        "Сначала скачайте модель HTDemucs в Настройках → Стемы",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFB8B8BE),
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                        }
                        stemsError?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFF9F0A),
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                }
                Text(
                    "Сила: ${(intensity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF8E8E93),
                    modifier = Modifier.padding(top = 12.dp),
                )
                Slider(
                    value = intensity,
                    onValueChange = { intensity = it },
                    valueRange = 0f..1f,
                    enabled = !busy,
                )
                if (state.running) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    Text(
                        "Рендер… ${(state.progress * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB8B8BE),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                state.error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9F0A),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                state.doneTitle?.let {
                    Text(
                        "Готово: $it — добавлено в библиотеку",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF34C759),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onStart(selected, intensity) },
                        enabled = !busy && selectedAvailable,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (state.running) "Рендер…" else "Создать версию")
                    }
                    OutlinedButton(onClick = onDismiss, enabled = !state.running) {
                        Text(if (state.doneTitle != null) "Закрыть" else "Отмена")
                    }
                }
            }
        }
    }
}
