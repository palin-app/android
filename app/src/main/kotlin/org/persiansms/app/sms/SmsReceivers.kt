package org.persiansms.app.sms

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony.Sms.Intents
import kotlinx.coroutines.launch
import java.util.UUID

class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intents.SMS_DELIVER_ACTION) return
        val services = SmsServices.get(context)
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
            } catch (_: Exception) {
                SmsRecoveryService.schedule(context)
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
        if (intent.action != Intents.WAP_PUSH_DELIVER_ACTION) return
        val services = SmsServices.get(context)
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
            } catch (_: Exception) {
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
            } catch (_: Exception) {
                SmsRecoveryService.schedule(context)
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
        val paths = intent.data?.pathSegments ?: return
        if (paths.size != 2) return
        val result = resultCode
        val services = SmsServices.get(context)
        val pending = goAsync()
        services.background.launch {
            try {
                if (intent.data?.authority == "mms-send") {
                    services.mms.completeSend(paths[0], paths[1], result, intent.getByteArrayExtra(android.telephony.SmsManager.EXTRA_MMS_DATA))
                } else {
                    services.mms.complete(paths[0], paths[1], result)
                }
            } catch (_: Exception) {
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
        val services = SmsServices.get(this)
        val address = intent?.data?.schemeSpecificPart?.substringBefore('?').orEmpty()
        val body = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (address.isBlank() || body.isBlank()) {
            stopSelf(startId)
        } else {
            services.background.launch {
                try {
                    services.transport.send(address, body, null, UUID.randomUUID().toString())
                } catch (_: Exception) {
                    services.notifications.problem()
                } finally {
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }
}
