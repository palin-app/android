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
    private val maxWorkers = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, if (lowRam) 2 else 4)
    private var workers = maxWorkers
    private var nextPowerCheck = 0L
    var powerThrottled = false
        private set

    val pageSize = if (lowRam) 64 else 128
    val hasIncoming: Boolean get() = incoming.value > 0

    fun workerCount(): Int {
        val now = SystemClock.elapsedRealtime()
        if (now >= nextPowerCheck) {
            nextPowerCheck = now + 2_000
            powerThrottled = power?.isPowerSaveMode == true ||
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_MODERATE
            workers = if (powerThrottled) 1 else maxWorkers
        }
        return workers
    }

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
