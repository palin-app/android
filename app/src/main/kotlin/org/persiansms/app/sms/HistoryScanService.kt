package org.persiansms.app.sms

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.persiansms.app.data.sms.ScanStatus

class HistoryScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val services by lazy { SmsServices.get(applicationContext) }
    private var progressJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val isForeground = progressJob?.isActive == true
        progressJob?.cancel()
        val notifications = services.notifications
        try {
            if (!isForeground) {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, notifications.historyScanNotification(null),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
                )
            }
        } catch (_: RuntimeException) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val manager = getSystemService(NotificationManager::class.java)
        progressJob = scope.launch {
            try {
                services.classification.observeScanProgress()
                    .takeWhile { it?.scan?.status == ScanStatus.RUNNING }
                    .map { it?.percent }
                    .distinctUntilChanged()
                    .collect { percent ->
                        if (percent != null && notifications.enabled()) {
                            manager.notify(NOTIFICATION_ID, notifications.historyScanNotification(percent))
                        }
                    }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            } finally {
                if (isActive) stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val NOTIFICATION_ID = 23012
    }
}
