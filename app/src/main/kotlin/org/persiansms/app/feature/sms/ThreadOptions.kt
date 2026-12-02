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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import java.text.NumberFormat
import org.persiansms.app.R
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.data.ThreadPreferences
import org.persiansms.app.data.messageTextScaleRange
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField

private enum class ThreadPanel { Menu, Category, Appearance, Sim }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThreadOptionsButton(
    threadId: Long,
    state: SmsUiState,
    defaultScale: Float,
    searching: Boolean,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    var panel by rememberSaveable(threadId) { mutableStateOf<ThreadPanel?>(null) }
    val close = { panel = null }
    val profile = state.threadPreferences
    val inbox = state.inboxPreferences
    val category = inbox?.categories?.get(threadId)
    val muted = threadId in inbox?.muted.orEmpty()
    val pinned = threadId in inbox?.pinned.orEmpty()
    val soundTitle = stringResource(R.string.sms_thread_sound)
    val ringtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val picked = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            val chosen = picked?.takeUnless(RingtoneManager::isDefault)
            onAction(SmsAction.SetThreadSound(threadId, chosen))
        }
    }

    SmsIconButton(R.drawable.ic_thread_more, R.string.sms_thread_options, { panel = ThreadPanel.Menu })
    when (panel) {
        ThreadPanel.Menu -> ModalBottomSheet(
            onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            sheetMaxWidth = 480.dp,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)
                    .padding(bottom = Space.large),
                verticalArrangement = Arrangement.spacedBy(Space.medium),
            ) {
                Text(
                    stringResource(R.string.sms_thread_options),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column {
                        ThreadOptionRow(R.drawable.ic_search, if (searching) R.string.sms_close_search else R.string.sms_search) {
                            close()
                            onSearch()
                        }
                        ThreadOptionRow(
                            R.drawable.ic_bell,
                            R.string.sms_thread_sound,
                            stringResource(if (profile.sound == null) R.string.sms_thread_sound_default else R.string.sms_thread_sound_custom),
                        ) {
                            close()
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
                        ThreadOptionRow(
                            R.drawable.ic_thread_category, R.string.sms_thread_category,
                            category ?: stringResource(R.string.sms_thread_category_none),
                        ) { panel = ThreadPanel.Category }
                        ThreadOptionRow(
                            R.drawable.ic_thread_appearance, R.string.sms_thread_customization,
                            stringResource(profile.appearance.label()),
                        ) { panel = ThreadPanel.Appearance }
                        HorizontalDivider()
                        ThreadOptionRow(R.drawable.ic_select, R.string.sms_thread_select_messages) {
                            close()
                            onAction(SmsAction.StartThreadSelection)
                        }
                    }
                }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.tiny),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.tiny),
                    ) {
                        val sim = state.sims.firstOrNull { it.id == profile.sendingSim } ?: state.sims.singleOrNull()
                        TextButton(
                            onClick = {
                                if (state.access.available && !state.access.sims) {
                                    close()
                                    onAction(SmsAction.RequestPermission(SmsPermission.Sim))
                                } else panel = ThreadPanel.Sim
                            },
                            enabled = state.sims.isNotEmpty() || state.access.available && !state.access.sims,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(painterResource(R.drawable.ic_sim_card), contentDescription = null)
                            Text(
                                if (sim == null) stringResource(R.string.sms_thread_sim_auto) else simLabel(sim),
                                modifier = Modifier.padding(start = Space.small),
                            )
                        }
                        ThreadToggle(
                            muted,
                            if (muted) R.drawable.ic_mute else R.drawable.ic_bell,
                            if (muted) R.string.sms_unmute_thread else R.string.sms_mute_thread,
                        ) { onAction(SmsAction.SetThreadMuted(!muted)) }
                        ThreadToggle(
                            pinned, R.drawable.ic_pin,
                            if (pinned) R.string.sms_inbox_unpin else R.string.sms_inbox_pin,
                        ) { onAction(SmsAction.ToggleThreadPin) }
                    }
                }
            }
        }
        ThreadPanel.Category -> CategoryDialog(category, inbox?.categories.orEmpty().values.distinct(), close) {
            onAction(SmsAction.SetThreadCategory(it))
            close()
        }
        ThreadPanel.Appearance -> AppearanceDialog(profile, defaultScale, close) { appearance, scale ->
            onAction(SmsAction.SetThreadAppearance(appearance, scale))
            close()
        }
        ThreadPanel.Sim -> AlertDialog(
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
    detail: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.touch).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.medium, vertical = Space.compact),
        horizontalArrangement = Arrangement.spacedBy(Space.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ThreadToggle(checked: Boolean, @DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = colors.onSecondaryContainer,
            checkedContainerColor = colors.primary,
            checkedContentColor = colors.onPrimary,
        ),
    ) { Icon(painterResource(icon), stringResource(label)) }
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

