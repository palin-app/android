package org.persiansms.app.design

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.first
import org.persiansms.app.R
import androidx.compose.animation.core.updateTransition

internal object AppMotion {
    val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    const val feedbackMillis = 160
    const val layoutMillis = 220
    const val pageMillis = 260

    val pageFade = fadeIn(tween(layoutMillis, easing = enter), initialAlpha = 0.82f)
    val pageSlide = tween<IntOffset>(pageMillis, easing = enter)

    val controlEnter = fadeIn(tween(feedbackMillis, easing = standard)) +
        scaleIn(tween(layoutMillis, easing = enter), initialScale = 0.9f)
    val controlExit = fadeOut(tween(110, easing = standard)) +
        scaleOut(tween(feedbackMillis, easing = standard), targetScale = 0.96f)
}

@Composable
internal fun <T> AnimatedPage(
    page: T,
    modifier: Modifier = Modifier,
    contentKey: (T) -> Any? = { it },
    direction: (T, T) -> Int = { _, _ -> 0 },
    animateSize: Boolean = false,
    clipBounds: Boolean = true,
    onSettled: ((T) -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val maxOffset = with(LocalDensity.current) { 28.dp.roundToPx() }
    val activeKey = contentKey(page)
    val transition = updateTransition(page, label = "page transition")
    if (onSettled != null) {
        val settled = rememberUpdatedState(onSettled)
        LaunchedEffect(transition, page) {
            snapshotFlow {
                transition.currentState == page && transition.targetState == page && !transition.isRunning
            }.first { it }
            settled.value(page)
        }
    }
    transition.AnimatedContent(
        modifier = if (clipBounds) modifier.clipToBounds() else modifier,
        contentKey = contentKey,
        transitionSpec = {
            val travel = direction(initialState, targetState) * forward
            val fade = AppMotion.pageFade
            val enter = if (travel == 0) fade else {
                fade + slideInHorizontally(AppMotion.pageSlide) {
                    minOf(it / 10, maxOffset) * travel
                }
            }
            (enter togetherWith ExitTransition.None).using(
                if (animateSize) SizeTransform { _, _ -> tween(AppMotion.layoutMillis, easing = AppMotion.standard) }
                else null,
            )
        },
    ) { visiblePage ->
        if (contentKey(visiblePage) == activeKey) content(page)
    }
}

@Composable
internal fun Modifier.pressFeedback(interactions: InteractionSource, enabled: Boolean = true): Modifier {
    val pressed = interactions.collectIsPressedAsState()
    val active = enabled && pressed.value
    val scale = animateFloatAsState(
        targetValue = if (active) 0.93f else 1f,
        animationSpec = tween(if (active) 90 else AppMotion.feedbackMillis, easing = AppMotion.standard),
        label = "press scale",
    )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

@Composable
internal fun Modifier.chevronMotion(expanded: Boolean): Modifier {
    val rotation = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(AppMotion.layoutMillis, easing = AppMotion.standard),
        label = "chevron rotation",
    )
    return graphicsLayer { rotationZ = rotation.value }
}

@Composable
internal fun AppIconButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tonalContainerColor: Color = Color.Unspecified,
    animateIconChanges: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val description = stringResource(label)
    val tonal = tonalContainerColor.isSpecified
    val dark = LocalAppDarkTheme.current
    val touchTarget = if (tonal) Modifier.size(Space.touch) else Modifier
    val iconSize = if (tonal) Modifier.size(if (dark) 20.dp else 22.dp) else Modifier
    val container = if (tonal && dark && enabled) {
        Modifier.size(Space.large).glassSurface(CircleShape, tonalContainerColor)
    } else Modifier
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactions,
        modifier = touchTarget.semantics { contentDescription = description },
    ) {
        Box(modifier = container, contentAlignment = Alignment.Center) {
            val press = Modifier.pressFeedback(interactions, enabled)
            if (animateIconChanges) {
                AnimatedContent(
                    targetState = icon,
                    modifier = press,
                    transitionSpec = { (AppMotion.controlEnter togetherWith AppMotion.controlExit).using(null) },
                    label = "action icon",
                ) { currentIcon ->
                    Icon(painterResource(currentIcon), contentDescription = null, modifier = iconSize)
                }
            } else {
                Icon(painterResource(icon), contentDescription = null, modifier = press.then(iconSize))
            }
        }
    }
}

@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: @Composable () -> Unit,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        title = {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                if (window != null && window.attributes.windowAnimations != R.style.Animation_PersianSms_Dialog) {
                    window.setWindowAnimations(R.style.Animation_PersianSms_Dialog)
                }
            }
            title()
        },
        text = text,
        shape = MaterialTheme.shapes.large,
        containerColor = colors.surfaceContainer,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurfaceVariant,
        tonalElevation = 0.dp,
        properties = properties,
    )
}
