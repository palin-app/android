package org.persiansms.app.feature.sms

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import org.persiansms.app.R
import org.persiansms.app.data.messageTextScaleRange

@Composable
internal fun Modifier.messageTextZoom(scale: MutableFloatState, onCommit: (Float) -> Unit): Modifier {
    val saveScale by rememberUpdatedState(onCommit)
    val larger = stringResource(R.string.sms_increase_text_size)
    val smaller = stringResource(R.string.sms_decrease_text_size)

    return semantics {
        customActions = buildList {
            if (scale.floatValue < messageTextScaleRange.endInclusive) {
                add(CustomAccessibilityAction(larger) {
                    scale.floatValue = (scale.floatValue + 0.125f).coerceIn(messageTextScaleRange)
                    saveScale(scale.floatValue)
                    true
                })
            }
            if (scale.floatValue > messageTextScaleRange.start) {
                add(CustomAccessibilityAction(smaller) {
                    scale.floatValue = (scale.floatValue - 0.125f).coerceIn(messageTextScaleRange)
                    saveScale(scale.floatValue)
                    true
                })
            }
        }
    }.pointerInput(scale) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val initialScale = scale.floatValue
            var pinching = false
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed && it.type == PointerType.Touch } >= 2) {
                        pinching = true
                        val zoom = event.calculateZoom()
                        if (zoom.isFinite() && zoom > 0f) {
                            scale.floatValue = (scale.floatValue * zoom).coerceIn(messageTextScaleRange)
                        }
                    }
                    if (pinching) event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            } finally {
                if (pinching && scale.floatValue != initialScale) saveScale(scale.floatValue)
            }
        }
    }
}
