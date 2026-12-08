package org.persiansms.app.feature.sms

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.sms.SmsKey

internal sealed interface SmsPagingRequest

internal data class SmsPagingPresentation<T : Any>(
    val request: SmsPagingRequest,
    val accessGeneration: Long,
    val pages: Flow<PagingData<T>>,
)

internal data class InboxOptions(
    val spam: Boolean,
    val query: String,
    val contactsRevision: Long?,
    val filters: InboxFilters,
    val pinned: Set<Long>,
    val startRequest: Int,
    val individual: Boolean,
    val folder: String?,
    val folderThreads: Set<Long>?,
    val contactsOnly: Boolean,
) : SmsPagingRequest

internal data class ThreadReadMetadata(val request: ThreadOptions, val settled: Set<SmsKey>)

internal data class ThreadOptions(
    val id: Long,
    val spam: Boolean,
    val query: String,
    val contactsRevision: Long?,
    val initialKey: SmsKey?,
) : SmsPagingRequest

internal data class FolderPickerOptions(val query: String, val contactsRevision: Long?, val members: Set<Long>) : SmsPagingRequest

internal fun SmsUiState.inboxPagingRequest(spam: Boolean): InboxOptions? {
    val preferences = inboxPreferences?.takeIf { access.read && inboxPagingReady } ?: return null
    val contactsOnly = !spam && contactsTab
    val folder = inboxFolder.takeUnless { spam || contactsOnly }
    val query = pagingSearchQuery(if (spam) spamQuery else this.query)
    return InboxOptions(
        spam, query, contactRevision.takeIf { access.contacts && (query.isNotBlank() || contactsOnly) },
        if (contactsOnly) inboxFilters.copy(sim = null) else inboxFilters,
        preferences.pinned, if (spam) spamStartRequest else inboxStartRequest,
        spam && spamByMessage, folder, folder?.let { preferences.threadsByFolder[it].orEmpty() }, contactsOnly,
    )
}

internal fun SmsUiState.threadPagingRequest(spam: Boolean): ThreadOptions? {
    val thread = route.parentThread?.takeIf { access.read && it.spam == spam } ?: return null
    val query = pagingSearchQuery(threadQuery)
    return ThreadOptions(
        thread.id, spam, query, contactRevision.takeIf { access.contacts && query.isNotBlank() },
        (thread.searchMatch ?: thread.openingSeek).takeIf { query.isBlank() },
    )
}

internal fun SmsUiState.folderPagingRequest(): FolderPickerOptions? {
    val picker = folderPicker?.takeIf { access.read } ?: return null
    val preferences = inboxPreferences ?: return null
    val query = pagingSearchQuery(picker.query)
    return FolderPickerOptions(
        query, contactRevision.takeIf { access.contacts && query.isNotBlank() },
        preferences.threadsByFolder[picker.folder].orEmpty(),
    )
}

internal val SmsRoute.parentThread: SmsRoute.Thread?
    get() = when (this) {
        is SmsRoute.Thread -> this
        is SmsRoute.Composer -> parent
        SmsRoute.Inbox -> null
    }

internal fun pagingSearchQuery(query: String): String {
    if (query.isBlank()) return ""
    return java.text.Normalizer.normalize(query.trim(), java.text.Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT)
}
