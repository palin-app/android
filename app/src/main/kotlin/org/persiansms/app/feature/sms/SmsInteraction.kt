package org.persiansms.app.feature.sms

import android.content.ClipboardManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsContacts

internal val LocalInboxPresentationActive = staticCompositionLocalOf<State<Boolean>?> { null }

@Composable
internal fun inboxOverlayActive(onHide: () -> Unit): Boolean {
    val active = LocalInboxPresentationActive.current?.value != false
    if (!active) LaunchedEffect(Unit) { onHide() }
    return active
}

@Composable
internal fun MessageSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClose: (() -> Unit)? = null,
    autoFocus: Boolean = false,
    enabled: Boolean = true,
) {
    UnicodeTextField(
        value = query,
        onValueChange = onQueryChange,
        label = stringResource(R.string.sms_search),
        modifier = modifier,
        kind = InputKind.Search,
        autoFocus = autoFocus,
        enabled = enabled,
        trailingIcon = if (onClose == null) null else {
            { SmsIconButton(R.drawable.ic_close, R.string.sms_close_search, onClose) }
        },
    )
}

@Composable
internal fun contactFor(
    address: String,
    contacts: SmsContacts?,
    allowed: Boolean,
    revision: Long,
    size: Dp = 44.dp,
): SmsContact? {
    if (!allowed || contacts == null || address.isBlank()) return null
    val pixels = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val lookupKey = remember(contacts, address) { contacts.lookupKey(address) } ?: return null
    return key(lookupKey, contacts, revision, pixels) {
        val cached = remember { contacts.cached(lookupKey, pixels, revision) }
        if (cached?.complete == true) {
            cached.contact
        } else {
            produceState(cached?.contact) {
                contacts.loadUncached(lookupKey, pixels, revision)?.let { value = it }
            }.value
        }
    }
}

@Composable
internal fun rememberMessageClipboard(): ClipboardManager? {
    val context = LocalContext.current
    return remember(context) { context.getSystemService(ClipboardManager::class.java) }
}
