package org.persiansms.app.feature.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.persiansms.app.R
import org.persiansms.app.design.MessageEmptyState
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space

@Composable
internal fun InboxScreen() {
    Column(verticalArrangement = Arrangement.spacedBy(Space.gutter)) {
        PageHeading(stringResource(R.string.inbox_title), stringResource(R.string.inbox_subtitle))
        MessageEmptyState(
            icon = R.drawable.ic_inbox,
            title = stringResource(R.string.inbox_empty_title),
            description = stringResource(R.string.inbox_empty_body),
        )
    }
}
