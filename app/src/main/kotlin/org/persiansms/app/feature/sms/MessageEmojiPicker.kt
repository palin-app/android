package org.persiansms.app.feature.sms

import android.content.res.Configuration
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField

@Composable
internal fun MessageEmojiPicker(onEmojiPicked: (String) -> Unit, onKeyboardRequested: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val searching = query.isNotBlank()
    val catalog by produceState<List<EmojiSearchEntry>?>(null, context, searching) {
        if (searching && value == null) {
            value = withContext(Dispatchers.IO) {
                try {
                    loadEmojiSearch(context.assets)
                } catch (_: IOException) {
                    emptyList()
                }
            }
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val shortWindow = LocalConfiguration.current.screenHeightDp < 480
    val gridHeight = when {
        keyboardVisible && shortWindow -> 52.dp
        keyboardVisible || shortWindow -> 116.dp
        else -> 232.dp
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(Space.small), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnicodeTextField(
                    query, { query = it.take(80) }, stringResource(R.string.sms_search_emoji),
                    modifier = Modifier.weight(1f), kind = InputKind.Search,
                    trailingIcon = if (query.isEmpty()) null else {
                        { SmsIconButton(R.drawable.ic_close, R.string.sms_emoji_clear_search, { query = "" }) }
                    },
                )
                if (keyboard != null) {
                    SmsIconButton(R.drawable.ic_keyboard, R.string.sms_emoji_open_keyboard, onKeyboardRequested)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().height(gridHeight)) {
                val columns = (maxWidth / Space.touch).toInt().coerceIn(1, 9)
                if (searching) {
                    key(query) {
                        val results by produceState<List<EmojiSearchEntry>?>(null, catalog) {
                            val entries = catalog ?: return@produceState
                            value = withContext(Dispatchers.Default) { entries.searchEmoji(query) }
                        }
                        EmojiSearchResults(results, columns, onEmojiPicked)
                    }
                } else {
                    EmojiPickerGrid(columns, onEmojiPicked)
                }
            }
        }
    }
}

@Composable
private fun EmojiSearchResults(results: List<EmojiSearchEntry>?, columns: Int, onPick: (String) -> Unit) {
    if (results.isNullOrEmpty()) {
        Box(Modifier.fillMaxWidth().height(Space.touch), contentAlignment = Alignment.Center) {
            Text(
                stringResource(if (results == null) R.string.app_loading else R.string.sms_emoji_no_results),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val persian = LocalAppLocale.current.language == "fa"
    LazyVerticalGrid(columns = GridCells.Fixed(columns)) {
        items(results, key = { it.emoji }) { entry ->
            Surface(
                onClick = { onPick(entry.emoji) },
                modifier = Modifier.size(Space.touch).semantics {
                    contentDescription = if (persian) entry.persian.ifBlank { entry.english } else entry.english
                },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Box(contentAlignment = Alignment.Center) { Text(entry.emoji, fontSize = 25.sp) }
            }
        }
    }
}

@Composable
private fun EmojiPickerGrid(columns: Int, onPick: (String) -> Unit) {
    val pickEmoji by rememberUpdatedState(onPick)
    val dark = LocalAppDarkTheme.current
    val theme = if (dark) R.style.ThemeOverlay_PersianSms_EmojiPicker_Dark else R.style.ThemeOverlay_PersianSms_EmojiPicker_Light
    key(theme) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                val themedContext = ContextThemeWrapper(context, theme).apply {
                    applyOverrideConfiguration(Configuration().apply {
                        uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                    })
                }
                EmojiPickerView(themedContext).apply {
                    emojiGridColumns = columns
                    setOnEmojiPickedListener { pickEmoji(it.emoji) }
                }
            },
            update = { picker ->
                if (picker.emojiGridColumns != columns) picker.emojiGridColumns = columns
            },
        )
    }
}
