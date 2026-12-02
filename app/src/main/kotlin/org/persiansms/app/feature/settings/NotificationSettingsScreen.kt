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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import org.persiansms.app.AppAction
import org.persiansms.app.R
import org.persiansms.app.data.NotificationOption
import org.persiansms.app.data.NotificationSettings
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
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
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        AppPanel {
            Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.compact), verticalAlignment = Alignment.CenterVertically) {
                    TonalIcon(R.drawable.ic_bell)
                    Text(
                        stringResource(if (sms.notificationsEnabled) R.string.notification_enabled else R.string.notification_disabled),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (Build.VERSION.SDK_INT >= 33 && !sms.access.notifications) {
                    OutlinedButton(onClick = { onSmsAction(SmsAction.RequestPermission(SmsPermission.Notifications)) }) {
                        Text(stringResource(R.string.sms_notifications_permission))
                    }
                }
            }
            AppPanelDivider()
            DestinationRow(R.string.notification_system_settings, null, R.drawable.ic_settings) {
                onSmsAction(SmsAction.OpenNotificationSettings)
            }
        }
        AppPanel {
            NotificationToggle(R.string.notification_sound, options.sound) {
                onAction(AppAction.SetNotificationOption(NotificationOption.Sound, it))
            }
            AppPanelDivider()
            NotificationToggle(R.string.notification_vibration, options.vibration) {
                onAction(AppAction.SetNotificationOption(NotificationOption.Vibration, it))
            }
            AppPanelDivider()
            NotificationToggle(R.string.notification_previews, options.previews) {
                onAction(AppAction.SetNotificationOption(NotificationOption.Previews, it))
            }
        }
        AppPanel {
            DestinationRow(
                if (Build.VERSION.SDK_INT >= 26) R.string.notification_channel_settings else R.string.notification_lock_screen_settings,
                null, R.drawable.ic_lock,
            ) { onSmsAction(SmsAction.OpenNotificationChannel) }
            Text(
                stringResource(R.string.notification_channel_description),
                modifier = Modifier.padding(start = Space.medium, end = Space.medium, bottom = Space.medium),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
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
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = if (LocalAppDarkTheme.current) SwitchDefaults.colors()
            else SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF2C67E7)),
        )
    }
}
