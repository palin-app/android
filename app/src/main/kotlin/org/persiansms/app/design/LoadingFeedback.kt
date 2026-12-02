package org.persiansms.app.design

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
internal fun showLoadingFeedback(loading: Boolean): Boolean {
    var visible by remember(loading) { mutableStateOf(false) }
    if (loading) {
        LaunchedEffect(Unit) {
            delay(300)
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
) {
    val visible = showLoadingFeedback(loading)
    Box(modifier.fillMaxWidth().height(Space.tiny)) {
        if (visible) {
            val description = stringResource(label)
            LinearProgressIndicator(Modifier.matchParentSize().semantics { contentDescription = description })
        }
    }
}

@Composable
internal fun LoadingListPlaceholder() {
    if (!showLoadingFeedback(true)) return
    val colors = MaterialTheme.colorScheme
    val placeholder = if (LocalAppDarkTheme.current) colors.surfaceVariant else colors.surfaceContainerHighest
    val shape = MaterialTheme.shapes.medium
    val description = stringResource(R.string.app_loading)
    Column(
        Modifier.fillMaxWidth().semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        repeat(3) {
            Row(
                Modifier.fillMaxWidth().background(colors.surfaceContainerLow, shape).padding(Space.compact),
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(Space.extraLarge).background(placeholder, CircleShape))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    Box(Modifier.fillMaxWidth(0.42f).height(12.dp).background(placeholder, CircleShape))
                    Box(Modifier.fillMaxWidth(0.7f).height(Space.small).background(placeholder, CircleShape))
                }
            }
        }
    }
}
