package org.persiansms.app.design

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    description: String? = null,
    @StringRes actionLabel: Int? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        EmptyStateArt(icon)
        Column(
            Modifier.widthIn(max = 344.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                color = colors.onSurface,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
            if (description != null) {
                Text(
                    description,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.heightIn(min = Space.touch), colors = primaryButtonColors()) {
                Text(stringResource(actionLabel), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun EmptyStateArt(@DrawableRes icon: Int) {
    val colors = MaterialTheme.colorScheme
    if (LocalAppDarkTheme.current) {
        Box(
            Modifier.size(76.dp).glassSurface(CircleShape, colors.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
        }
        return
    }
    Box(Modifier.size(144.dp, 104.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val scale = size.minDimension
            val tile = scale * 0.72f
            val corner = CornerRadius(tile * 0.31f)
            val tileOrigin = center - Offset(tile / 2, tile / 2)
            rotate(-17f) {
                drawRoundRect(
                    colors.secondaryContainer,
                    topLeft = tileOrigin + Offset(-scale * 0.10f, -scale * 0.03f),
                    size = Size(tile, tile),
                    cornerRadius = corner,
                )
            }
            drawRoundRect(
                colors.primaryContainer,
                topLeft = tileOrigin,
                size = Size(tile, tile),
                cornerRadius = corner,
            )
            val accent = scale * 0.05f
            val accentCenter = Offset(size.width * 0.86f, size.height * 0.24f)
            drawLine(
                colors.primary,
                accentCenter - Offset(accent, 0f),
                accentCenter + Offset(accent, 0f),
                strokeWidth = 2.dp.toPx(),
            )
            drawLine(
                colors.primary,
                accentCenter - Offset(0f, accent),
                accentCenter + Offset(0f, accent),
                strokeWidth = 2.dp.toPx(),
            )
            drawCircle(
                colors.tertiary,
                radius = scale * 0.027f,
                center = Offset(size.width * 0.14f, size.height * 0.76f),
            )
        }
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(36.dp),
            tint = colors.onPrimaryContainer,
        )
    }
}

internal data class CenterLastItem(override val spacing: Dp = 0.dp) : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        if (sizes.isEmpty()) return
        val gap = spacing.roundToPx()
        var top = 0
        for (index in 0 until sizes.lastIndex) {
            outPositions[index] = top
            top += sizes[index] + gap
        }
        outPositions[sizes.lastIndex] = top + (totalSize - top - sizes.last()).coerceAtLeast(0) / 2
    }
}
