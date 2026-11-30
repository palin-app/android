package org.persiansms.app.feature.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import org.persiansms.app.AppAction
import org.persiansms.app.R
import org.persiansms.app.data.NotificationOption
import org.persiansms.app.data.NotificationSettings
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsPermission
import org.persiansms.app.feature.sms.SmsUiState

@Composable
internal fun NotificationSettingsScreen(
    options: NotificationSettings,
    sms: SmsUiState,
    onAction: (AppAction) -> Unit,
    onSmsAction: (SmsAction) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        PageHeading(stringResource(R.string.notification_settings_title))
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(stringResource(R.string.sms_notifications_access_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(if (sms.notificationsEnabled) R.string.notification_enabled else R.string.notification_disabled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (Build.VERSION.SDK_INT >= 33 && !sms.access.notifications) {
                    OutlinedButton(onClick = { onSmsAction(SmsAction.RequestPermission(SmsPermission.Notifications)) }) {
                        Text(stringResource(R.string.sms_notifications_permission))
                    }
                }
                TextButton(onClick = { onSmsAction(SmsAction.OpenNotificationSettings) }) {
                    Text(stringResource(R.string.notification_system_settings))
                }
            }
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column {
                NotificationToggle(R.string.notification_sound, options.sound) {
                    onAction(AppAction.SetNotificationOption(NotificationOption.Sound, it))
                }
                HorizontalDivider()
                NotificationToggle(R.string.notification_vibration, options.vibration) {
                    onAction(AppAction.SetNotificationOption(NotificationOption.Vibration, it))
                }
                HorizontalDivider()
                NotificationToggle(R.string.notification_previews, options.previews) {
                    onAction(AppAction.SetNotificationOption(NotificationOption.Previews, it))
                }
                HorizontalDivider()
                NotificationToggle(R.string.notification_lock_screen_previews, options.previews && options.lockScreenPreviews, options.previews) {
                    onAction(AppAction.SetNotificationOption(NotificationOption.LockScreenPreviews, it))
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 26) {
            Text(
                stringResource(R.string.notification_channel_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { onSmsAction(SmsAction.OpenNotificationChannel) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
            ) {
                Text(stringResource(R.string.notification_channel_settings))
            }
        }
    }
}

@Composable
private fun NotificationToggle(@StringRes label: Int, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.touch)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = Space.medium, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
