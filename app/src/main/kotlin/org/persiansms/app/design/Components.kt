package org.persiansms.app.design

import android.text.BidiFormatter
import android.text.TextDirectionHeuristics
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import java.text.DecimalFormatSymbols
import org.persiansms.app.BuildConfig
import org.persiansms.app.R

internal val ExplicitDismissDialogProperties = DialogProperties(
    dismissOnBackPress = false,
    dismissOnClickOutside = false,
)

@Composable
internal fun AppSwitchIndicator(checked: Boolean, enabled: Boolean = true) {
    val accent = unreadBadgeColor()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = accent,
                checkedThumbColor = Color.White,
                checkedIconColor = accent,
            ),
            thumbContent = if (checked) {
                { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(SwitchDefaults.IconSize)) }
            } else null,
        )
    }
}

@Composable
internal fun BrandLockup(modifier: Modifier = Modifier, showVersion: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        BrandIcon()
        Column {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
            if (showVersion) {
                Text(
                    localizedAppVersion(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun BrandIcon(size: Dp = Space.extraLarge) {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(context, pixels) {
        requireNotNull(context.getDrawable(R.mipmap.ic_launcher)).toBitmap(pixels, pixels).asImageBitmap()
    }
    Image(bitmap, contentDescription = null, modifier = Modifier.size(size))
}

@Composable
internal fun localizedAppVersion(): String {
    val locale = LocalAppLocale.current
    return remember(locale) {
        val zeroDigit = DecimalFormatSymbols.getInstance(locale).zeroDigit
        val digits = BuildConfig.VERSION_NAME.map { if (it in '0'..'9') zeroDigit + (it - '0') else it }
        BidiFormatter.getInstance(locale).unicodeWrap(digits.joinToString(""), TextDirectionHeuristics.LTR)
    }
}

@Composable
internal fun PageHeading(title: String, description: String? = null, centered: Boolean = true) {
    Column(
        modifier = (if (centered) Modifier.widthIn(max = 360.dp) else Modifier).fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { heading() },
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )
        if (description != null) {
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            )
        }
    }
}

@Composable
internal fun DetailRow(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        if (icon == R.drawable.ic_launcher_art) {
            BrandIcon()
        } else {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Box(Modifier.size(Space.extraLarge), contentAlignment = Alignment.Center) {
                    AppIcon(icon)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AppIcon(@DrawableRes icon: Int) {
    Icon(painter = painterResource(icon), contentDescription = null)
}

@Composable
internal fun primaryButtonColors(): ButtonColors {
    val colors = MaterialTheme.colorScheme
    return ButtonDefaults.buttonColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer)
}
