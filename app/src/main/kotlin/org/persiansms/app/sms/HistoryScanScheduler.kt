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
    private val maxWorkers = (processors - 1).coerceIn(1, if (limitedDevice) 2 else 4)
    private val reviewWorkers = (processors - 2).coerceIn(1, if (limitedDevice) 2 else 6)
    val workerLimit: Int = maxOf(maxWorkers, reviewWorkers)
    @Volatile private var visibleWindows = 0
    @Volatile private var historyReviewVisible = false
    @Volatile private var interactiveUntil = 0L
    @Volatile private var powerThrottled = false
    private var nextPowerCheck = 0L

    val hasIncoming: Boolean get() = incoming.value > 0

    val pageSize: Int get() = when {
        reviewBoostActive -> if (limitedDevice) 64 else 128
        limitedDevice && visibleWindows > 0 -> 32
        limitedDevice || visibleWindows > 0 || powerThrottled -> 64
        else -> 128
    }

    val throttled: Boolean
        get() = powerThrottled || workerCount() < (if (historyReviewVisible) reviewWorkers else maxWorkers)

    private val interactive: Boolean get() = SystemClock.elapsedRealtime() < interactiveUntil
    private val reviewBoostActive: Boolean get() =
        historyReviewVisible && visibleWindows > 0 && !powerThrottled && !interactive

    fun windowStarted() {
        visibleWindows++
        onUserInteraction()
    }

    fun windowStopped() {
        visibleWindows--
    }

    fun onUserInteraction() {
        interactiveUntil = SystemClock.elapsedRealtime() + 750
    }

    fun setHistoryReviewVisible(visible: Boolean) {
        historyReviewVisible = visible
    }

    fun refreshPowerPolicy() {
        val now = SystemClock.elapsedRealtime()
        if (now >= nextPowerCheck) {
            nextPowerCheck = now + 2_000
            powerThrottled = power?.isPowerSaveMode == true ||
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_MODERATE
        }
    }

    fun workerCount(): Int {
        if (powerThrottled) return 1
        if (visibleWindows == 0) return maxWorkers
        if (reviewBoostActive) return reviewWorkers
        return if (limitedDevice || interactive) 1 else minOf(2, maxWorkers)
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
