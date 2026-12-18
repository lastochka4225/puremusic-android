package dev.puremusic.android.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.PowerManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.puremusic.android.domain.CoverMeterFrame
import dev.puremusic.android.playback.LiveCoverSignal
import dev.puremusic.android.playback.PlayerUiState
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.PI

enum class CoverStyle(val title: String) {
    OFF("Выключено"),
    BREATHE("Дыхание"),
    HALO("Ореол"),
    BEAT("Пульс"),
    RIPPLES("Рябь"),
    SPECTRUM("Спектр"),
    WAVE("Волна"),
    AURA("Аура"),
    VINYL("Винил"),
    AUTO("Авто"),
}

@Stable
class LiveCoverSettingsState internal constructor(
    initialStyle: CoverStyle,
    initialIntensity: Float,
    private val saveStyle: (CoverStyle) -> Unit,
    private val saveIntensity: (Float) -> Unit,
) {
    var style by mutableStateOf(initialStyle)
        private set
    var intensity by mutableFloatStateOf(initialIntensity.coerceIn(0f, 1f))
        private set

    fun selectStyle(value: CoverStyle) {
        if (value == style) return
        style = value
        saveStyle(value)
    }

    fun previewIntensity(value: Float) {
        intensity = value.coerceIn(0f, 1f)
    }

    fun commitIntensity() {
        saveIntensity(intensity)
    }
}

@Composable
fun rememberLiveCoverSettings(): LiveCoverSettingsState {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("puremusic_settings", Context.MODE_PRIVATE) }
    return remember(prefs) {
        val style = runCatching {
            CoverStyle.valueOf(prefs.getString("live_cover_style", "BREATHE")!!)
        }.getOrDefault(CoverStyle.BREATHE)
        LiveCoverSettingsState(
            initialStyle = style,
            initialIntensity = prefs.getFloat("live_cover_intensity", 0.5f),
            saveStyle = { prefs.edit().putString("live_cover_style", it.name).apply() },
            saveIntensity = { prefs.edit().putFloat("live_cover_intensity", it).apply() },
        )
    }
}

