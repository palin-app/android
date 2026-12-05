package org.persiansms.app.design

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.diagnostics.performance.PerfAnimation
import org.persiansms.app.diagnostics.performance.PerfSurface

@Composable
internal fun PageToolbar(@StringRes title: Int, modifier: Modifier = Modifier, onBack: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(bottom = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconButton(
            R.drawable.ic_back, R.string.sms_back, onBack,
            tonalContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        )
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
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            AppIconButton(
                R.drawable.ic_back, R.string.sms_back, onBack, enabled,
                tonalContainerColor = colors.surfaceContainer,
            )
        }
        Text(
            stringResource(title), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        AppIconButton(
            R.drawable.ic_close, R.string.sms_scan_close, onClose, enabled,
            tonalContainerColor = colors.secondaryContainer,
        )
    }
}

@Composable
internal fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PerfSurface("dropdown.visible", expanded)
    val colors = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.widthIn(min = 208.dp, max = 288.dp),
        offset = DpOffset(0.dp, Space.tiny),
        shape = MaterialTheme.shapes.large,
        containerColor = colors.surfaceContainer,
        tonalElevation = 0.dp,
        border = BorderStroke(Dp.Hairline, colors.outlineVariant),
        content = content,
    )
}

@Composable
internal fun ActionSheet(
    @StringRes title: Int,
    onDismiss: () -> Unit,
    maxWidth: Dp = Space.contentWidth,
    showDragHandle: Boolean = false,
    content: @Composable ColumnScope.(enabled: Boolean, select: (() -> Unit) -> Unit) -> Unit,
) {
    SlidingSheet(onDismiss, maxWidth = maxWidth, showDragHandle = showDragHandle) { enabled, select ->
        SheetHeader(title, onClose = { select {} }, enabled = enabled)
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = Space.medium, end = Space.medium, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) { content(enabled, select) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SlidingSheet(
    onDismiss: () -> Unit,
    maxWidth: Dp = Space.contentWidth,
    gesturesEnabled: Boolean = true,
    dismissOnOutside: Boolean = true,
    onBack: (() -> Unit)? = null,
    showDragHandle: Boolean = false,
    content: @Composable ColumnScope.(enabled: Boolean, dismissThen: (() -> Unit) -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    PerfSurface("sheet.visible")
    PerfAnimation("sheet.animation") { sheet.currentValue == sheet.targetValue }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    var closing by remember { mutableStateOf(false) }
    fun close(action: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            try {
                sheet.hide()
                dismiss()
                action()
            } finally {
                closing = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!closing && !sheet.isVisible) dismiss() },
        sheetState = sheet,
        sheetMaxWidth = maxWidth,
        shape = RoundedCornerShape(topStart = Space.large, topEnd = Space.large),
        containerColor = colors.surfaceContainerLow.copy(alpha = 0.98f),
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
        scrimColor = if (dark) Color.Black.copy(alpha = 0.64f) else BottomSheetDefaults.ScrimColor,
        sheetGesturesEnabled = gesturesEnabled && !closing,
        dragHandle = if (showDragHandle) ({ BottomSheetDefaults.DragHandle() }) else null,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = onBack == null && !closing,
            shouldDismissOnClickOutside = dismissOnOutside && !closing,
        ),
    ) {
        if (onBack != null) BackHandler { if (!closing) onBack() }
        content(!closing, ::close)
    }
}

@Composable
internal fun AppPanel(
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = color,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(content = content)
    }
}

@Composable
internal fun AppPanelDivider() {
    HorizontalDivider(Modifier.padding(horizontal = Space.medium), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SelectionToolbarSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier.glassSurface(shape, floatingBarTint()),
        shape = shape,
        color = Color.Transparent,
        contentColor = colors.onSurface,
        content = content,
    )
}

@Composable
internal fun DestinationRow(
    @StringRes label: Int,
    @StringRes description: Int?,
    @DrawableRes icon: Int?,
    enabled: Boolean = true,
    card: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = if (card) MaterialTheme.shapes.large else RectangleShape
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (card) colors.surfaceContainer else Color.Transparent,
        contentColor = colors.onSurface,
        border = if (card) BorderStroke(1.dp, colors.outlineVariant) else null,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Space.touch)
                .padding(horizontal = Space.medium, vertical = if (card) Space.compact else Space.small),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                if (card) TonalIcon(icon)
                else Icon(painterResource(icon), null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (card) Space.tiny else 0.dp),
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                if (description != null) {
                    Text(
                        stringResource(description),
                        style = if (card) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_arrow_forward), null,
                modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun TonalIcon(@DrawableRes icon: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.size(Space.extraLarge),
        shape = CircleShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(painterResource(icon), null) }
    }
}
