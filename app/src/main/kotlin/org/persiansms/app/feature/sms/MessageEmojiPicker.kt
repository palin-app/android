package org.persiansms.app.feature.sms

import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import kotlinx.coroutines.delay
import org.persiansms.app.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MessageEmojiPicker(
    enabled: Boolean,
    messageFocus: FocusRequester,
    onEmojiPicked: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var awaitingKeyboard by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val keyboardVisible = WindowInsets.isImeVisible
    val openPicker = {
        awaitingKeyboard = false
        keyboard?.hide()
        expanded = true
    }
    LaunchedEffect(awaitingKeyboard, keyboardVisible, enabled, view) {
        if (awaitingKeyboard) {
            if (enabled && !keyboardVisible) {
                delay(900)
                if (view.hasWindowFocus()) openPicker()
            }
            awaitingKeyboard = false
        }
    }

    val colors = IconButtonDefaults.iconButtonColors()
    Box(
        modifier = Modifier.size(48.dp).clip(CircleShape).combinedClickable(
            enabled = enabled,
            role = Role.Button,
            onLongClickLabel = stringResource(R.string.sms_open_app_emoji),
            onLongClick = openPicker,
            onClick = {
                if (keyboard == null) {
                    openPicker()
                } else {
                    messageFocus.requestFocus()
                    awaitingKeyboard = !keyboardVisible
                    keyboard.show()
                }
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_emoji),
            contentDescription = stringResource(R.string.sms_choose_emoji),
            tint = if (enabled) colors.contentColor else colors.disabledContentColor,
        )
    }
    if (!expanded) return

    val pickEmoji by rememberUpdatedState(onEmojiPicked)
    val theme = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        androidx.appcompat.R.style.ThemeOverlay_AppCompat_Dark
    } else {
        androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
    }
    AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text(stringResource(R.string.sms_choose_emoji)) },
        text = {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(300.dp),
                factory = { context ->
                    EmojiPickerView(ContextThemeWrapper(context, theme)).apply {
                        emojiGridColumns = 6
                        setOnEmojiPickedListener { pickEmoji(it.emoji) }
                    }
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.sms_close_emoji)) }
        },
    )
}
