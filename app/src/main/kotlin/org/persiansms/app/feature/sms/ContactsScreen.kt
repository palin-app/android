package org.persiansms.app.feature.sms

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.text.PersianSearch
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LoadingListPlaceholder
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsRecipient

@Composable
internal fun SmsContactsScreen(
    state: SmsUiState,
    smsContacts: SmsContacts?,
    menu: List<SmsMenuItem>,
    onAction: (SmsAction) -> Unit,
    bottomOverlay: Dp,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searching = searchOpen || state.recipientQuery.isNotEmpty()
    val closeSearch = {
        keyboard?.hide()
        searchOpen = false
        onAction(SmsAction.SearchContacts(""))
    }
    BackHandler(searching, onBack = closeSearch)
    val contacts by produceState<List<SmsRecipient>?>(null, state.recipients, state.recipientQuery) {
        val recipients = state.recipients
        value = if (recipients == null || state.recipientQuery.isBlank()) {
            recipients
        } else {
            withContext(Dispatchers.Default) {
                val search = PersianSearch(state.recipientQuery)
                recipients.filter { search.matches(it.name) || search.matches(it.number) }
            }
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        SmsMasthead(R.string.tab_contacts) {
            if (state.access.contacts) {
                SmsIconButton(
                    if (searching) R.drawable.ic_close else R.drawable.ic_search,
                    if (searching) R.string.sms_close_search else R.string.sms_contacts_search,
                    { if (searching) closeSearch() else searchOpen = true },
                )
            }
            SmsIconButton(R.drawable.ic_more, R.string.sms_more_options, {
                focus.clearFocus()
                menuOpen = true
            })
        }
        if (state.access.contacts && searching) {
            UnicodeTextField(
                value = state.recipientQuery,
                onValueChange = { onAction(SmsAction.SearchContacts(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.sms_contacts_search),
                kind = InputKind.Search,
                filled = true,
                autoFocus = searchOpen,
            )
        }
        when {
            !state.access.contacts -> Column {
                Text(
                    stringResource(R.string.sms_contacts_access_description),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Contacts)) }) {
                    Text(stringResource(R.string.sms_contacts_permission))
                }
                TextButton(onClick = { onAction(SmsAction.OpenPermissionSettings) }) {
                    Text(stringResource(R.string.sms_permission_settings))
                }
            }
            state.recipientsFailed -> Column {
                Text(stringResource(R.string.sms_contacts_read_error))
                TextButton(onClick = { onAction(SmsAction.Retry) }) { Text(stringResource(R.string.sms_retry)) }
            }
            state.recipients == null -> LoadingListPlaceholder()
            else -> {
                val visible = contacts.orEmpty()
                val showEmpty = contacts != null && visible.isEmpty()
                LazyColumn(
                    modifier = if (showEmpty) Modifier.fillMaxSize() else Modifier,
                    verticalArrangement = if (showEmpty) Arrangement.Center else Arrangement.spacedBy(Space.tiny),
                    contentPadding = PaddingValues(bottom = bottomOverlay),
                ) {
                    if (showEmpty) {
                        item("empty", "empty") {
                            val hasQuery = state.recipientQuery.isNotBlank()
                            EmptyState(
                                icon = if (hasQuery) R.drawable.ic_search else R.drawable.ic_people,
                                title = stringResource(if (hasQuery) R.string.sms_no_matching_contacts else R.string.sms_no_contacts),
                                description = if (hasQuery) stringResource(R.string.sms_search_hint) else null,
                                actionLabel = R.string.sms_close_search,
                                onAction = if (hasQuery) closeSearch else null,
                            )
                        }
                    }
                    items(
                        visible,
                        key = { "${it.number.length}:${it.number}${it.lookupUri ?: it.name}" },
                        contentType = { "contact" },
                    ) { contact ->
                        val avatar = contactFor(
                            contact.number, smsContacts, state.access.contacts, state.contactRevision, contact,
                        )
                        Surface(
                            onClick = { onAction(SmsAction.WriteTo(contact.number)) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state.access.canSend,
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                Modifier.padding(Space.compact),
                                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SmsAvatar(avatar, name = contact.name)
                                Column {
                                    if (contact.name.isNotBlank()) Text(contact.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        contact.number,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (menuOpen) SmsNavigationSheet(menu, onDismiss = { menuOpen = false })
}