@Composable
fun LiveCoverSettingsDialog(
    state: LiveCoverSettingsState,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Живая обложка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Движение от настоящего звука. Нет сигнала — обложка стоит.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                CoverStyle.entries.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { option ->
                            Row(
                                Modifier.weight(1f).heightIn(min = 44.dp).clickable {
                                    state.selectStyle(option)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = state.style == option, onClick = null)
                                Text(option.title, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Интенсивность · ${(state.intensity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = state.intensity,
                    onValueChange = state::previewIntensity,
                    onValueChangeFinished = state::commitIntensity,
                )
                Text(
                    "При экономии энергии и отключённых системных анимациях движение ограничено.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
    )
}

@Composable
fun LiveArtwork(
    player: PlayerUiState,
    tint: Color,
    style: CoverStyle,
    intensity: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var levels by remember(player.mediaId) { mutableStateOf(CoverMeterFrame(0f, 0f, 0f, 0f)) }
    val history = remember(player.mediaId) { mutableStateListOf<Float>() }
    var reduced by remember { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    val active = foreground && player.isPlaying && !player.isBuffering && style != CoverStyle.OFF
    DisposableEffect(active) {
        if (active) LiveCoverSignal.retain()
        onDispose { if (active) LiveCoverSignal.release() }
    }
    LaunchedEffect(active, player.mediaId, style) {
        levels = CoverMeterFrame(0f, 0f, 0f, 0f)
        if (active) {
            LiveCoverSignal.clear()
            while (true) {
                reduced = !ValueAnimator.areAnimatorsEnabled() ||
                    (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode
                levels = LiveCoverSignal.current()
                history.add(levels.bass)
                if (history.size > 60) history.removeAt(0)
                delay(if (reduced) 100 else 33)
            }
        }
    }
    val energy by animateFloatAsState(
        if (active) levels.bass * intensity else 0f,
        tween(if (reduced) 200 else 70),
        label = "bass",
    )
    val actual = if (style == CoverStyle.AUTO) {
        if (levels.bass > 0.75f) CoverStyle.BEAT else CoverStyle.BREATHE
    } else style
    val scale = if (reduced || actual == CoverStyle.OFF || actual == CoverStyle.VINYL) 1f else when (actual) {
        CoverStyle.BEAT -> 1f + energy * energy * 0.09f
        CoverStyle.BREATHE, CoverStyle.AUTO -> 1f + energy * 0.055f
        else -> 1f + energy * 0.018f
    }
    // Smooth position-derived rotation from an interpolated timeline, frozen on pause.
    val currentPlayer by rememberUpdatedState(player)
    var angle by remember(player.mediaId) { mutableFloatStateOf(0f) }
    LaunchedEffect(player.mediaId, style, active, reduced) {
        if (style == CoverStyle.VINYL && foreground) while (true) {
            val p = currentPlayer
            val position = p.positionMs + if (p.isPlaying) {
                ((android.os.SystemClock.elapsedRealtime() - p.positionSampledAtMs) * p.playbackSpeed).toLong()
            } else 0L
            angle = if (!reduced) ((position % 1800) / 1800f * 360) else 0f
            delay(33)
        } else angle = 0f
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = center
            val radius = size.minDimension * 0.46f
            if (style != CoverStyle.OFF && energy > 0.001f) {
                repeat(5) { ring ->
                    drawCircle(
                        tint.copy(alpha = (energy * 0.10f / (ring + 1)).coerceIn(0f, 1f)),
                        radius * (1.03f + ring * 0.035f),
                        center,
                    )
                }
                if (!reduced) when (actual) {
                    CoverStyle.HALO, CoverStyle.RIPPLES -> repeat(3) { ring ->
                        drawCircle(
                            Color.White.copy(alpha = energy * (0.25f - ring * 0.06f)),
                            radius * (1f + ring * 0.05f + energy * 0.08f),
                            center,
                            style = Stroke(2.dp.toPx()),
                        )
                    }
                    CoverStyle.SPECTRUM -> repeat(64) { bar ->
                        val theta = bar * 2 * PI / 64 - PI / 2
                        val band = when (bar % 3) { 0 -> levels.low; 1 -> levels.mid; else -> levels.high }
                        val length = (4 + band * intensity * 28) * density
                        val x = cos(theta).toFloat()
                        val y = sin(theta).toFloat()
                        drawLine(
                            Color.White.copy(alpha = 0.25f + energy * 0.6f),
                            center + Offset(x * radius * 1.09f, y * radius * 1.09f),
                            center + Offset(x * (radius * 1.09f + length), y * (radius * 1.09f + length)),
                            2.dp.toPx(),
                        )
                    }
                    CoverStyle.AURA -> repeat(4) { i ->
                        val theta = i * PI / 2 + energy
                        drawCircle(
                            tint.copy(alpha = energy * 0.22f),
                            radius * 0.55f,
                            center + Offset(
                                cos(theta).toFloat() * radius * 0.65f,
                                sin(theta).toFloat() * radius * 0.65f,
                            ),
                        )
                    }
                    else -> Unit
                }
            }
        }
        Artwork(
            player.artworkPath,
            Modifier.fillMaxSize(0.88f).graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationZ = angle
            },
            cornerRadius = if (style == CoverStyle.VINYL) 1000.dp else 28.dp,
            iconSize = 88.dp,
            seed = player.mediaId ?: player.title,
        )
        if (style == CoverStyle.VINYL) Canvas(Modifier.fillMaxSize(0.88f)) {
            repeat(8) {
                drawCircle(
                    Color.Black.copy(alpha = 0.12f),
                    size.minDimension * (0.27f + it * 0.027f),
                    style = Stroke(1.dp.toPx()),
                )
            }
            drawCircle(Color.Black, size.minDimension * 0.035f)
        }
        if (style == CoverStyle.WAVE && !reduced) Canvas(Modifier.fillMaxSize()) {
            if (history.size > 1) {
                val path = Path()
                history.forEachIndexed { i, value ->
                    val x = size.width * i / (history.size - 1)
                    val y = size.height * 0.95f - value * intensity * 32.dp.toPx()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Color.White.copy(alpha = 0.7f), style = Stroke(2.dp.toPx()))
            }
        }
    }
}
