package dev.puremusic.android.ui

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Real liquid-glass surface: draws a blurred copy of the captured screen content
 * behind the surface using Android's RenderEffect (API 31+), then adds a dark
 * scrim for readability, a bright specular top edge and a thin hairline border.
 * On API <31 it falls back to a semi-opaque apple-style dark tint.
 *
 * @param contentLayer layer recorded by the backdrop source (`Modifier.recordBackdrop`).
 * @param sourcePosition window position of the backdrop source.
 */
@Composable
fun GlassSurface(
    contentLayer: GraphicsLayer,
    sourcePosition: Offset,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    blurRadius: Dp = 42.dp,
    scrimColor: Color = Color(0xFF0C0C0E).copy(alpha = 0.70f),
    fallbackColor: Color = Color(0xFF141416).copy(alpha = 0.97f),
    tintColor: Color = Color.White.copy(alpha = 0.10f),
    content: @Composable BoxScope.() -> Unit,
) {
    var targetPosition by remember { mutableStateOf(Offset.Zero) }
    val radiusPx = with(LocalDensity.current) { blurRadius.toPx() }
    val blurEffect = remember(radiusPx) {
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
            }.getOrNull()
        } else {
            null
        }
    }

    Box(
        modifier
            .onGloballyPositioned { targetPosition = it.positionInWindow() }
            .shadow(elevation = 16.dp, shape = shape, clip = false)
            .clip(shape),
    ) {
        if (blurEffect != null) {
            // Backdrop: re-draw the captured screen layer shifted into this child's coordinates.
            Box(
                Modifier.matchParentSize().graphicsLayer { renderEffect = blurEffect },
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val dx = -(targetPosition.x - sourcePosition.x)
                    val dy = -(targetPosition.y - sourcePosition.y)
                    translate(left = dx, top = dy) {
                        drawLayer(contentLayer)
                    }
                }
            }
            Box(Modifier.matchParentSize().background(scrimColor))
        } else {
            Box(Modifier.matchParentSize().background(fallbackColor))
        }
        // Gloss on top + extra darkening at the bottom so text stays readable even
        // when bright artwork passes behind the panel.
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to tintColor,
                    0.45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.24f),
                ),
            ),
        )
        Box(
            Modifier.matchParentSize().border(
                BorderStroke(
                    0.9.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.10f)),
                    ),
                ),
                shape,
            ),
        )
        content()
    }
}
