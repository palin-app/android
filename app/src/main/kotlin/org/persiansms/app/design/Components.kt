package org.persiansms.app.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.persiansms.app.R

internal val ExplicitDismissDialogProperties = DialogProperties(
    dismissOnBackPress = false,
    dismissOnClickOutside = false,
)

@Composable
internal fun BrandLockup(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Surface(
            color = colors.primary,
            contentColor = colors.onPrimary,
            shape = MaterialTheme.shapes.small,
        ) {
            Box(Modifier.size(Space.extraLarge), contentAlignment = Alignment.Center) {
                AppIcon(R.drawable.ic_mark)
            }
        }
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun PageHeading(title: String, description: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { heading() },
        )
        if (description != null) {
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun MessageEmptyState(
    @DrawableRes icon: Int,
    title: String,
    description: String,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 480.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = Space.gutter, vertical = Space.medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.medium),
                ) {
                    EmptyStateText(title, description, TextAlign.Start, Modifier.weight(1f))
                    SignalArt(icon, compact = true)
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(Space.gutter),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SignalArt(icon)
                    Spacer(Modifier.height(Space.medium))
                    EmptyStateText(title, description, TextAlign.Center, Modifier.widthIn(max = 300.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyStateText(title: String, description: String, align: TextAlign, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = align,
            modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SignalArt(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    featured: Boolean = false,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val artColor = colors.primary
    val width = when {
        featured && !compact -> 270.dp
        featured -> 200.dp
        compact -> 132.dp
        else -> 184.dp
    }
    val height = when {
        featured && !compact -> 168.dp
        featured -> 112.dp
        compact -> 92.dp
        else -> 120.dp
    }
    val badge = when {
        featured && !compact -> 76.dp
        compact -> 52.dp
        else -> 58.dp
    }
    Box(
        modifier = modifier.size(width, height),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val scale = size.minDimension
            val stroke = Stroke(width = 1.dp.toPx())
            drawCircle(artColor.copy(alpha = 0.12f), scale * 0.39f, style = stroke)
            drawCircle(artColor.copy(alpha = 0.17f), scale * 0.31f, style = stroke)
            for (x in 1..7) {
                for (y in 1..5) {
                    val point = Offset(size.width * x / 8, size.height * y / 6)
                    drawCircle(artColor.copy(alpha = 0.16f), 1.dp.toPx(), point)
                }
            }
            val accent = Size(scale * 0.075f, scale * 0.075f)
            drawRoundRect(
                color = artColor.copy(alpha = 0.47f),
                topLeft = Offset(size.width * 0.25f, size.height * 0.28f),
                size = accent,
                cornerRadius = CornerRadius(accent.width / 3),
            )
            drawCircle(
                color = artColor.copy(alpha = 0.53f),
                radius = scale * 0.019f,
                center = Offset(size.width * 0.77f, size.height * 0.65f),
            )
        }
        Box(
            Modifier.size(badge).background(
                color = if (featured) colors.primary else colors.primaryContainer,
                shape = CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(if (featured && !compact) 38.dp else 30.dp),
                tint = if (featured) colors.onPrimary else colors.onPrimaryContainer,
            )
        }
    }
}

@Composable
internal fun DetailRow(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = MaterialTheme.shapes.small,
        ) {
            Box(Modifier.size(Space.extraLarge), contentAlignment = Alignment.Center) {
                AppIcon(icon)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AppIcon(@DrawableRes icon: Int) {
    Icon(painter = painterResource(icon), contentDescription = null)
}
