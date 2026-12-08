package org.persiansms.app.sms

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

internal class HistoryScanScheduler(context: Context? = null) {
    private val incoming = MutableStateFlow(0)
    private val power = context?.getSystemService(PowerManager::class.java)
    private val lowRam = context?.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    private val processors = Runtime.getRuntime().availableProcessors()
    private val limitedDevice = lowRam || processors <= 4
    val workerLimit: Int = (processors - 2).coerceIn(1, if (limitedDevice) 2 else 6)
    @Volatile private var powerThrottled = false
    private var nextPowerCheck = 0L

    val hasIncoming: Boolean get() = incoming.value > 0

    val pageSize: Int get() = if (limitedDevice || powerThrottled) 64 else 128

    val throttled: Boolean get() = powerThrottled

    fun refreshPowerPolicy() {
        val now = SystemClock.elapsedRealtime()
        if (now >= nextPowerCheck) {
            nextPowerCheck = now + 2_000
            powerThrottled = power?.isPowerSaveMode == true ||
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_MODERATE
        }
    }

    fun workerCount(): Int = if (powerThrottled) 1 else workerLimit

    suspend fun yieldToIncoming() {
        currentCoroutineContext().ensureActive()
        if (hasIncoming) incoming.first { it == 0 }
    }

    suspend fun <T> prioritizeIncoming(block: suspend () -> T): T {
        incoming.update { it + 1 }
        try {
            return block()
        } finally {
            incoming.update { it - 1 }
        }
    }
}
