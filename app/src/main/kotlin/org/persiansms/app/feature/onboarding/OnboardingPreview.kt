package org.persiansms.app.feature.onboarding

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.BrandIcon
import org.persiansms.app.design.Space
import org.persiansms.app.design.chatPalette
import org.persiansms.app.design.glassSurface

@Composable
internal fun OnboardingPreview(spam: Boolean, active: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(if (spam) R.string.onboarding_preview_spam_a11y else R.string.onboarding_preview_privacy_a11y)
    val progress by animateFloatAsState(
        if (active) 1f else 0f,
        animationSpec = tween(AppMotion.pageMillis, easing = AppMotion.enter),
        label = "onboarding illustration",
    )
    PreviewFrame(modifier.clearAndSetSemantics { contentDescription = description }) {
        if (spam) {
            Column(
                Modifier.widthIn(max = 340.dp).fillMaxWidth().padding(Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.compact),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                    BrandIcon(32.dp)
                    Text(stringResource(R.string.onboarding_ai_label), style = MaterialTheme.typography.labelLarge)
                }
                MessageExample(
                    R.drawable.ic_check, R.string.onboarding_example_otp_title, R.string.onboarding_example_otp_body,
                    R.string.onboarding_example_inbox, colors.tertiaryContainer, colors.onTertiaryContainer,
                    Modifier.fillMaxWidth(),
                )
                MessageExample(
                    R.drawable.ic_spam, R.string.onboarding_example_spam_title, R.string.onboarding_example_spam_body,
                    R.string.onboarding_example_spam, colors.errorContainer, colors.onErrorContainer,
                    Modifier.fillMaxWidth(0.94f).align(Alignment.End).graphicsLayer {
                        translationY = (1f - progress) * 14.dp.toPx()
                        alpha = 0.65f + progress * 0.35f
                    },
                )
                Text(
                    stringResource(R.string.onboarding_example_caption),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.medium),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(96.dp).graphicsLayer {
                        scaleX = 0.86f + 0.14f * progress
                        scaleY = scaleX
                    }.background(colors.surfaceContainerHigh, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(42.dp), tint = colors.primary)
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    PrivacyPoint(R.drawable.ic_device, R.string.onboarding_privacy_local)
                    PrivacyPoint(R.drawable.ic_lock, R.string.onboarding_privacy_no_server)
                    PrivacyPoint(R.drawable.ic_check, R.string.onboarding_privacy_no_tracking)
                }
            }
        }
    }
}

@Composable
internal fun OnboardingReadyPreview(ready: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(80.dp).background(colors.primaryContainer, CircleShape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (ready) R.drawable.ic_check else R.drawable.ic_settings), null,
            Modifier.size(36.dp), tint = colors.onPrimaryContainer,
        )
    }
}

@Composable
private fun PreviewFrame(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    val accent = colors.onSurface
    Surface(
        modifier = modifier.fillMaxWidth().glassSurface(shape, colors.surfaceContainer),
        color = Color.Transparent,
        shape = shape,
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 200.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = Stroke(width = 1.dp.toPx())
                val radius = size.minDimension
                drawCircle(accent.copy(alpha = 0.12f), radius * 0.34f, style = stroke)
                drawCircle(accent.copy(alpha = 0.08f), radius * 0.49f, style = stroke)
                drawCircle(accent.copy(alpha = 0.48f), 3.dp.toPx(), Offset(size.width * 0.12f, size.height * 0.20f))
                drawCircle(accent.copy(alpha = 0.28f), 4.dp.toPx(), Offset(size.width * 0.88f, size.height * 0.76f))
            }
            content()
        }
    }
}

@Composable
private fun MessageExample(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes body: Int,
    @StringRes result: Int,
    badgeColor: Color,
    badgeForeground: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Row(
            Modifier.padding(Space.compact),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.size(36.dp).background(badgeColor, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(20.dp), tint = badgeForeground)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Surface(color = badgeColor, contentColor = badgeForeground, shape = CircleShape) {
                    Text(
                        stringResource(result), Modifier.padding(horizontal = Space.small, vertical = Space.tiny),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyPoint(@DrawableRes icon: Int, @StringRes label: Int) {
    val colors = MaterialTheme.colorScheme
    val palette = chatPalette()
    Surface(color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.fillMaxWidth().padding(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = palette.outgoing)
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
