package org.persiansms.app.feature.sms

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.ActionSheet
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.Space
import org.persiansms.app.sms.SmsContact

@Composable
internal fun SmsMasthead(@StringRes title: Int, actions: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandLockup(Modifier.weight(1f))
            actions()
        }
        Text(
            stringResource(title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
    }
}

@Composable
internal fun SmsIconButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

internal data class SmsMenuItem(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @StringRes val description: Int? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun SmsNavigationSheet(destinations: List<SmsMenuItem>, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ActionSheet(R.string.sms_more_options, onDismiss) { enabled, select ->
        Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
            Column {
                destinations.forEachIndexed { index, destination ->
                    DestinationRow(destination.label, destination.description, destination.icon, enabled) {
                        select(destination.onClick)
                    }
                    if (index < destinations.lastIndex) {
                        HorizontalDivider(Modifier.padding(horizontal = Space.medium), color = colors.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SmsMenu(items: List<SmsMenuItem>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SmsIconButton(R.drawable.ic_more, R.string.sms_more_options, { expanded = true })
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(stringResource(item.label)) },
                    leadingIcon = { Icon(painterResource(item.icon), contentDescription = null) },
                    onClick = {
                        expanded = false
                        item.onClick()
                    },
                )
            }
        }
    }
}

@Composable
internal fun SmsAvatar(contact: SmsContact?, name: String = contact?.name.orEmpty(), size: Dp = 44.dp) {
    val photo = contact?.photo
    if (photo != null) {
        Image(
            photo.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(size).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Surface(
            modifier = Modifier.size(size),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                val initial = name.firstOrNull(Char::isLetter)
                if (initial == null) {
                    Icon(painterResource(R.drawable.ic_person), contentDescription = null)
                } else {
                    Text(initial.uppercase(), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun SmsIdentity(contact: SmsContact?, address: String, modifier: Modifier = Modifier, large: Boolean = false) {
    val name = contact?.name.orEmpty()
    val style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium
    val phone = name.isBlank() && address.isNotBlank()
    Text(
        name.ifBlank { address.ifBlank { stringResource(R.string.sms_unknown_sender) } },
        modifier = modifier,
        style = if (phone) style.copy(textDirection = TextDirection.Ltr) else style,
        textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
