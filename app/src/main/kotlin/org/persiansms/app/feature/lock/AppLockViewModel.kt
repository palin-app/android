package org.persiansms.app.feature.lock

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.data.AppLockMethod
import org.persiansms.app.data.AppLockRepository
import org.persiansms.app.data.AppLockSettings
import org.persiansms.app.data.AppLockTimeout

internal enum class DeviceAuthPurpose { Unlock, Edit, Enable }

internal data class AppLockState(
    val settings: AppLockSettings? = null,
    val locked: Boolean = true,
    val editing: Boolean = false,
    val settingsVisible: Boolean = false,
    val working: Boolean = false,
    val loadingFailed: Boolean = false,
    val error: Int? = null,
    val retrySeconds: Int = 0,
)

internal class AppLockViewModel(private val repository: AppLockRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(AppLockState())
    val state = mutableState.asStateFlow()
    private var lastInteraction = SystemClock.elapsedRealtime()
    private var timer: Job? = null
    private var generation = 0
    private var devicePurpose: DeviceAuthPurpose? = null
    private var automaticUnlockRequested = false
    private var screenOn = true
    private val settingsVisible get() = state.value.settingsVisible

    init {
        viewModelScope.launch {
            repository.settings.catch {
                if (it is CancellationException) throw it
                lock()
                mutableState.update { state -> state.copy(loadingFailed = true) }
            }.collect { settings ->
                val old = state.value
                mutableState.update {
                    it.copy(
                        settings = settings,
                        locked = settings.method != AppLockMethod.Off &&
                            (old.locked || !screenOn && settings.timeout == AppLockTimeout.ScreenOff),
                    )
                }
                schedule()
            }
        }
    }

    fun interact() {
        if (state.value.locked) return
        if (expired()) {
            lock()
            return
        }
        lastInteraction = SystemClock.elapsedRealtime()
        if (timer?.isActive != true) schedule()
    }

    fun onResume(screenOn: Boolean) {
        this.screenOn = screenOn
        if (!screenOn) screenOff()
        if (expired()) lock(keepDeviceUnlock = true)
    }

    fun screenOff() {
        screenOn = false
        automaticUnlockRequested = false
        generation++
        devicePurpose = null
        if (state.value.settings?.timeout == AppLockTimeout.ScreenOff) lock()
        else mutableState.update { it.copy(working = false) }
    }

    fun settingsVisible(visible: Boolean) {
        mutableState.update { it.copy(settingsVisible = visible) }
        if (!visible) {
            if (devicePurpose != DeviceAuthPurpose.Unlock) devicePurpose = null
            mutableState.update { it.copy(editing = false, working = false, error = null, retrySeconds = 0) }
        }
    }

    fun verifyPin(pin: String, edit: Boolean) {
        if (!AppLockRepository.validPin(pin) || !canAuthenticate(edit)) return
        work {
            val current = generation
            val result = repository.verifyPin(pin)
            if (generation != current || edit && !settingsVisible) return@work
            when {
                result.matched && edit -> mutableState.update { it.copy(editing = true) }
                result.matched -> unlock()
                result.retrySeconds > 0 -> mutableState.update { it.copy(retrySeconds = result.retrySeconds) }
                else -> mutableState.update { it.copy(error = R.string.app_lock_wrong_pin) }
            }
        }
    }

    fun changeMethod(method: AppLockMethod, pin: String? = null) {
        if (!canConfigure() || method == AppLockMethod.Device) return
        saveMethod(method, pin)
    }

    fun changeTimeout(timeout: AppLockTimeout) {
        if (!canConfigure()) return
        work {
            repository.setTimeout(timeout)
            interact()
        }
    }

    fun startDevice(purpose: DeviceAuthPurpose): Boolean {
        if (state.value.working || devicePurpose != null) return false
        val allowed = when (purpose) {
            DeviceAuthPurpose.Unlock -> canAuthenticate(edit = false)
            DeviceAuthPurpose.Edit -> canAuthenticate(edit = true)
            DeviceAuthPurpose.Enable -> canConfigure()
        }
        if (!allowed) return false
        devicePurpose = purpose
        mutableState.update { it.copy(working = true, error = null) }
        return true
    }

    fun shouldRequestAutomaticUnlock(): Boolean {
        if (automaticUnlockRequested || !screenOn || !state.value.locked || state.value.settings?.method != AppLockMethod.Device) {
            return false
        }
        automaticUnlockRequested = true
        return true
    }

    fun finishDevice(authenticated: Boolean, failed: Boolean = false) {
        val purpose = devicePurpose ?: return
        devicePurpose = null
        mutableState.update { it.copy(working = false, error = if (failed) R.string.app_lock_device_unavailable else null) }
        if (!authenticated) return
        when (purpose) {
            DeviceAuthPurpose.Unlock -> unlock()
            DeviceAuthPurpose.Edit -> if (settingsVisible && !state.value.locked) mutableState.update { it.copy(editing = true) }
            DeviceAuthPurpose.Enable -> if (canConfigure()) saveMethod(AppLockMethod.Device, null)
        }
    }

    private fun canAuthenticate(edit: Boolean): Boolean {
        val current = state.value
        return current.settings != null && current.settings.method != AppLockMethod.Off && !current.working &&
            (if (edit) settingsVisible && !current.locked else current.locked)
    }

    private fun canConfigure(): Boolean {
        val current = state.value
        return settingsVisible && !current.locked && !current.working &&
            (current.settings?.method == AppLockMethod.Off || current.editing)
    }

    private fun saveMethod(method: AppLockMethod, pin: String?) = work {
        repository.setMethod(method, pin)
        if (!state.value.locked) {
            mutableState.update { it.copy(editing = method != AppLockMethod.Off) }
            interact()
        }
    }

    private fun work(operation: suspend () -> Unit) {
        if (state.value.working) return
        mutableState.update { it.copy(working = true, error = null, retrySeconds = 0) }
        viewModelScope.launch {
            try {
                operation()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = R.string.app_lock_error) }
            } finally {
                mutableState.update { it.copy(working = false) }
            }
        }
    }

    private fun unlock() {
        lastInteraction = SystemClock.elapsedRealtime()
        mutableState.update { it.copy(locked = false, error = null, retrySeconds = 0) }
        schedule()
    }

    private fun lock(keepDeviceUnlock: Boolean = false) {
        if (!state.value.locked) automaticUnlockRequested = false
        generation++
        if (!keepDeviceUnlock || devicePurpose != DeviceAuthPurpose.Unlock) devicePurpose = null
        timer?.cancel()
        if (state.value.settings?.method != AppLockMethod.Off) {
            mutableState.update { it.copy(locked = true, editing = false, error = null, working = devicePurpose != null) }
        }
    }

    private fun expired(): Boolean {
        val timeout = state.value.settings?.timeout?.millis ?: return false
        return !state.value.locked && state.value.settings?.method != AppLockMethod.Off &&
            SystemClock.elapsedRealtime() - lastInteraction >= timeout
    }

    private fun schedule() {
        timer?.cancel()
        val settings = state.value.settings ?: return
        val timeout = settings.timeout.millis ?: return
        if (state.value.locked || settings.method == AppLockMethod.Off) return
        timer = viewModelScope.launch {
            while (!expired()) delay((timeout - (SystemClock.elapsedRealtime() - lastInteraction)).coerceAtLeast(1L))
            lock()
        }
    }
}
