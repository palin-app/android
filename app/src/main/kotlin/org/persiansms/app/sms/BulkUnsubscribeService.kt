package org.persiansms.app.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.persiansms.app.MainActivity
import org.persiansms.app.R
import org.persiansms.app.data.sms.UnsubscribeProgress
import java.text.NumberFormat
import java.util.Locale

class BulkUnsubscribeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val services by lazy { SmsServices.get(applicationContext) }
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val repository get() = services.bulkUnsubscribe
    private var foreground = false
    private var startId = 0
    private var pending = 0
    private var reading = false
    private var starting = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        this.startId = startId
        val token = intent?.data?.lastPathSegment
        val action = UnsubscribeControl.entries.firstOrNull { it.name == intent?.action }
        try {
            if (!foreground) {
                val notification = notification(null)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                foreground = true
            }
        } catch (_: RuntimeException) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        pending++
        scope.launch {
            try {
                if (token != null && action == UnsubscribeControl.Resume && !starting) {
                    if (repository.progress.first()?.let { it.token == token && it.status == "paused" } != true) return@launch
                    if (starting) return@launch
                    starting = true
                    try {
                        keepAwake()
                        val ready = CompletableDeferred<Unit>()
                        val worker = scope.launch { repository.runForeground(token) { ready.complete(Unit) } }
                        worker.invokeOnCompletion { ready.complete(Unit) }
                        ready.await()
                    } finally {
                        starting = false
                    }
                } else if (token != null && action != null && action != UnsubscribeControl.Resume) {
                    repository.change(action, token)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            } finally {
                pending--
                watchProgress()
                updateNotification { publish(repository.progress.first()) }
            }
        }
        return START_NOT_STICKY
    }

    private fun watchProgress() {
        if (reading) return
        reading = true
        scope.launch { updateNotification { repository.progress.collect { publish(it) } } }
    }

    private suspend fun updateNotification(update: suspend () -> Unit) {
        try {
            update()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            stopSelf()
        }
    }

    private suspend fun publish(progress: UnsubscribeProgress?) {
        if (!foreground || pending != 0) return
        if (progress?.status == "running" || (progress?.inFlight ?: 0) > 0) {
            keepAwake()
            manager.notify(NOTIFICATION_ID, notification(progress))
            return
        }
        val checkedStart = startId
        val current = repository.settledProgress()
        if (!foreground || pending != 0 || startId != checkedStart) return
        if (current?.status == "running" || (current?.inFlight ?: 0) > 0) return
        if (!stopSelfResult(checkedStart)) return
        foreground = false
        releaseWakeLock()
        if (current == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            stopForeground(STOP_FOREGROUND_DETACH)
            manager.notify(NOTIFICATION_ID, notification(current))
        }
    }

    private fun keepAwake() {
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:unsubscribe")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        lock.acquire(WAKE_TIMEOUT)
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun notification(progress: UnsubscribeProgress?): Notification {
        val localized = services.notifications.localizedContext()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, localized.getString(R.string.sms_unsubscribe_title), NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                },
            )
        }
        val format = NumberFormat.getIntegerInstance(
            ConfigurationCompat.getLocales(localized.resources.configuration)[0] ?: Locale.getDefault(),
        )
        val open = Intent(Intent.ACTION_VIEW, Uri.parse("persiansms://message/unsubscribe"), this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val status = when (progress?.status) {
            "paused" -> R.string.sms_unsubscribe_paused
            "stopped" -> R.string.sms_unsubscribe_stopped
            "cancelled" -> R.string.sms_unsubscribe_cancelled
            "complete" -> R.string.sms_unsubscribe_complete
            else -> R.string.sms_unsubscribe_running
        }
        val active = progress == null || progress.status in setOf("running", "paused")
        val builder = NotificationCompat.Builder(localized, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(localized.getString(R.string.sms_unsubscribe_title))
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(active)
            .setAutoCancel(!active)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (progress == null) return builder.setContentText(localized.getString(R.string.app_loading)).build()

        val detail = if (active) {
            localized.getString(R.string.sms_unsubscribe_progress, format.format(progress.finished), format.format(progress.total))
        } else {
            localized.getString(
                R.string.sms_unsubscribe_notification_result,
                format.format(progress.sent), format.format(progress.failed), format.format(progress.uncertain),
            )
        }
        builder.setContentText(localized.getString(status) + " · " + detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(localized.getString(status) + "\n" + detail))
        if (active) builder.setProgress(progress.total, progress.finished, false)
        when (progress.status) {
            "running" -> builder.addAction(0, localized.getString(R.string.sms_scan_pause), action(progress.token, UnsubscribeControl.Pause))
            "paused" -> builder.addAction(0, localized.getString(R.string.sms_scan_resume), action(progress.token, UnsubscribeControl.Resume))
        }
        if (active || progress.status == "stopped") {
            builder.addAction(0, localized.getString(R.string.sms_unsubscribe_cancel_queue), action(progress.token, UnsubscribeControl.Cancel))
        }
        return builder.build()
    }

    private fun action(token: String, action: UnsubscribeControl): PendingIntent {
        val intent = command(this, token, action)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        } else {
            PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }

    internal companion object {
        private const val CHANNEL_ID = "unsubscribe_queue"
        private const val NOTIFICATION_ID = 23011
        private const val WAKE_TIMEOUT = 180_000L

        private fun command(context: Context, token: String, action: UnsubscribeControl): Intent =
            Intent(context, BulkUnsubscribeService::class.java)
                .setAction(action.name)
                .setData(Uri.Builder().scheme("persiansms").authority("unsubscribe").appendPath(token).build())

        fun request(context: Context, token: String, action: UnsubscribeControl): Boolean = try {
            ContextCompat.startForegroundService(context, command(context, token, action))
            true
        } catch (_: RuntimeException) {
            false
        }
    }
}
