package org.persiansms.app.feature.sms

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.ActionSheet
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.Space
import org.persiansms.app.design.SelectionToolbarSurface
import org.persiansms.app.design.TonalIcon

private enum class ThreadPanel { Menu, Category, Sim }

@Composable
internal fun ThreadOptionsButton(
    threadId: Long,
    current: State<SmsUiState>,
    searching: Boolean,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    var panel by rememberSaveable(threadId) { mutableStateOf<ThreadPanel?>(null) }
    val close = { panel = null }
    val ringtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val picked = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            val chosen = picked?.takeUnless(RingtoneManager::isDefault)
            onAction(SmsAction.SetThreadSound(threadId, chosen))
        }
    }

    SmsIconButton(R.drawable.ic_more, R.string.sms_thread_options, { panel = ThreadPanel.Menu })
    if (panel == null) return
    val state = current.value
    val profile = state.threadPreferences
    val inbox = state.inboxPreferences
    val category = inbox?.categories?.get(threadId)
    val muted = threadId in inbox?.muted.orEmpty()
    val pinned = threadId in inbox?.pinned.orEmpty()
    val soundTitle = stringResource(R.string.sms_thread_sound)
    when (panel) {
        ThreadPanel.Menu -> ActionSheet(R.string.sms_thread_options, close, maxWidth = 480.dp, showDragHandle = true) { enabled, dismissThen ->
            val sim = state.sims.firstOrNull { it.id == profile.sendingSim } ?: state.sims.singleOrNull()
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                ThreadActionTile(
                    if (searching) R.drawable.ic_close else R.drawable.ic_search,
                    if (searching) R.string.sms_close_search else R.string.sms_search,
                    enabled,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { dismissThen(onSearch) }
                ThreadActionTile(
                    R.drawable.ic_select, R.string.sms_thread_select_messages, enabled, Modifier.weight(1f).fillMaxHeight(),
                ) { dismissThen { onAction(SmsAction.StartThreadSelection) } }
            }
            DestinationRow(
                R.string.sms_thread_customization, R.string.sms_thread_style_summary, R.drawable.ic_thread_appearance,
                enabled = enabled && state.threadPreferencesReady, card = true,
            ) { dismissThen { onAction(SmsAction.OpenThreadCustomization) } }
            AppPanel(color = MaterialTheme.colorScheme.surfaceContainer) {
                ThreadOptionRow(
                    R.drawable.ic_bell,
                    R.string.sms_thread_sound,
                    stringResource(if (profile.sound == null) R.string.sms_thread_sound_default else R.string.sms_thread_sound_custom),
                    enabled,
                ) {
                    dismissThen {
                        val systemDefault = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, soundTitle)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, systemDefault)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, profile.sound ?: systemDefault)
                        try {
                            ringtone.launch(intent)
                        } catch (_: ActivityNotFoundException) {
                            onAction(SmsAction.ThreadSettingsUnavailable)
                        } catch (_: SecurityException) {
                            onAction(SmsAction.ThreadSettingsUnavailable)
                        }
                    }
                }
                AppPanelDivider()
                ThreadOptionRow(
                    R.drawable.ic_thread_category, R.string.sms_thread_category,
                    category ?: stringResource(R.string.sms_thread_category_none), enabled,
                ) { dismissThen { panel = ThreadPanel.Category } }
                AppPanelDivider()
                ThreadOptionRow(
                    R.drawable.ic_sim_card, R.string.sms_thread_sending_sim,
                    sim?.let { simLabel(it) } ?: stringResource(R.string.sms_thread_sim_auto),
                    enabled && (state.sims.isNotEmpty() || state.access.available && !state.access.sims),
                ) {
                    dismissThen {
                        if (state.access.available && !state.access.sims) {
                            onAction(SmsAction.RequestPermission(SmsPermission.Sim))
                        } else {
                            panel = ThreadPanel.Sim
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                ThreadActionTile(
                    if (muted) R.drawable.ic_mute else R.drawable.ic_bell, R.string.sms_thread_mute_toggle,
                    enabled, Modifier.weight(1f).fillMaxHeight(), checked = muted,
                ) { onAction(SmsAction.SetThreadMuted(!muted)) }
                ThreadActionTile(
                    R.drawable.ic_pin, R.string.sms_thread_pin_toggle,
                    enabled, Modifier.weight(1f).fillMaxHeight(), checked = pinned,
                ) { onAction(SmsAction.ToggleThreadPin) }
            }
        }
        ThreadPanel.Category -> ConversationFolderSheet(category, inbox?.folderNames.orEmpty(), close) {
            onAction(SmsAction.SetThreadCategory(it))
        }
        ThreadPanel.Sim -> AppAlertDialog(
            onDismissRequest = close,
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_thread_sending_sim)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    ThreadChoice(
                        stringResource(R.string.sms_thread_sim_auto),
                        state.sims.none { it.id == profile.sendingSim },
                    ) {
                        onAction(SmsAction.SetThreadSim(null))
                        close()
                    }
                    state.sims.forEach { sim ->
                        ThreadChoice(simLabel(sim), sim.id == profile.sendingSim) {
                            onAction(SmsAction.SetThreadSim(sim.id))
                            close()
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.sms_cancel_send)) } },
        )
        null -> Unit
    }
}

