package org.persiansms.app.feature.sms

import org.persiansms.app.diagnostics.ClassificationFeedback

import android.net.Uri
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxPreferences
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ThreadPreferences
import org.persiansms.app.data.sms.UnsubscribeSource
import org.persiansms.app.sms.DailyInboxSummary
import org.persiansms.app.sms.SmsBackupMode
import org.persiansms.app.sms.SmsBackupResult
import org.persiansms.app.sms.SmsAccess
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsServices.InboxDay
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.UnsubscribeApproval
import org.persiansms.app.sms.UnsubscribeControl
import org.persiansms.app.sms.key
import java.util.UUID
import org.persiansms.app.feature.sms.unsubscribe.BulkUnsubscribeUiState

internal enum class SmsSurface { Inbox, Spam, Other }
internal enum class DailyInboxSection { Inbox, Spam }
internal data class DailyInboxRequest(val section: DailyInboxSection, val day: InboxDay, val accessGeneration: Long) : SmsPagingRequest
internal enum class SmsPermission { Messages, Contacts, Sim, Notifications }

internal sealed interface SmsRoute {
    data object Inbox : SmsRoute
    data class Thread(
        val id: Long,
        val address: String,
        val searchMatch: SmsKey? = null,
        val spam: Boolean = false,
        val positionRequest: String? = null,
        val openingSeek: SmsKey? = null,
    ) : SmsRoute
    data class Composer(val parent: Thread? = null) : SmsRoute
}

internal data class SmsDraft(
    val address: String = "",
    val body: String = "",
    val key: String = UUID.randomUUID().toString(),
)

internal data class FolderPicker(
    val folder: String,
    val query: String = "",
    val selected: Set<Long> = emptySet(),
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
)

internal data class SmsUiState(
    val access: SmsAccess = SmsAccess(),
    val readAccessGeneration: Long = 0,
    val threadReadMetadata: ThreadReadMetadata? = null,
    val sims: List<SmsSim> = emptyList(),
    val route: SmsRoute = SmsRoute.Inbox,
    val openingMessage: SmsMessageRow? = null,
    val draft: SmsDraft = SmsDraft(),
    val query: String = "",
    val simsLoaded: Boolean = false,
    val inboxPreferences: InboxPreferences? = null,
    val folderPicker: FolderPicker? = null,
    val dailyInbox: DailyInboxSummary? = null,
    val dailyInboxSection: DailyInboxSection? = null,
    val inboxUnread: Int = 0,
    val classificationReport: ClassificationFeedback? = null,
    val backupBusy: Boolean = false,
    val backupProgress: Int? = null,
    val backupStopping: Boolean = false,
    val backupCancelled: Boolean = false,
    val backupResult: SmsBackupResult? = null,
    val backupRequest: SmsBackupRequest? = null,
    val spamSenders: List<String> = emptyList(),
    val updatingSpamSender: Boolean = false,
    val inboxSelection: Map<Long, InboxTarget> = emptyMap(),
    val inboxDelete: List<InboxTarget> = emptyList(),
    val inboxActionRunning: Boolean = false,
    val markAllReadRunning: Boolean = false,
    val inboxBlocked: Pair<Long, Boolean>? = null,
    val threadQuery: String = "",
    val threadReplyAllowed: Boolean? = null,
    val threadIncomingSubscriptionId: Int? = null,
    val threadBlocked: Boolean? = null,
    val threadBlockUpdating: Boolean = false,
    val threadMuted: Boolean? = null,
    val threadPreferences: ThreadPreferences = ThreadPreferences(),
    val threadPreferencesReady: Boolean = false,
    val threadCustomizationOpen: Boolean = false,
    val threadCustomizationSaving: Boolean = false,
    val threadCustomizationFailed: Boolean = false,
    val threadSelectionMode: Boolean = false,
    val selectedMessageIds: Set<Long> = emptySet(),
    val threadDeleteConfirm: Boolean = false,
    val threadActionRunning: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val contactRevision: Long = 0,
    val spamQuery: String = "",
    val spamByMessage: Boolean = false,
    val inboxStartRequest: Int = 0,
    val spamStartRequest: Int = 0,
    val adaptiveSpamBusy: Boolean = false,
    val adaptiveSpamLoadFailed: Boolean = false,
    val adaptiveSpamActionFailed: Boolean = false,
    val palinHistory: PalinHistoryUi? = null,
    val palinExport: PalinExportUi? = null,
    val unsubscribe: BulkUnsubscribeUiState = BulkUnsubscribeUiState(),
    val spamScanUpdating: Boolean = false,
    val spamArchiveCount: Int? = null,
    val spamScanCommandFailed: Boolean = false,
    val restoringSpamNotices: Boolean = false,
    val restoreSpamNoticesFailed: Boolean = false,
    val restoredSpamNoticeCount: Int? = null,
    val sending: Boolean = false,
    val sendSimOptions: List<SmsSim> = emptyList(),
    val notice: Int? = null,
    val openHome: Long = 0,
    val openHomeSpam: Boolean = false,
) {
    val inboxPagingReady: Boolean
        get() = inboxPreferences?.let { it.filters.sim == null || simsLoaded } == true

    val inboxFilters: InboxFilters
        get() {
            val preferences = inboxPreferences ?: return InboxFilters()
            val saved = preferences.filters
            val sim = saved.sim ?: return saved
            return if (sims.any { it.id == sim }) saved else saved.copy(sim = null)
        }

    val canEditWhileSending: Boolean get() = route is SmsRoute.Thread

    val inboxFolder: String?
        get() = inboxPreferences?.let { preferences ->
            preferences.selectedFolder?.takeIf(preferences.folderNames::contains)
        }
}

