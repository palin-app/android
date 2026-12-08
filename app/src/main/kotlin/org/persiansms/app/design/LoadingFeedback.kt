package org.persiansms.app.design

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.persiansms.app.R

@Composable
internal fun showLoadingFeedback(loading: Boolean, delayMillis: Long = 300): Boolean {
    var visible by remember(loading, delayMillis) { mutableStateOf(false) }
    if (loading) {
        LaunchedEffect(delayMillis) {
            delay(delayMillis)
            visible = true
        }
    }
    return visible
}

@Composable
internal fun InlineLoadingProgress(
    loading: Boolean,
    modifier: Modifier = Modifier,
    @StringRes label: Int = R.string.app_loading,
    delayMillis: Long = 300,
) {
    val visible = showLoadingFeedback(loading, delayMillis)
    Box(modifier.fillMaxWidth().height(Space.tiny)) {
        if (visible) {
            val description = stringResource(label)
            LinearProgressIndicator(Modifier.matchParentSize().semantics { contentDescription = description })
        }
    }
}

@Composable
internal fun LoadingListPlaceholder(inSelectionPanel: Boolean = false) {
    if (!showLoadingFeedback(true)) return
    val colors = MaterialTheme.colorScheme
    val placeholder = if (LocalAppDarkTheme.current) colors.surfaceVariant else colors.surfaceContainerHighest
    val panel = if (inSelectionPanel) Modifier
    else Modifier.background(colors.surfaceContainerLow, MaterialTheme.shapes.large)
    val description = stringResource(R.string.app_loading)
    Column(
        Modifier.fillMaxWidth().then(panel).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
    ) {
        repeat(3) { index ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (inSelectionPanel) 60.dp else 72.dp)
                    .padding(horizontal = Space.medium, vertical = Space.small),
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(if (inSelectionPanel) Space.large else Space.extraLarge).background(placeholder, CircleShape))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    Box(Modifier.fillMaxWidth(0.42f).height(12.dp).background(placeholder, CircleShape))
                    Box(Modifier.fillMaxWidth(0.7f).height(Space.small).background(placeholder, CircleShape))
                }
                if (inSelectionPanel) Box(Modifier.size(22.dp).background(placeholder, CircleShape))
            }
            if (index < 2) {
                HorizontalDivider(
                    Modifier.padding(start = if (inSelectionPanel) 56.dp else 68.dp, end = Space.medium),
                    color = colors.outlineVariant.copy(alpha = 0.6f),
                )
            }
        }
    }
}
