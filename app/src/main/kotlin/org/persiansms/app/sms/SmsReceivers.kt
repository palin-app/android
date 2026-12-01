package org.persiansms.app.sms

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony.Sms.Intents
import android.telephony.TelephonyManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intents.SMS_DELIVER_ACTION) return
        val services = SmsServices.get(context)
        if (!services.access.isDefault()) return
        val ordered = isOrderedBroadcast
        val pending = goAsync()
        services.background.launch {
            var result = Intents.RESULT_SMS_GENERIC_ERROR
            try {
                if (services.transport.receive(intent)) {
                    result = Intents.RESULT_SMS_HANDLED
                } else {
                    services.notifications.problem()
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                SmsRecoveryService.scheduleSms(context)
                services.notifications.problem()
            } finally {
                if (ordered) pending.resultCode = result
                pending.finish()
            }
        }
    }
}

class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intents.WAP_PUSH_DELIVER_ACTION || intent.type != "application/vnd.wap.mms-message") return
        val services = SmsServices.get(context)
        if (!services.access.isDefault()) return
        val ordered = isOrderedBroadcast
        val pending = goAsync()
        services.background.launch {
            var result = Intents.RESULT_SMS_GENERIC_ERROR
            try {
                val payload = intent.getByteArrayExtra("data")
                if (payload == null || payload.isEmpty()) {
                    services.notifications.problem()
                } else {
                    services.mms.receive(payload, intent.incomingSubscription())
                    result = Intents.RESULT_SMS_HANDLED
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                SmsRecoveryService.schedule(context)
                services.notifications.problem()
            } finally {
                if (ordered) pending.resultCode = result
                pending.finish()
            }
        }
    }
}

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val services = SmsServices.get(context)
        val result = resultCode
        val pending = goAsync()
        services.background.launch {
            try {
                services.transport.recordStatus(intent, result)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                SmsRecoveryService.scheduleSms(context)
                services.notifications.problem()
            } finally {
                pending.finish()
            }
        }
    }
}

class SmsRoleChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intents.ACTION_DEFAULT_SMS_PACKAGE_CHANGED) {
            val services = SmsServices.get(context)
            services.updateNotificationAccess()
            services.roleChanges.tryEmit(Unit)
            if (services.access.isDefault()) SmsRecoveryService.schedule(context)
        }
    }
}

class MmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uri = intent.data?.takeIf { it.scheme == "persiansms" } ?: return
        val paths = uri.pathSegments
        if (paths.size != 2 || uri.authority !in setOf("mms-send", "mms-result")) return
        val result = resultCode
        val services = SmsServices.get(context)
        val pending = goAsync()
        services.background.launch {
            try {
                if (uri.authority == "mms-send") {
                    services.mms.completeSend(paths[0], paths[1], result, intent.getByteArrayExtra(android.telephony.SmsManager.EXTRA_MMS_DATA))
                } else {
                    services.mms.complete(paths[0], paths[1], result)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                services.notifications.problem()
            } finally {
                pending.finish()
            }
        }
    }
}

class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = intent?.let { SmsComposeRequest.from(it, TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) }
        if (request == null || request.address.isBlank() || request.body.isBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val services = SmsServices.get(this)
        services.background.launch {
            try {
                services.transport.send(request.address, request.body, null, UUID.randomUUID().toString())
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                services.notifications.problem()
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
}