@Composable
private fun ThreadOptionRow(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    detail: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = colors.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.58f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.touch).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.medium, vertical = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TonalIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, color = if (enabled) colors.onSurface else tint)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = tint)
        }
        Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
    }
}

@Composable
private fun ThreadActionTile(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    enabled: Boolean,
    modifier: Modifier,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val interaction = if (checked == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    else Modifier.toggleable(checked, enabled = enabled, role = Role.Switch) { onClick() }
    Surface(
        modifier = modifier.clip(shape).then(interaction),
        shape = shape,
        color = if (checked == true) colors.primaryContainer else colors.surfaceContainer,
        contentColor = if (checked == true) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, if (checked == true) colors.outline else colors.outlineVariant),
    ) {
        Box {
            Column(
                Modifier.fillMaxWidth().heightIn(min = Space.touch).padding(Space.compact),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.tiny, Alignment.CenterVertically),
            ) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
            if (checked == true) {
                Icon(
                    painterResource(R.drawable.ic_check), contentDescription = null,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Space.small).size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ThreadChoice(label: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.touch).selectable(checked, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        RadioButton(checked, onClick = null)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

private data class ThreadSelectionControls(val count: Int, val running: Boolean, val canDelete: Boolean, val confirmDelete: Boolean)

@Composable
internal fun ThreadSelectionBar(current: State<SmsUiState>, thread: SmsRoute.Thread, onAction: (SmsAction) -> Unit) {
    val controls by remember(current, thread.spam) {
        derivedStateOf(structuralEqualityPolicy()) {
            val state = current.value
            ThreadSelectionControls(
                state.selectedMessageIds.size, state.threadActionRunning, !thread.spam && state.access.held, state.threadDeleteConfirm,
            )
        }
    }
    val count = controls.count
    SelectionToolbarSurface {
        Row(Modifier.fillMaxWidth().padding(end = Space.tiny), verticalAlignment = Alignment.CenterVertically) {
            SmsIconButton(R.drawable.ic_close, R.string.sms_inbox_clear_selection, { onAction(SmsAction.ExitThreadSelection) }, !controls.running)
            Text(
                if (count == 0) stringResource(R.string.sms_thread_select_messages)
                else pluralStringResource(R.plurals.sms_thread_selected_messages, count, localizedNumber(count)),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            SmsIconButton(
                if (thread.spam) R.drawable.ic_inbox else R.drawable.ic_spam,
                if (thread.spam) R.string.sms_restore_selected else R.string.sms_move_selected_to_spam,
                { onAction(SmsAction.ChangeMessageSpam(thread.id)) }, count > 0 && !controls.running,
            )
            if (controls.canDelete) {
                SmsIconButton(
                    R.drawable.ic_delete, R.string.sms_thread_delete_messages,
                    { onAction(SmsAction.RequestThreadDelete) }, count > 0 && !controls.running,
                )
            }
        }
    }
    if (controls.confirmDelete) {
        AppAlertDialog(
            onDismissRequest = { onAction(SmsAction.DismissThreadDelete) },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_thread_delete_messages)) },
            text = { Text(pluralStringResource(R.plurals.sms_thread_delete_confirm, count, localizedNumber(count))) },
            confirmButton = {
                TextButton(onClick = { onAction(SmsAction.ConfirmThreadDelete) }) {
                    Text(stringResource(R.string.sms_inbox_delete_confirm_button), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(SmsAction.DismissThreadDelete) }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
}
