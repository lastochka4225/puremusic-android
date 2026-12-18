package dev.puremusic.android.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.PowerManager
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
import androidx.compose.runtime.withFrameNanos
import kotlin.math.cos
import kotlin.math.exp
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
    var reduced by remember { mutableStateOf(animationsDisabled(context)) }
    val active = foreground && player.isPlaying && !player.isBuffering && style != CoverStyle.OFF
    DisposableEffect(active) {
        if (active) LiveCoverSignal.retain()
        onDispose { if (active) LiveCoverSignal.release() }
    }

    // Всё, что меняется каждый кадр, читается только в draw-фазе (Canvas / graphicsLayer),
    // поэтому анимация идёт на каждой частоте обновления экрана без рекомпозиций.
    val levelsState = remember(player.mediaId) { mutableStateOf(CoverMeterFrame(0f, 0f, 0f, 0f)) }
    val energyState = remember(player.mediaId) { mutableFloatStateOf(0f) }
    val angleState = remember(player.mediaId) { mutableFloatStateOf(0f) }
    val wave = remember(player.mediaId) { FloatArray(WAVE_SAMPLES) }
    // [head, count] кольцевого буфера формы волны (~2 c на 120 Гц).
    val waveState = remember(player.mediaId) { intArrayOf(0, 0) }
    val waveTick = remember(player.mediaId) { mutableIntStateOf(0) }
    val currentPlayer by rememberUpdatedState(player)

    LaunchedEffect(active, player.mediaId, style, foreground, reduced) {
        if (!foreground || reduced) {
            energyState.floatValue = 0f
            angleState.floatValue = 0f
            return@LaunchedEffect
        }
        if (active) LiveCoverSignal.clear()
        var energy = energyState.floatValue
        var frame = 0
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.1)
            last = now
            if (frame++ % 20 == 0) {
                val r = animationsDisabled(context)
                if (r != reduced) reduced = r
            }
            if (active) {
                val lv = LiveCoverSignal.current()
                levelsState.value = lv
                val k = (1.0 - exp(-dt / ENERGY_TAU)).toFloat()
                energy += (lv.bass * intensity - energy) * k
                if (style == CoverStyle.WAVE) {
                    val head = waveState[0]
                    val count = waveState[1]
                    val slot = (head + count) % WAVE_SAMPLES
                    wave[slot] = lv.bass
                    if (count < WAVE_SAMPLES) {
                        waveState[1] = count + 1
                    } else {
                        waveState[0] = (head + 1) % WAVE_SAMPLES
                    }
                    waveTick.intValue++
                }
            } else {
                val k = (1.0 - exp(-dt / ENERGY_TAU)).toFloat()
                energy += (0f - energy) * k
                if (energy < 0.0008f) energy = 0f
            }
            if (style == CoverStyle.VINYL) {
                val p = currentPlayer
                val position = p.positionMs + if (p.isPlaying) {
                    ((android.os.SystemClock.elapsedRealtime() - p.positionSampledAtMs) * p.playbackSpeed).toLong()
                } else 0L
                angleState.floatValue = ((position % 1800) / 1800f * 360)
            } else if (angleState.floatValue != 0f) {
                angleState.floatValue = 0f
            }
            energyState.floatValue = energy
            if (!active && energy == 0f) break
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = center
            val radius = size.minDimension * 0.46f
            val energy = energyState.floatValue
            val levels = levelsState.value
            val actual = if (style == CoverStyle.AUTO) {
                if (levels.bass > 0.75f) CoverStyle.BEAT else CoverStyle.BREATHE
            } else {
                style
            }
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
                val actual = if (style == CoverStyle.AUTO) {
                    if (levelsState.value.bass > 0.75f) CoverStyle.BEAT else CoverStyle.BREATHE
                } else {
                    style
                }
                val e = energyState.floatValue
                val s = if (reduced || actual == CoverStyle.OFF || actual == CoverStyle.VINYL) 1f else when (actual) {
                    CoverStyle.BEAT -> 1f + e * e * 0.09f
                    CoverStyle.BREATHE, CoverStyle.AUTO -> 1f + e * 0.055f
                    else -> 1f + e * 0.018f
                }
                scaleX = s
                scaleY = s
                rotationZ = angleState.floatValue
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
            waveTick.intValue
            val head = waveState[0]
            val count = waveState[1]
            if (count > 1) {
                val path = Path()
                for (i in 0 until count) {
                    val value = wave[(head + i) % WAVE_SAMPLES]
                    val x = size.width * i / (count - 1)
                    val y = size.height * 0.95f - value * intensity * 32.dp.toPx()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Color.White.copy(alpha = 0.7f), style = Stroke(2.dp.toPx()))
            }
        }
    }
}

private const val WAVE_SAMPLES = 240
private const val ENERGY_TAU = 0.07

private fun animationsDisabled(context: Context): Boolean =
    !ValueAnimator.areAnimatorsEnabled() ||
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
