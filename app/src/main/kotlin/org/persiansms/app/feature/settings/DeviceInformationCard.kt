package org.persiansms.app.feature.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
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
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TonalIcon(R.drawable.ic_device)
                Text(
                    stringResource(R.string.device_info_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val modelLabel: @Composable (Modifier) -> Unit = { modifier ->
                    if (model.isNotBlank()) Text(
                        model,
                        modifier = modifier,
                        style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                    )
                }
                val version: @Composable () -> Unit = {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                    ) {
                        Text(
                            stringResource(R.string.device_info_android, Build.VERSION.RELEASE),
                            modifier = Modifier.padding(horizontal = Space.compact, vertical = Space.small),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                if (model.isNotBlank() && maxWidth >= 248.dp * LocalDensity.current.fontScale) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        modelLabel(Modifier.weight(1f))
                        version()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        modelLabel(Modifier)
                        version()
                    }
                }
            }
        }
    }
}
