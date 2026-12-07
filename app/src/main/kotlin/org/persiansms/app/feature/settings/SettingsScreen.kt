package org.persiansms.app.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.AppAction
import org.persiansms.app.R
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.CalendarMode
import org.persiansms.app.data.ThemeMode
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.design.appColorScheme
import org.persiansms.app.design.localizedAppVersion
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.sms.SmsAccess
import org.persiansms.app.sms.classification.PalayRoutingClassifier
import org.persiansms.app.sms.classification.PalayModel

internal enum class SettingsPage(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Appearance(R.string.settings_appearance, R.drawable.ic_thread_appearance),
    ConversationAppearance(R.string.settings_conversation_appearance, R.drawable.ic_chat_tab),
    Language(R.string.language_title, R.drawable.ic_language),
    Calendar(R.string.calendar_title, R.drawable.ic_calendar),
    Notifications(R.string.notification_settings_title, R.drawable.ic_bell),
    Backup(R.string.sms_backup_title, R.drawable.ic_copy),
    SpamSenders(R.string.sms_spam_senders_title, R.drawable.ic_spam),
    Access(R.string.sms_access_title, R.drawable.ic_lock),
    About(R.string.about_title, R.drawable.ic_settings),
    Diagnostics(R.string.diagnostics_title, R.drawable.ic_flag),
}

@Composable
internal fun SettingsScreen(
    settings: AppSettings,
    language: AppLanguage,
    access: SmsAccess,
    notificationsEnabled: Boolean,
    spamCount: Int,
    modifier: Modifier = Modifier,
    onOpen: (SettingsPage) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accessStatus = when {
        !access.available || !access.roleReady -> R.string.settings_sms_status_unavailable
        !access.held -> R.string.settings_sms_status_inactive
        !access.canSend -> R.string.settings_sms_status_incomplete
        else -> R.string.settings_sms_status_ready
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Space.small, vertical = Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.gutter),
    ) {
        item("device", "device") { DeviceInformationCard() }
        item("access", "access") {
            Surface(
                onClick = { onOpen(SettingsPage.Access) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Row(
                    Modifier.heightIn(min = Space.touch).padding(Space.medium),
                    horizontalArrangement = Arrangement.spacedBy(Space.compact),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TonalIcon(R.drawable.ic_lock)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                        Text(stringResource(R.string.settings_sms_status_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(accessStatus),
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        )
                    }
                    SettingsArrow()
                }
            }
        }
        item("personalization", "settings-section") {
            SettingsSection(R.string.settings_personalization) {
                SettingsRow(SettingsPage.Appearance.title, SettingsPage.Appearance.icon, stringResource(settings.theme.label())) {
                    onOpen(SettingsPage.Appearance)
                }
                AppPanelDivider()
                SettingsRow(
                    SettingsPage.ConversationAppearance.title, SettingsPage.ConversationAppearance.icon,
                    stringResource(R.string.settings_conversation_appearance_summary),
                ) { onOpen(SettingsPage.ConversationAppearance) }
                AppPanelDivider()
                SettingsRow(SettingsPage.Language.title, SettingsPage.Language.icon, stringResource(language.label())) {
                    onOpen(SettingsPage.Language)
                }
                AppPanelDivider()
                SettingsRow(SettingsPage.Calendar.title, SettingsPage.Calendar.icon, stringResource(settings.calendar.label())) {
                    onOpen(SettingsPage.Calendar)
                }
                AppPanelDivider()
                SettingsRow(
                    SettingsPage.Notifications.title, SettingsPage.Notifications.icon,
                    stringResource(if (notificationsEnabled) R.string.notification_enabled else R.string.notification_disabled),
                ) { onOpen(SettingsPage.Notifications) }
            }
        }
        item("data", "settings-section") {
            SettingsSection(R.string.settings_data_and_messages) {
                SettingsRow(SettingsPage.Backup.title, SettingsPage.Backup.icon, stringResource(R.string.settings_backup_summary)) {
                    onOpen(SettingsPage.Backup)
                }
                AppPanelDivider()
                SettingsRow(
                    SettingsPage.SpamSenders.title, SettingsPage.SpamSenders.icon,
                    stringResource(R.string.settings_spam_senders_count, localizedNumber(spamCount)),
                ) { onOpen(SettingsPage.SpamSenders) }
            }
        }
        item("diagnostics", "settings-section") {
            SettingsSection(R.string.diagnostics_support) {
                SettingsRow(SettingsPage.Diagnostics.title, SettingsPage.Diagnostics.icon) { onOpen(SettingsPage.Diagnostics) }
            }
        }
        item("about", "settings-section") {
            SettingsSection(R.string.about_title) {
                Surface(
                    onClick = { onOpen(SettingsPage.About) },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surfaceContainerLow,
                ) {
                    Row(
                        Modifier.padding(Space.medium),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                    ) {
                        BrandLockup(Modifier.weight(1f))
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text(
                                stringResource(R.string.about_version, localizedAppVersion()),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                textAlign = TextAlign.End,
                            )
                            Text(
                                if (PalayRoutingClassifier.activeVersion == PalayRoutingClassifier.ROUTING_REVISION) {
                                    stringResource(R.string.about_palay_version, PalayModel.RELEASE_VERSION)
                                } else {
                                    stringResource(R.string.about_spam_filter_version, localizedNumber(PalayRoutingClassifier.activeVersion))
                                },
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                textAlign = TextAlign.End,
                            )
                        }
                        SettingsArrow()
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppearanceSettings(theme: ThemeMode, onAction: (AppAction) -> Unit) {
    val systemDark = isSystemInDarkTheme()
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        ThemeMode.entries.forEach { option ->
            SettingsChoice(
                option.label(), option.hint(), selected = theme == option,
                leading = { ThemePreview(option, systemDark) },
            ) { onAction(AppAction.ChooseTheme(option)) }
        }
    }
}

@Composable
internal fun LanguageSettings(language: AppLanguage, onAction: (AppAction) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        AppLanguage.entries.forEach { option ->
            SettingsChoice(
                option.label(), selected = language == option,
                leading = { TonalIcon(if (option == AppLanguage.Device) R.drawable.ic_device else R.drawable.ic_language) },
            ) { onAction(AppAction.ChooseLanguage(option)) }
        }
    }
}

@Composable
internal fun CalendarSettings(calendar: CalendarMode, onAction: (AppAction) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        CalendarMode.entries.forEach { option ->
            SettingsChoice(
                option.label(), selected = calendar == option,
                leading = { TonalIcon(if (option == CalendarMode.Automatic) R.drawable.ic_language else R.drawable.ic_calendar) },
            ) { onAction(AppAction.ChooseCalendar(option)) }
        }
    }
}

@Composable
internal fun SettingsSection(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(
            stringResource(title),
            modifier = Modifier.padding(horizontal = Space.small).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant,
        )
        AppPanel(color = colors.surfaceContainerLow, content = content)
    }
}

@Composable
internal fun SettingsRow(@StringRes label: Int, @DrawableRes icon: Int, description: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.heightIn(min = Space.touch).padding(horizontal = Space.medium, vertical = Space.compact),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            TonalIcon(icon)
            SettingsLabel(label, description, Modifier.weight(1f))
            SettingsArrow()
        }
    }
}

