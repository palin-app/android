package org.persiansms.app.feature.sms

import android.content.res.Configuration
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.LocalAppDarkTheme

@Composable
internal fun MessageEmojiPicker(enabled: Boolean, onEmojiPicked: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    SmsIconButton(R.drawable.ic_emoji, R.string.sms_choose_emoji, {
        keyboard?.hide()
        expanded = true
    }, enabled)
    if (!expanded) return

    val pickEmoji by rememberUpdatedState(onEmojiPicked)
    val dark = LocalAppDarkTheme.current
    val theme = if (dark) {
        androidx.appcompat.R.style.ThemeOverlay_AppCompat_Dark
    } else {
        androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
    }
    AppAlertDialog(
        onDismissRequest = { expanded = false },
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_choose_emoji)) },
        text = {
            key(dark) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                    factory = { context ->
                        val themedContext = ContextThemeWrapper(context, theme).apply {
                            applyOverrideConfiguration(Configuration().apply {
                                uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                            })
                        }
                        EmojiPickerView(themedContext).apply {
                            emojiGridColumns = 6
                            setOnEmojiPickedListener { pickEmoji(it.emoji) }
                        }
                    },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.sms_close_emoji)) }
        },
    )
}
