package org.persiansms.app.sms

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.R
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics

class SmsNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DISMISS && context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false) return
        val data = intent.data?.takeIf { it.scheme == "persiansms" && it.authority == "notification" } ?: return
        val path = data.pathSegments
        val expected = when (intent.action) {
            DISMISS -> 1
            COPY -> 2
            READ -> 3
            REPLY -> 4
            else -> return
        }
        if (path.size != expected) return
        val threadId = path.firstOrNull()?.toLongOrNull()?.takeIf { it > 0 } ?: return
        val services = SmsServices.get(context)
        if (!services.access.isDefault()) return
        val pending = goAsync()
        services.background.launch {
            if (intent.action == DISMISS) {
                try {
                    services.refreshDismissedNotification()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                } finally {
                    pending.finish()
                }
                return@launch
            }
            val stage = when (intent.action) {
                COPY -> DiagnosticStage.COPY_CODE
                REPLY -> DiagnosticStage.REPLY
                else -> DiagnosticStage.READ
            }
            try {
                if (services.appLock.isEnabled()) return@launch
                when (intent.action) {
                    COPY -> {
                        if (!services.settings.load().notifications.previews) return@launch
                        val message = path[1].toLongOrNull()?.takeIf { it > 0 }?.let(services.provider::get)
                        if (message?.threadId != threadId || message.delivery != SmsDelivery.Received) return@launch
                        if (services.metadata.notificationExcludedIds(listOf(message.id)).isNotEmpty()) return@launch
                        val code = AuthenticationDetector.codeForCopy(message.body) ?: return@launch
                        context.getSystemService(ClipboardManager::class.java)
                            ?.copySensitive(services.notifications.localizedContext().getString(R.string.sms_copy_otp), code)
                    }
                    READ, REPLY -> {
                        val firstId = path.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 } ?: return@launch
                        val lastId = path.getOrNull(2)?.toLongOrNull()?.takeIf { it >= firstId } ?: return@launch
                        if (intent.action == REPLY) {
                            if (services.provider.get(lastId)?.threadId != threadId) return@launch
                            if (services.metadata.notificationExcludedIds(listOf(lastId)).isNotEmpty()) return@launch
                            val requestKey = path.getOrNull(3) ?: return@launch
                            val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_TEXT)
                                ?.takeIf { it.length <= MAX_OUTGOING_SMS_LENGTH && it.isNotBlank() }
                                ?.toString() ?: return@launch
                            val recipient = services.threadReplyContext(threadId) ?: return@launch
                            if (recipient.incomingBody?.let(::declaresNoSmsReplies) == true) {
                                services.notifications.replyFailed(threadId)
                                services.notifications.reconcile(refresh = true)
                                return@launch
                            }
                            val configured = services.settings.loadThreadPreferences(threadId).sendingSim
                            val preferredSim = configured?.takeIf { services.access.resolveSim(it) != null }
                                ?: recipient.incomingSubscriptionId?.takeIf { services.access.resolveSim(it) != null }
                            val sent = services.transport.send(recipient.address, body, preferredSim, REPLY_KEY + requestKey)
                            if (sent.delivery == SmsDelivery.Failed || sent.delivery == SmsDelivery.DeliveryFailed) {
                                services.notifications.replyFailed(threadId)
                                services.notifications.reconcile(refresh = true)
                                return@launch
                            }
                        }
                        services.notifications.markRead(threadId, firstId, lastId, replied = intent.action == REPLY)
                    }
                }
                Diagnostics.record(DiagnosticKind.NOTIFICATION, DiagnosticComponent.NOTIFICATIONS, stage = stage, result = DiagnosticResult.OK)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Diagnostics.record(DiagnosticKind.NOTIFICATION, DiagnosticComponent.NOTIFICATIONS, error, stage = stage, result = DiagnosticResult.FAILED)
                if (intent.action == REPLY) {
                    services.notifications.replyFailed(threadId)
                    services.notifications.reconcile(refresh = true)
                } else {
                    services.notifications.problem()
                }
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        const val DISMISS = "org.persiansms.app.notification.DISMISS"
        const val COPY = "org.persiansms.app.notification.COPY_OTP"
        const val READ = "org.persiansms.app.notification.MARK_READ"
        const val REPLY = "org.persiansms.app.notification.REPLY"
        const val REPLY_TEXT = "reply_text"
        const val REPLY_KEY = "notification-reply-"
    }
}

internal fun ClipboardManager.copySensitive(label: String, value: String) {
    setPrimaryClip(sensitiveClip(label, value))
}

internal fun sensitiveClip(label: String, value: String): ClipData =
    ClipData.newPlainText(label, value).apply {
        description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
