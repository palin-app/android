package org.persiansms.app.feature.sms

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.Collator
import org.persiansms.app.R
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.text.PersianSearch

@Composable
internal fun ConversationFolderSheet(
    selected: String?,
    folders: List<String>,
    close: () -> Unit,
    save: (String?) -> Unit,
) {
    val locale = LocalAppLocale.current
    val ordered = remember(folders, locale) { folders.sortedWith(Collator.getInstance(locale)) }
    val focus = LocalFocusManager.current
    var creating by rememberSaveable { mutableStateOf(false) }
    val back = {
        focus.clearFocus()
        creating = false
    }
    SlidingSheet(
        close, maxWidth = 480.dp, showDragHandle = true,
        onBack = if (creating) back else null,
    ) { enabled, dismissThen ->
        SheetHeader(
            if (creating) R.string.sms_inbox_new_folder else R.string.sms_thread_category,
            onClose = { dismissThen {} }, onBack = if (creating) back else null, enabled = enabled,
        )
        if (creating) {
            FolderNameForm(null, folders, enabled) { name -> dismissThen { save(name) } }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth().selectableGroup(),
                contentPadding = PaddingValues(horizontal = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                item("no-folder") {
                    FolderChoice(
                        stringResource(R.string.sms_thread_category_none), R.drawable.ic_inbox, selected == null, enabled,
                    ) { dismissThen { save(null) } }
                }
                items(ordered, key = { folder -> "folder:$folder" }) { folder ->
                    FolderChoice(folder, R.drawable.ic_thread_category, selected == folder, enabled) {
                        dismissThen { save(folder) }
                    }
                }
            }
            Button(
                onClick = { creating = true }, enabled = enabled, colors = primaryButtonColors(),
                modifier = Modifier.fillMaxWidth().padding(Space.medium).heightIn(min = Space.touch),
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.sms_inbox_new_folder), Modifier.padding(start = Space.small))
            }
        }
    }
}

@Composable
internal fun InboxFolderNameSheet(original: String?, folders: List<String>, close: () -> Unit, save: (String) -> Unit) {
    SlidingSheet(close, maxWidth = 480.dp, showDragHandle = true) { enabled, dismissThen ->
        SheetHeader(
            if (original == null) R.string.sms_inbox_new_folder else R.string.sms_inbox_rename_folder,
            onClose = { dismissThen {} }, enabled = enabled,
        )
        FolderNameForm(original, folders, enabled) { name -> dismissThen { save(name) } }
    }
}

@Composable
private fun ColumnScope.FolderNameForm(original: String?, folders: List<String>, enabled: Boolean, save: (String) -> Unit) {
    var name by rememberSaveable(original) { mutableStateOf(original.orEmpty()) }
    val trimmed = name.trim()
    val normalized = PersianSearch.normalize(trimmed)
    val duplicate = normalized.isNotBlank() && folders.any { it != original && PersianSearch.normalize(it) == normalized }
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Column(
        Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        UnicodeTextField(
            value = name, onValueChange = { if (it.length <= 40) name = it },
            label = stringResource(R.string.sms_thread_category_new),
            modifier = Modifier.fillMaxWidth(), kind = InputKind.Name, maxLines = 1,
            enabled = enabled, autoFocus = true,
        )
        if (duplicate) {
            Text(
                stringResource(R.string.sms_inbox_folder_duplicate),
                color = colors.error, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    Button(
        onClick = {
            focus.clearFocus()
            save(trimmed)
        },
        enabled = enabled && normalized.isNotBlank() && !duplicate && trimmed != original,
        colors = primaryButtonColors(),
        modifier = Modifier.fillMaxWidth().padding(Space.medium).heightIn(min = Space.touch),
    ) {
        Text(stringResource(if (original == null) R.string.sms_inbox_create_folder else R.string.sms_thread_apply))
    }
}

@Composable
private fun FolderChoice(label: String, @DrawableRes icon: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) colors.tertiaryContainer else colors.surfaceContainer,
        contentColor = if (selected) colors.onTertiaryContainer else colors.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = Space.touch).padding(horizontal = Space.medium, vertical = Space.small),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}
