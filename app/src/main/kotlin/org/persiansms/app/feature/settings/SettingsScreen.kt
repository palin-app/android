package org.persiansms.app.feature.settings

import android.os.Build
import android.text.BidiFormatter
import android.text.TextDirectionHeuristics
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import java.text.DecimalFormatSymbols
import org.persiansms.app.AppAction
import org.persiansms.app.BuildConfig
import org.persiansms.app.R
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.ThemeMode
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space

@Composable
internal fun SettingsScreen(
    settings: AppSettings,
    language: AppLanguage,
    onAction: (AppAction) -> Unit,
    onOpenNotifications: () -> Unit,
    smsSettings: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalAppLocale.current
    val version = remember(locale) {
        val zeroDigit = DecimalFormatSymbols.getInstance(locale).zeroDigit
        val digits = BuildConfig.VERSION_NAME.map { if (it in '0'..'9') zeroDigit + (it - '0') else it }
        BidiFormatter.getInstance(locale).unicodeWrap(digits.joinToString(""), TextDirectionHeuristics.LTR)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.gutter),
    ) {
        Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
            DestinationRow(
                R.string.notification_settings_title, R.string.notification_settings_summary, R.drawable.ic_bell,
                onClick = onOpenNotifications,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SectionTitle(stringResource(R.string.language_title))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceContainerLow,
            ) {
                Column(Modifier.selectableGroup()) {
                    AppLanguage.entries.forEach { option ->
                        val label = when (option) {
                            AppLanguage.Persian -> R.string.language_persian
                            AppLanguage.English -> R.string.language_english
                            AppLanguage.Device -> R.string.language_system
                        }
                        PreferenceOption(
                            label = label,
                            selected = language == option,
                            onClick = { onAction(AppAction.ChooseLanguage(option)) },
                        )
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SectionTitle(stringResource(R.string.settings_appearance))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceContainerLow,
            ) {
                Column {
                    Text(
                        stringResource(R.string.theme_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = Space.medium, top = Space.medium, bottom = Space.tiny),
                    )
                    Column(Modifier.selectableGroup()) {
                        ThemeMode.entries.forEach { theme ->
                            val label = when (theme) {
                                ThemeMode.System -> R.string.theme_system
                                ThemeMode.Light -> R.string.theme_light
                                ThemeMode.Dark -> R.string.theme_dark
                                ThemeMode.Amoled -> R.string.theme_amoled
                            }
                            PreferenceOption(
                                label = label,
                                selected = settings.theme == theme,
                                onClick = { onAction(AppAction.ChooseTheme(theme)) },
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(color = colors.outlineVariant)
                        DynamicColorOption(settings) { onAction(AppAction.UseDynamicColor(it)) }
                    }
                }
            }
        }
        smsSettings()
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SectionTitle(stringResource(R.string.about_title))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.medium),
            ) {
                BrandLockup(Modifier.weight(1f))
                Text(
                    stringResource(R.string.about_version, version),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun PreferenceOption(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = Space.touch)
            .selectable(selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = Space.medium, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DynamicColorOption(settings: AppSettings, onChange: (Boolean) -> Unit) {
    val enabled = settings.theme != ThemeMode.Amoled
    val checked = enabled && settings.dynamicColor
    val description = if (enabled) R.string.dynamic_description else R.string.dynamic_amoled_description
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(Space.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.dynamic_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
