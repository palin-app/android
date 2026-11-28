package org.persiansms.app.feature.protection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.persiansms.app.R
import org.persiansms.app.design.DetailRow
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space

@Composable
internal fun ProtectionScreen(filteringActive: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Space.gutter)) {
        PageHeading(
            stringResource(R.string.protection_title),
            stringResource(R.string.protection_subtitle),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLow,
        ) {
            DetailRow(
                icon = R.drawable.ic_shield,
                title = stringResource(
                    if (filteringActive) R.string.protection_status_active else R.string.protection_status,
                ),
                description = stringResource(
                    if (filteringActive) R.string.protection_status_active_description else R.string.protection_status_description,
                ),
                modifier = Modifier.padding(Space.medium),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            DetailRow(
                icon = R.drawable.ic_filter,
                title = stringResource(R.string.protection_rules),
                description = stringResource(R.string.protection_rules_description),
            )
            HorizontalDivider(color = colors.outlineVariant)
            DetailRow(
                icon = R.drawable.ic_people,
                title = stringResource(R.string.protection_senders),
                description = stringResource(R.string.protection_senders_description),
            )
        }
    }
}
