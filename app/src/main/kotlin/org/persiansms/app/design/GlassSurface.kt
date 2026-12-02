package org.persiansms.app.design

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

internal fun Modifier.glassSurface(
    shape: Shape,
    tint: Color,
    strength: () -> Float = { 1f },
): Modifier = clip(shape).drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val material = Brush.verticalGradient(
        0f to lerp(tint, Color.White, 0.045f).copy(alpha = 0.90f),
        0.24f to tint.copy(alpha = 0.87f),
        0.66f to tint.copy(alpha = 0.86f),
        1f to lerp(tint, Color.Black, 0.10f).copy(alpha = 0.91f),
    )
    val rim = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.17f),
        0.28f to Color.White.copy(alpha = 0.065f),
        0.72f to Color.White.copy(alpha = 0.035f),
        1f to Color.Black.copy(alpha = 0.18f),
    )
    val rimStroke = Stroke(1.5.dp.toPx())
    onDrawBehind {
        val opacity = strength()
        if (opacity > 0f) {
            drawOutline(outline, material, alpha = opacity)
            drawOutline(outline, rim, alpha = opacity, style = rimStroke)
        }
    }
}
