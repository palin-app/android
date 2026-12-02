package org.persiansms.app.feature.sms

import android.content.res.Configuration
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import org.persiansms.app.R
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.primaryButtonColors

@Composable
internal fun MessageEmojiPicker(
    enabled: Boolean,
    onEmojiPicked: (String) -> Unit,
    onKeyboardRequested: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    SmsIconButton(R.drawable.ic_emoji, R.string.sms_choose_emoji, {
        keyboard?.hide()
        expanded = true
    }, enabled)
    if (!expanded) return

    SlidingSheet(onDismiss = { expanded = false }, maxWidth = 480.dp, showDragHandle = true) { interactive, dismissThen ->
        val close = { dismissThen {} }
        SheetHeader(R.string.sms_choose_emoji, onClose = close, enabled = interactive)
        BoxWithConstraints(
            Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = Space.medium),
        ) {
            val columns = ((maxWidth - Space.tiny * 2) / Space.touch).toInt().coerceIn(1, 9)
            val showHint = maxHeight >= 340.dp
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (showHint) {
                    Text(
                        stringResource(R.string.sms_emoji_picker_hint),
                        modifier = Modifier.padding(horizontal = Space.tiny),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                EmojiPickerGrid(
                    columns = columns,
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth().height(336.dp),
                    onPick = onEmojiPicked.takeIf { enabled && interactive },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = close,
                enabled = interactive,
                modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                shape = MaterialTheme.shapes.medium,
                colors = primaryButtonColors(),
            ) {
                Text(stringResource(R.string.sms_close_emoji))
            }
            if (keyboard != null) {
                TextButton(
                    onClick = { dismissThen(onKeyboardRequested) },
                    enabled = enabled && interactive,
                    modifier = Modifier.heightIn(min = Space.touch),
                ) {
                    Icon(painterResource(R.drawable.ic_keyboard), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Space.small))
                    Text(stringResource(R.string.sms_emoji_open_keyboard), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun EmojiPickerGrid(columns: Int, modifier: Modifier, onPick: ((String) -> Unit)?) {
    val pickEmoji by rememberUpdatedState(onPick)
    val dark = LocalAppDarkTheme.current
    val theme = if (dark) {
        R.style.ThemeOverlay_PersianSms_EmojiPicker_Dark
    } else {
        R.style.ThemeOverlay_PersianSms_EmojiPicker_Light
    }
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        key(theme) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().padding(Space.tiny),
                factory = { context ->
                    val themedContext = ContextThemeWrapper(context, theme).apply {
                        applyOverrideConfiguration(Configuration().apply {
                            uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                        })
                    }
                    EmojiPickerView(themedContext).apply {
                        emojiGridColumns = columns
                        setOnEmojiPickedListener { pickEmoji?.invoke(it.emoji) }
                    }
                },
                update = { picker ->
                    if (picker.emojiGridColumns != columns) picker.emojiGridColumns = columns
                },
            )
        }
    }
}