@Composable
private fun SettingsChoice(
    @StringRes label: Int,
    @StringRes hint: Int? = null,
    selected: Boolean,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).selectable(selected, onClick = onClick, role = Role.RadioButton),
        shape = shape,
        color = if (selected) colors.tertiaryContainer else colors.surfaceContainerLow,
        border = BorderStroke(1.dp, if (selected) colors.outline else colors.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = Space.touch).padding(Space.medium),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            SettingsLabel(label, hint?.let { stringResource(it) }, Modifier.weight(1f))
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
            }
        }
    }
}

@Composable
private fun ThemePreview(theme: ThemeMode, systemDark: Boolean) {
    val scheme = appColorScheme(theme, systemDark)
    Surface(
        modifier = Modifier.size(width = 56.dp, height = 40.dp),
        shape = MaterialTheme.shapes.small,
        color = scheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(Space.small), verticalArrangement = Arrangement.spacedBy(Space.tiny, Alignment.CenterVertically)) {
            Box(Modifier.width(20.dp).height(4.dp).background(scheme.secondary, CircleShape))
            Box(Modifier.fillMaxWidth().height(8.dp).background(scheme.surfaceContainerHigh, CircleShape))
        }
    }
}

@Composable
private fun SettingsLabel(@StringRes label: Int, description: String?, modifier: Modifier) {
    Column(modifier) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        if (description != null) {
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsArrow() {
    Icon(
        painterResource(R.drawable.ic_arrow_forward), contentDescription = null,
        modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@StringRes
private fun AppLanguage.label(): Int = when (this) {
    AppLanguage.Persian -> R.string.language_persian
    AppLanguage.English -> R.string.language_english
    AppLanguage.Device -> R.string.language_system
}

@StringRes
private fun CalendarMode.label(): Int = when (this) {
    CalendarMode.Automatic -> R.string.calendar_automatic
    CalendarMode.Persian -> R.string.calendar_persian
    CalendarMode.Gregorian -> R.string.calendar_gregorian
}

@StringRes
private fun ThemeMode.label(): Int = when (this) {
    ThemeMode.System -> R.string.theme_system
    ThemeMode.Light -> R.string.theme_light
    ThemeMode.Dark -> R.string.theme_dark
    ThemeMode.Amoled -> R.string.theme_amoled
}

@StringRes
private fun ThemeMode.hint(): Int = when (this) {
    ThemeMode.System -> R.string.settings_theme_system_hint
    ThemeMode.Light -> R.string.settings_theme_light_hint
    ThemeMode.Dark -> R.string.settings_theme_dark_hint
    ThemeMode.Amoled -> R.string.settings_theme_amoled_hint
}
