package dev.puremusic.android.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_ARTWORK_SIDE = 512
private const val ARTWORK_CACHE_ENTRIES = 32

private val ARTWORK_PALETTES = listOf(
    listOf(Color(0xFF3C86C4), Color(0xFF10293F)),
    listOf(Color(0xFF8E4CB8), Color(0xFF2B1540)),
    listOf(Color(0xFFD06A42), Color(0xFF3E1C12)),
    listOf(Color(0xFF4FA37F), Color(0xFF15382B)),
    listOf(Color(0xFFD6B23A), Color(0xFF3B2F0D)),
    listOf(Color(0xFF5E6AD2), Color(0xFF1D2148)),
)

@Composable
fun Artwork(
    path: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 24.dp,
    placeholderColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    seed: String = path.orEmpty(),
) {
    val loadState by produceState<ArtworkLoadState>(
        initialValue = when {
            path.isNullOrBlank() -> ArtworkLoadState.Missing
            else -> cachedArtwork(path)?.let(ArtworkLoadState::Ready) ?: ArtworkLoadState.Loading
        },
        key1 = path,
    ) {
        value = when {
            path.isNullOrBlank() -> ArtworkLoadState.Missing
            else -> loadArtwork(path)?.let(ArtworkLoadState::Ready) ?: ArtworkLoadState.Missing
        }
    }
    val shape = RoundedCornerShape(cornerRadius)
    when (val state = loadState) {
        is ArtworkLoadState.Ready -> Image(
            bitmap = state.bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape),
        )
        ArtworkLoadState.Loading -> Box(
            modifier = modifier.clip(shape).background(Color(0xFF1C1C1E)),
        )
        ArtworkLoadState.Missing -> {
            val palette = ARTWORK_PALETTES[(seed.hashCode() and 0x7fffffff) % ARTWORK_PALETTES.size]
            val tint = if (path.isNullOrBlank()) iconTint else Color.White.copy(alpha = 0.55f)
            Box(
                modifier = modifier.clip(shape).background(
                    Brush.linearGradient(listOf(palette[0], palette[1])),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val center = Offset(size.width * 0.36f, size.height * 0.40f)
                    val base = minOf(size.width, size.height)
                    for (index in 1..4) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.16f - index * 0.02f),
                            radius = base * (0.10f + index * 0.115f),
                            center = center,
                            style = Stroke(width = (base * 0.012f).coerceAtLeast(1.2f)),
                        )
                    }
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f),
                        radius = base * 0.035f,
                        center = center,
                    )
                }
                if (seed.isBlank()) {
                    Icon(
                        Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

private val SCENE_COLORS = listOf(
    Color(0xFF12304A), Color(0xFF2C1B4A), Color(0xFF4A2418),
    Color(0xFF143B2E), Color(0xFF3A3010), Color(0xFF1F2545),
)

/** Deterministic deep scene tone used behind Now Playing when artwork is absent. */
fun sceneColorFor(seed: String): Color =
    SCENE_COLORS[(seed.hashCode() and 0x7fffffff) % SCENE_COLORS.size]

/** Average colour of the cover, darkened into a deep scene background. */
suspend fun artworkSceneColor(path: String): Color? {
    val key = artworkKey(path)
    sceneColorCache.get(key)?.let { return it }
    val color = computeSceneColor(path)
    if (color != null) sceneColorCache.put(key, color)
    return color
}

private suspend fun computeSceneColor(path: String): Color? = withContext(Dispatchers.IO) {
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > 64 || bounds.outHeight / sample > 64) sample *= 2
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching null
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0L
        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 16).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
                count++
                x += stepX
            }
            y += stepY
        }
        bitmap.recycle()
        if (count == 0L) return@runCatching null
        Color(
            red = ((red / count).toInt() * 0.52f).toInt().coerceIn(0, 255),
            green = ((green / count).toInt() * 0.52f).toInt().coerceIn(0, 255),
            blue = ((blue / count).toInt() * 0.52f).toInt().coerceIn(0, 255),
        )
    }.getOrNull()
}

private sealed interface ArtworkLoadState {
    data class Ready(val bitmap: ImageBitmap) : ArtworkLoadState
    data object Loading : ArtworkLoadState
    data object Missing : ArtworkLoadState
}

private val artworkCache = LruCache<String, ImageBitmap>(ARTWORK_CACHE_ENTRIES)
private val sceneColorCache = LruCache<String, Color>(ARTWORK_CACHE_ENTRIES)

private fun artworkKey(path: String): String {
    val file = File(path)
    return "${file.absolutePath}|${file.length()}|${file.lastModified()}"
}

internal fun cachedArtwork(path: String?): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    return artworkCache.get(artworkKey(path))
}

private suspend fun loadArtwork(path: String): ImageBitmap? {
    val key = artworkKey(path)
    artworkCache.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
        artworkCache.get(key) ?: decodeArtwork(path)?.also { artworkCache.put(key, it) }
    }
}

/** Warm the in-memory artwork cache ahead of a track switch so its cover is ready on the first frame. */
internal suspend fun preloadArtwork(path: String?) {
    if (path.isNullOrBlank() || cachedArtwork(path) != null) return
    loadArtwork(path)
}

private fun decodeArtwork(path: String): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / sample > MAX_ARTWORK_SIDE || bounds.outHeight / sample > MAX_ARTWORK_SIDE) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeFile(path, options)?.asImageBitmap()
}.getOrNull()
