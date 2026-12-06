package org.persiansms.app.feature.sms

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.persiansms.app.R
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.Space
import org.persiansms.app.sms.SmsAccess

@Composable
internal fun SmsAccessPanel(access: SmsAccess, onAction: (SmsAction) -> Unit) {
    val description = when {
        !access.roleReady -> R.string.sms_role_pending
        !access.available -> R.string.sms_role_unavailable
        !access.held -> R.string.sms_role_description
        else -> R.string.sms_role_active
    }
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(Space.medium)) {
            Text(stringResource(description), style = MaterialTheme.typography.bodyMedium)
            when {
                access.roleReady && access.available && !access.held -> {
                    TextButton(onClick = { onAction(SmsAction.RequestRole) }) {
                        Text(stringResource(R.string.sms_role_request))
                    }
                }
                access.roleReady && access.held && access.missingSmsPermissions().isNotEmpty() -> {
                    Text(
                        stringResource(R.string.sms_permissions_description),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Messages)) }) {
                        Text(stringResource(R.string.sms_permissions_request))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SmsPermissionSettings(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val access = state.access
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SmsAccessPanel(state.access, onAction)
        AppPanel {
            PermissionSetting(
                R.string.tab_contacts, R.string.sms_contacts_access_description,
                R.string.sms_contacts_permission, access.contacts,
            ) { onAction(SmsAction.RequestPermission(SmsPermission.Contacts)) }
            if (access.available) {
                AppPanelDivider()
                PermissionSetting(
                    R.string.sms_sim_access_title, R.string.sms_sim_access_description,
                    R.string.sms_sim_access_request, access.sims,
                ) { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }
            }
        }
        TextButton(onClick = { onAction(SmsAction.OpenPermissionSettings) }) {
            Text(stringResource(R.string.sms_permission_settings))
        }
    }
}

@Composable
private fun PermissionSetting(
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes requestLabel: Int,
    granted: Boolean,
    onRequest: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.tiny),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (granted) {
            Text(
                stringResource(R.string.sms_permission_granted),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            TextButton(onClick = onRequest) { Text(stringResource(requestLabel)) }
        }
    }
}