internal data class SmsBackupRequest(val uri: Uri, val mode: SmsBackupMode? = null) {
    val importing: Boolean get() = mode == null
}

internal data class InboxTarget(val threadId: Long, val address: String, val messageId: Long, val messageDate: Long? = null)

internal fun SmsConversation.inboxTarget() = InboxTarget(latest.threadId, latest.address, latest.id, latest.date)

internal enum class InboxOperation(val requiresRole: Boolean) {
    Read(true), Unread(true), Pin(false), Unpin(false), Mute(false), Unmute(false),
    MoveToSpam(false), NotSpam(false), Block(true), Unblock(true), Delete(true),
}

internal sealed interface SmsAction {
    data object RequestRole : SmsAction
    data object RequestInitialAccess : SmsAction
    data object OpenPermissionSettings : SmsAction
    data object OpenNotificationSettings : SmsAction
    data object OpenNotificationChannel : SmsAction
    data object Write : SmsAction
    data class OpenContactPicker(val forNewMessage: Boolean) : SmsAction
    data class PickRecipient(val uri: Uri, val forNewMessage: Boolean) : SmsAction
    data object Back : SmsAction
    data class ConversationPageSettled(val route: SmsRoute) : SmsAction
    data object Send : SmsAction
    data class SendUsingSim(val id: Int) : SmsAction
    data object CancelSendSim : SmsAction
    data object DismissNotice : SmsAction
    data class RequestPermission(val permission: SmsPermission) : SmsAction
    data class SurfaceShown(val surface: SmsSurface) : SmsAction
    data class ShowDailyInbox(val section: DailyInboxSection) : SmsAction
    data object DismissDailyInbox : SmsAction
    data class ReportClassification(val row: SmsMessageRow, val archived: Boolean) : SmsAction
    data class IncludeClassificationExcerpt(val include: Boolean) : SmsAction
    data object DismissClassificationReport : SmsAction
    data class PickBackupDestination(val mode: SmsBackupMode) : SmsAction
    data object PickBackupSource : SmsAction
    data class ExportBackup(val uri: Uri, val mode: SmsBackupMode) : SmsAction
    data class ImportBackup(val uri: Uri) : SmsAction
    class SubmitBackupPassword(val password: CharArray) : SmsAction
    data object DismissBackupPassword : SmsAction
    data object CancelBackup : SmsAction
    data class SetSpamSender(val address: String, val enabled: Boolean) : SmsAction
    data class OpenThread(
        val row: SmsMessageRow,
        val fromSearch: Boolean = false,
        val spam: Boolean = false,
        val dailyRequest: DailyInboxRequest? = null,
    ) : SmsAction
    data object MarkAllRead : SmsAction
    data object ShowThreadDetails : SmsAction
    data class DialThreadNumber(val number: String) : SmsAction
    data class OpenThreadContact(val number: String, val lookupUri: Uri?) : SmsAction
    data class SetThreadBlocked(val blocked: Boolean) : SmsAction
    data class SetThreadMuted(val muted: Boolean) : SmsAction
    data object ToggleThreadPin : SmsAction
    data class SetThreadSound(val threadId: Long, val sound: Uri?) : SmsAction
    data class SetThreadSim(val id: Int?) : SmsAction
    data class SetThreadCategory(val category: String?) : SmsAction
    data object OpenThreadCustomization : SmsAction
    data class CloseThreadCustomization(val draftPhoto: String?) : SmsAction
    data class SaveThreadCustomization(val threadId: Long, val style: ConversationStyle?) : SmsAction
    data object StartThreadSelection : SmsAction
    data object ExitThreadSelection : SmsAction
    data class SelectThreadMessage(val threadId: Long, val id: Long) : SmsAction
    data object RequestThreadDelete : SmsAction
    data class RequestMessageDelete(val threadId: Long, val id: Long) : SmsAction
    data object DismissThreadDelete : SmsAction
    data object ConfirmThreadDelete : SmsAction
    data object ThreadSettingsUnavailable : SmsAction
    data class Search(val query: String) : SmsAction
    data class JumpToConversationStart(val spam: Boolean) : SmsAction
    data object ToggleSpamListMode : SmsAction
    data class EditAddress(val address: String) : SmsAction
    data class EditBody(val body: String) : SmsAction
    data class ApplyInboxFilters(val filters: InboxFilters) : SmsAction
    data class SelectInboxSim(val id: Int?) : SmsAction
    data class SelectInboxFolder(val name: String) : SmsAction
    data class CreateInboxFolder(val name: String) : SmsAction
    data class RenameInboxFolder(val name: String, val replacement: String) : SmsAction
    data class DeleteInboxFolder(val name: String) : SmsAction
    data class OpenFolderPicker(val folder: String) : SmsAction
    data class SearchFolderPicker(val query: String) : SmsAction
    data class ToggleFolderPickerThread(val id: Long) : SmsAction
    data object ConfirmFolderPicker : SmsAction
    data object CloseFolderPicker : SmsAction
    data class RemoveThreadFromFolder(val folder: String, val id: Long) : SmsAction
    data class SelectInboxThread(val target: InboxTarget) : SmsAction
    data object ClearInboxSelection : SmsAction
    data class LoadInboxBlockStatus(val target: InboxTarget) : SmsAction
    data class ApplyInboxOperation(val operation: InboxOperation, val target: InboxTarget? = null) : SmsAction
    data object ConfirmInboxDelete : SmsAction
    data object DismissInboxDelete : SmsAction
    data class MessagesVisible(val scope: ThreadOptions, val unread: List<SmsKey>) : SmsAction
    data class ThreadHistoryLoaded(val openingMessageId: Long) : SmsAction
    data class ChangeMessageSpam(val threadId: Long, val id: Long? = null) : SmsAction
    data object ScanSpamHistory : SmsAction
    data class SetSpamHistoryVisible(val visible: Boolean) : SmsAction
    data object RestoreSpamNotices : SmsAction
    sealed interface Adaptive : SmsAction {
        data class Learning(val enabled: Boolean) : Adaptive
        data class History(val enabled: Boolean) : Adaptive
        data class EnableRule(val key: String, val enabled: Boolean) : Adaptive
        data class RemoveRule(val key: String) : Adaptive
        data class RemoveFeedback(val id: Long) : Adaptive
        data object Undo : Adaptive
        data object Reset : Adaptive
    }
    data class ShowPalinHistory(val visible: Boolean) : SmsAction
    data object MorePalinHistory : SmsAction
    sealed interface PalinExport : SmsAction {
        data object Open : PalinExport
        data object Close : PalinExport
        data class Toggle(val id: Long) : PalinExport
        data object PickDestination : PalinExport
        data class Save(val destination: Uri) : PalinExport
        data object Share : PalinExport
    }
    data object PauseSpamHistory : SmsAction
    sealed interface Unsubscribe : SmsAction {
        data object Open : Unsubscribe
        data object Close : Unsubscribe
        data object Scan : Unsubscribe
        data class AssignSim(val source: Int, val target: Int?) : Unsubscribe
        data class Toggle(val recipient: UnsubscribeSource) : Unsubscribe
        data object ToggleAll : Unsubscribe
        data class Page(val next: Boolean) : Unsubscribe
        data class Inspect(val recipient: UnsubscribeSource) : Unsubscribe
        data class MessagePage(val next: Boolean) : Unsubscribe
        data object RetryInspection : Unsubscribe
        data object CloseInspection : Unsubscribe
        data object ConfirmIndividual : Unsubscribe
        data class Start(val reviewed: List<UnsubscribeApproval>) : Unsubscribe
        data class Change(val control: UnsubscribeControl) : Unsubscribe
    }
    data class RetryFailedSms(val message: SmsMessageRow) : SmsAction
}

