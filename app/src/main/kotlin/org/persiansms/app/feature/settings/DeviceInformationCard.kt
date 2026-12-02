package org.persiansms.app.feature.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import org.persiansms.app.R
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon

@Composable
internal fun DeviceInformationCard() {
    val model = remember {
        val maker = Build.MANUFACTURER.orEmpty().trim().takeUnless { it.equals(Build.UNKNOWN, ignoreCase = true) }.orEmpty()
        val device = Build.MODEL.orEmpty().trim().takeUnless { it.equals(Build.UNKNOWN, ignoreCase = true) }.orEmpty()
        val modelIncludesMaker = maker.isNotEmpty() &&
            (device.equals(maker, ignoreCase = true) || device.startsWith("$maker ", ignoreCase = true))
        if (modelIncludesMaker) device else listOf(maker, device).filter(String::isNotBlank).joinToString(" ")
    }
    val colors = MaterialTheme.colorScheme
    AppPanel(color = colors.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().padding(Space.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            TonalIcon(R.drawable.ic_device)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.tiny),
            ) {
                Text(
                    stringResource(R.string.device_info_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (model.isNotBlank()) Text(
                    model,
                    style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                    textAlign = TextAlign.Center,
                )
            }
            Surface(
                shape = MaterialTheme.shapes.small,
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ) {
                Text(
                    stringResource(R.string.device_info_android, Build.VERSION.RELEASE),
                    modifier = Modifier.padding(horizontal = Space.compact, vertical = Space.tiny),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
