package org.persiansms.app.design

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import org.persiansms.app.R

@Composable
internal fun PageToolbar(@StringRes title: Int, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.sms_back))
        }
        Text(
            stringResource(title), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

@Composable
internal fun SheetHeader(
    @StringRes title: Int,
    onClose: () -> Unit,
    onBack: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.compact),
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.sms_back))
            }
        }
        Text(
            stringResource(title), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        FilledTonalIconButton(onClick = onClose, enabled = enabled, modifier = Modifier.size(Space.touch)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.sms_scan_close))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActionSheet(
    @StringRes title: Int,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(enabled: Boolean, select: (() -> Unit) -> Unit) -> Unit,
) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun close(action: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        scope.launch {
            sheet.hide()
            onDismiss()
            action?.invoke()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        sheetMaxWidth = Space.contentWidth,
        shape = RoundedCornerShape(topStart = Space.large, topEnd = Space.large),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        sheetGesturesEnabled = !closing,
        dragHandle = null,
    ) {
        SheetHeader(title, onClose = { close() }, enabled = !closing)
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = Space.gutter, end = Space.gutter, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) { content(!closing) { close(it) } }
    }
}

@Composable
internal fun DestinationRow(
    @StringRes label: Int,
    @StringRes description: Int?,
    @DrawableRes icon: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled, color = colors.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Space.touch)
                .padding(horizontal = Space.medium, vertical = Space.compact),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TonalIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                if (description != null) {
                    Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Icon(painterResource(R.drawable.ic_arrow_forward), null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TonalIcon(@DrawableRes icon: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.size(Space.extraLarge),
        shape = MaterialTheme.shapes.small,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(painterResource(icon), null) }
    }
}
