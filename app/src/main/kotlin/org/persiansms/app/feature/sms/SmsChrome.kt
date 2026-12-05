package org.persiansms.app.feature.sms

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.diagnostics.performance.perfUi
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.sms.SmsContact

@Composable
internal fun SmsIconButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    AppIconButton(icon, label, onClick, enabled)
}

@Composable
internal fun SmsSelectionMark(checked: Boolean, enabled: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val opacity = if (enabled) 1f else 0.38f
    Surface(
        modifier = modifier.size(22.dp),
        shape = CircleShape,
        color = if (checked) colors.primary.copy(alpha = opacity) else Color.Transparent,
        contentColor = colors.onPrimary,
        border = if (checked) null else BorderStroke(1.dp, colors.outline.copy(alpha = opacity)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (checked) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(14.dp))
        }
    }
}

internal data class SmsMenuItem(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val onClick: () -> Unit,
)

@Composable
internal fun SmsMenu(items: List<SmsMenuItem>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SmsIconButton(R.drawable.ic_more, R.string.sms_more_options, { expanded = true })
        AppDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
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
            remember(photo) { photo.asImageBitmap() },
            contentDescription = null,
            modifier = Modifier.perfUi("avatar_photo").size(size).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    } else {
        val colors = MaterialTheme.colorScheme
        val dark = LocalAppDarkTheme.current
        val fill = if (dark) colors.secondaryContainer else colors.surfaceContainerHigh
        Box(
            Modifier.perfUi("avatar_placeholder").size(size).background(fill, CircleShape).clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val initial = remember(name) { name.firstOrNull(Char::isLetter)?.uppercase() }
            if (initial == null) {
                Icon(
                    painterResource(R.drawable.ic_person),
                    contentDescription = null,
                    tint = if (dark) colors.onSecondaryContainer else Color(0xFFAFAFB0),
                )
            } else {
                Text(initial, style = MaterialTheme.typography.titleMedium, color = colors.onSecondaryContainer, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun SmsIdentity(
    contact: SmsContact?,
    address: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = Color.Unspecified,
    phoneStyle: TextStyle? = null,
) {
    val name = contact?.name.orEmpty()
    val phone = name.isBlank() && address.isNotBlank()
    Text(
        name.ifBlank { address.ifBlank { stringResource(R.string.sms_unknown_sender) } },
        modifier = modifier,
        color = color,
        style = if (phone) phoneStyle ?: remember(style) { style.copy(textDirection = TextDirection.Ltr) } else style,
        textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
