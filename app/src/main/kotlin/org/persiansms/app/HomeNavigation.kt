package org.persiansms.app

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.floatingBarTint
import org.persiansms.app.design.glassSurface
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.design.unreadBadgeColor
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.feature.settings.SettingsPage
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.sms.MAX_INBOX_UNREAD_BADGE

internal enum class Destination(
    @StringRes val title: Int,
    @StringRes val description: Int? = null,
    val depth: Int = 0,
    val settingsPage: SettingsPage? = null,
) {
    Inbox(R.string.tab_inbox),
    Spam(R.string.tab_spam, R.string.sms_spam_menu_description, depth = 1),
    Settings(R.string.tab_settings, R.string.sms_settings_menu_description, depth = 1),
    Appearance(SettingsPage.Appearance.title, depth = 2, settingsPage = SettingsPage.Appearance),
    ConversationAppearance(SettingsPage.ConversationAppearance.title, depth = 2, settingsPage = SettingsPage.ConversationAppearance),
    Language(SettingsPage.Language.title, depth = 2, settingsPage = SettingsPage.Language),
    Calendar(SettingsPage.Calendar.title, depth = 2, settingsPage = SettingsPage.Calendar),
    Notifications(SettingsPage.Notifications.title, depth = 2, settingsPage = SettingsPage.Notifications),
    Backup(SettingsPage.Backup.title, depth = 2, settingsPage = SettingsPage.Backup),
    SpamSenders(SettingsPage.SpamSenders.title, depth = 2, settingsPage = SettingsPage.SpamSenders),
    Access(SettingsPage.Access.title, depth = 2, settingsPage = SettingsPage.Access),
    About(SettingsPage.About.title, depth = 2, settingsPage = SettingsPage.About),
    Diagnostics(SettingsPage.Diagnostics.title, depth = 2, settingsPage = SettingsPage.Diagnostics),
}

internal enum class HomeItem(
    @StringRes val title: Int,
    @DrawableRes val railIcon: Int,
    @DrawableRes val barIcon: Int,
    val destination: Destination? = null,
) {
    Inbox(R.string.tab_inbox, R.drawable.ic_inbox, R.drawable.ic_chat_tab, Destination.Inbox),
    Spam(R.string.tab_spam, R.drawable.ic_spam, R.drawable.ic_spam, Destination.Spam),
    Contacts(R.string.tab_contacts, R.drawable.ic_people, R.drawable.ic_person),
}

@Composable
internal fun BottomNavigation(unread: Int, destination: Destination, modifier: Modifier, onSelect: (HomeItem) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val glass = Modifier.glassSurface(CircleShape, floatingBarTint())
    Surface(
        modifier = modifier.widthIn(max = 320.dp * fontScale).fillMaxWidth()
            .padding(start = Space.medium, top = Space.small, end = Space.medium, bottom = 20.dp)
            .lightFloatingShadow()
            .then(glass),
        color = Color.Transparent,
        shape = CircleShape,
    ) {
        Row(
            Modifier.padding(Space.tiny).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            HomeItem.entries.forEach { item ->
                val active = item.destination == destination
                val interaction = if (item.destination != null) {
                    Modifier.selectable(selected = active, role = Role.Tab) { onSelect(item) }
                } else Modifier.clickable(role = Role.Button) { onSelect(item) }
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight().clip(CircleShape).then(interaction),
                    shape = CircleShape,
                    color = if (active) colors.primaryContainer.copy(alpha = if (dark) 0.68f else 0.90f) else Color.Transparent,
                    contentColor = if (active) colors.onPrimaryContainer else colors.secondary,
                ) {
                    Column(
                        Modifier.heightIn(min = Space.touch).padding(horizontal = Space.tiny, vertical = Space.tiny),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (item == HomeItem.Inbox) {
                            BadgedBox(badge = {
                                if (unread > 0) InboxUnreadBadge(unread)
                            }) { AppIcon(item.barIcon) }
                        } else {
                            AppIcon(item.barIcon)
                        }
                        Text(
                            stringResource(item.title),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxUnreadBadge(count: Int) {
    val limit = MAX_INBOX_UNREAD_BADGE
    val number = localizedNumber(minOf(count, limit))
    val overflow = count > limit
    val label = if (overflow) stringResource(R.string.sms_unread_badge_more, number)
    else pluralStringResource(R.plurals.sms_unread, count, number)
    Badge(
        containerColor = unreadBadgeColor(),
        contentColor = Color.White,
    ) {
        Text(
            if (overflow) stringResource(R.string.sms_unread_badge_overflow, number) else number,
            modifier = Modifier.clearAndSetSemantics { contentDescription = label },
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
internal fun SideNavigation(destination: Destination, onSelect: (HomeItem) -> Unit) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            HomeItem.entries.forEach { item ->
                NavigationRailItem(
                    selected = item.destination == destination,
                    onClick = { onSelect(item) },
                    icon = { AppIcon(item.railIcon) },
                    label = {
                        Text(
                            stringResource(item.title),
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                        )
                    },
                )
            }
        }
    }
}
