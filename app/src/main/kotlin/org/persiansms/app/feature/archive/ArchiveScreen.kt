package org.persiansms.app.feature.archive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.persiansms.app.R
import org.persiansms.app.design.MessageEmptyState
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space

@Composable
internal fun ArchiveScreen() {
    Column(verticalArrangement = Arrangement.spacedBy(Space.gutter)) {
        PageHeading(stringResource(R.string.archive_title), stringResource(R.string.archive_subtitle))
        MessageEmptyState(
            icon = R.drawable.ic_archive,
            title = stringResource(R.string.archive_empty_title),
            description = stringResource(R.string.archive_empty_body),
        )
    }
}
