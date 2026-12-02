package org.persiansms.app.feature.onboarding

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.glassSurface

@Composable
internal fun OnboardingPreview(spam: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val shape = MaterialTheme.shapes.extraLarge
    val glass = if (dark) Modifier.glassSurface(shape, colors.surfaceContainer) else Modifier
    val container = if (spam) colors.tertiaryContainer else colors.primaryContainer
    val accent = when {
        dark -> colors.onSurface
        spam -> colors.onTertiaryContainer
        else -> colors.onPrimaryContainer
    }
    Surface(
        modifier = modifier.fillMaxWidth().then(glass).clearAndSetSemantics {},
        color = if (dark) Color.Transparent else container,
        shape = shape,
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = Space.medium).height(172.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = Stroke(width = 1.dp.toPx())
                drawCircle(accent.copy(alpha = 0.16f), size.height * 0.44f, style = stroke)
                drawCircle(accent.copy(alpha = 0.12f), size.height * 0.60f, style = stroke)
                drawCircle(accent.copy(alpha = 0.55f), 3.dp.toPx(), Offset(size.width * 0.14f, size.height * 0.24f))
                drawCircle(accent.copy(alpha = 0.32f), 4.dp.toPx(), Offset(size.width * 0.87f, size.height * 0.74f))
            }
            Column(
                Modifier.widthIn(max = 248.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                PreviewRow(
                    R.drawable.ic_mark, colors.secondaryContainer, colors.onSecondaryContainer,
                    Modifier.fillMaxWidth(0.82f),
                )
                PreviewRow(
                    if (spam) R.drawable.ic_spam else R.drawable.ic_inbox,
                    if (dark) colors.secondaryContainer else container,
                    accent, Modifier.align(Alignment.End).fillMaxWidth(0.88f),
                )
            }
        }
    }
}

@Composable
private fun PreviewRow(
    @DrawableRes icon: Int,
    badge: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = colors.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = if (LocalAppDarkTheme.current) 0.dp else 2.dp,
    ) {
        Row(
            Modifier.padding(Space.small),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).background(badge, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(20.dp), tint = foreground)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Box(Modifier.fillMaxWidth(0.54f).height(5.dp).background(colors.outline, CircleShape))
                Box(Modifier.fillMaxWidth(0.84f).height(5.dp).background(colors.outlineVariant, CircleShape))
            }
        }
    }
}
