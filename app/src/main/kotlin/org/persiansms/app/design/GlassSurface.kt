package org.persiansms.app.design

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
internal fun Modifier.lightFloatingShadow(
    shape: Shape = CircleShape,
    strength: () -> Float = { 1f },
): Modifier {
    if (LocalAppDarkTheme.current) return this
    val density = LocalDensity.current
    return dropShadow(shape) {
        with(density) {
            radius = 5.dp.toPx()
            offset = Offset(0f, 2.dp.toPx())
        }
        color = Color.Black.copy(alpha = 0.16f * strength())
    }
}

@Composable
internal fun Modifier.glassSurface(
    shape: Shape,
    tint: Color,
    strength: () -> Float = { 1f },
): Modifier {
    val dark = LocalAppDarkTheme.current
    return clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val material = Brush.verticalGradient(
            0f to lerp(tint, Color.White, if (dark) 0.045f else 0.32f).copy(alpha = 0.90f),
            0.24f to tint.copy(alpha = 0.87f),
            0.66f to tint.copy(alpha = 0.86f),
            1f to lerp(tint, Color.Black, if (dark) 0.10f else 0.045f).copy(alpha = 0.91f),
        )
        val rim = if (dark) Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.17f),
            0.28f to Color.White.copy(alpha = 0.065f),
            0.72f to Color.White.copy(alpha = 0.035f),
            1f to Color.Black.copy(alpha = 0.18f),
        ) else Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.92f),
            0.35f to Color.White.copy(alpha = 0.40f),
            0.75f to Color.Black.copy(alpha = 0.06f),
            1f to Color.Black.copy(alpha = 0.16f),
        )
        val rimStroke = Stroke(if (dark) 1.5.dp.toPx() else 1.dp.toPx())
        onDrawBehind {
            val opacity = strength()
            if (opacity > 0f) {
                drawOutline(outline, material, alpha = opacity)
                drawOutline(outline, rim, alpha = opacity, style = rimStroke)
            }
        }
    }
}