@Composable
private fun CategoryDialog(selected: String?, categories: List<String>, close: () -> Unit, save: (String?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val locale = LocalAppLocale.current
    val ordered = remember(categories, locale) { categories.sortedWith(java.text.Collator.getInstance(locale)) }
    AlertDialog(
        onDismissRequest = close,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_thread_category)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Column(Modifier.selectableGroup()) {
                    ThreadChoice(stringResource(R.string.sms_thread_category_none), selected == null) { save(null) }
                    ordered.forEach { ThreadChoice(it, it == selected) { save(it) } }
                }
                UnicodeTextField(
                    value = name, onValueChange = { if (it.length <= 40) name = it },
                    label = stringResource(R.string.sms_thread_category_new), modifier = Modifier.fillMaxWidth(), kind = InputKind.Search,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { save(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.sms_thread_apply)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.sms_cancel_send)) } },
    )
}

@Composable
private fun AppearanceDialog(
    profile: ThreadPreferences,
    defaultScale: Float,
    close: () -> Unit,
    save: (ThreadAppearance, Float?) -> Unit,
) {
    var appearance by rememberSaveable { mutableStateOf(profile.appearance) }
    var scale by rememberSaveable { mutableFloatStateOf(profile.textScale ?: defaultScale) }
    var usesDefault by rememberSaveable { mutableStateOf(profile.textScale == null) }
    val locale = LocalAppLocale.current
    val percentage = remember(locale) { NumberFormat.getPercentInstance(locale) }
    AlertDialog(
        onDismissRequest = close,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_thread_customization)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Column(Modifier.selectableGroup()) {
                    ThreadAppearance.entries.forEach { style ->
                        ThreadChoice(stringResource(style.label()), appearance == style) { appearance = style }
                    }
                }
                HorizontalDivider()
                val scaleLabel = stringResource(R.string.sms_thread_text_scale, percentage.format(scale))
                Text(scaleLabel, style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = scale,
                    onValueChange = {
                        scale = it
                        usesDefault = false
                    },
                    valueRange = messageTextScaleRange,
                    modifier = Modifier.semantics { contentDescription = scaleLabel },
                )
                TextButton(onClick = {
                    scale = defaultScale
                    usesDefault = true
                }) {
                    Text(stringResource(R.string.sms_thread_reset_text))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save(appearance, scale.takeUnless { usesDefault }) }) {
                Text(stringResource(R.string.sms_thread_apply))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.sms_cancel_send)) } },
    )
}

@StringRes
private fun ThreadAppearance.label(): Int = when (this) {
    ThreadAppearance.Default -> R.string.sms_thread_appearance_default
    ThreadAppearance.Calm -> R.string.sms_thread_appearance_calm
    ThreadAppearance.Contrast -> R.string.sms_thread_appearance_contrast
}

@Composable
internal fun ThreadSelectionBar(state: SmsUiState, thread: SmsRoute.Thread, onAction: (SmsAction) -> Unit) {
    val count = state.selectedMessageIds.size
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(end = Space.tiny), verticalAlignment = Alignment.CenterVertically) {
            SmsIconButton(R.drawable.ic_close, R.string.sms_inbox_clear_selection, { onAction(SmsAction.ExitThreadSelection) }, !state.threadActionRunning)
            Text(
                if (count == 0) stringResource(R.string.sms_thread_select_messages)
                else pluralStringResource(R.plurals.sms_thread_selected_messages, count, localizedNumber(count)),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            SmsIconButton(
                if (thread.spam) R.drawable.ic_inbox else R.drawable.ic_spam,
                if (thread.spam) R.string.sms_restore_selected else R.string.sms_move_selected_to_spam,
                { onAction(SmsAction.ChangeMessageSpam(thread.id)) }, count > 0 && !state.threadActionRunning,
            )
            if (!thread.spam && state.access.held) {
                SmsIconButton(
                    R.drawable.ic_delete, R.string.sms_thread_delete_messages,
                    { onAction(SmsAction.RequestThreadDelete) }, count > 0 && !state.threadActionRunning,
                )
            }
        }
    }
    if (state.threadDeleteConfirm) {
        AlertDialog(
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
