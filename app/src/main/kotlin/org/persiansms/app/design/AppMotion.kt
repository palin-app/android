package org.persiansms.app.design

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import org.persiansms.app.R

internal fun navigationMotion(direction: Int = 0): ContentTransform {
    val enter = tween<Float>(220, delayMillis = 35, easing = LinearOutSlowInEasing)
    val exit = tween<Float>(150, easing = FastOutLinearInEasing)
    if (direction == 0) return fadeIn(enter) togetherWith fadeOut(exit)
    val arriving = fadeIn(enter) + slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) {
        it * direction / 12
    }
    val leaving = fadeOut(exit) + slideOutHorizontally(tween(150, easing = FastOutLinearInEasing)) {
        -it * direction / 12
    }
    return arriving togetherWith leaving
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
        properties = properties,
    )
}
