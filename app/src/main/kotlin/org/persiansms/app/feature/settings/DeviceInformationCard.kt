package org.persiansms.app.feature.settings

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import org.persiansms.app.R
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.localizedNumber

@Composable
internal fun DeviceInformationCard(sms: SmsUiState) {
    val context = LocalContext.current
    val hasTelephony = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) }
    val model = remember {
        val maker = Build.MANUFACTURER.orEmpty().trim()
        val device = Build.MODEL.orEmpty().trim()
        val modelIncludesMaker = maker.isNotEmpty() &&
            (device.equals(maker, ignoreCase = true) || device.startsWith("$maker ", ignoreCase = true))
        if (modelIncludesMaker) device else listOf(maker, device).filter(String::isNotBlank).joinToString(" ")
    }
    val colors = MaterialTheme.colorScheme
    AppPanel(color = colors.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().padding(Space.medium),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TonalIcon(R.drawable.ic_device)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(stringResource(R.string.device_info_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (model.isNotBlank()) Text(model, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(stringResource(R.string.device_info_android, Build.VERSION.RELEASE), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        AppPanelDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            if (sms.access.sims && sms.sims.isNotEmpty()) {
                for (sim in sms.sims) {
                    val slot = localizedNumber(sim.slot + 1)
                    val carrier = sim.carrierName ?: stringResource(R.string.device_info_unknown_carrier)
                    Text(
                        stringResource(if (sim.embedded) R.string.device_info_esim_carrier else R.string.sms_sim_slot_carrier, slot, carrier),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                Text(
                    stringResource(when {
                        !hasTelephony -> R.string.device_info_no_sim
                        !sms.access.sims -> R.string.device_info_sim_unavailable
                        !sms.simsLoaded -> R.string.device_info_sim_loading
                        else -> R.string.device_info_no_sim
                    }),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
