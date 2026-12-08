package org.persiansms.app.feature.lock

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import org.persiansms.app.R

internal class DeviceAppAuthenticator(
    private val activity: ComponentActivity,
    private val onResult: (authenticated: Boolean, failed: Boolean) -> Unit,
) {
    private val keyguard by lazy { activity.getSystemService(KeyguardManager::class.java) }
    private val credentials = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onResult(it.resultCode == Activity.RESULT_OK, false)
    }
    private var signal: CancellationSignal? = null

    val available: Boolean get() = keyguard.isDeviceSecure

    fun authenticate() {
        cancel()
        if (!available) {
            onResult(false, true)
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) authenticateBiometrically() else authenticateCredential()
        } catch (_: RuntimeException) {
            cancel()
            onResult(false, true)
        }
    }

    fun cancel() {
        val current = signal
        signal = null
        current?.cancel()
    }

    @RequiresApi(30)
    private fun authenticateBiometrically() {
        val current = CancellationSignal()
        signal = current
        BiometricPrompt.Builder(activity)
            .setTitle(activity.getString(R.string.app_lock_title))
            .setSubtitle(activity.getString(R.string.app_lock_device_prompt))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build()
            .authenticate(current, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (signal !== current) return
                    signal = null
                    onResult(true, false)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (signal !== current) return
                    signal = null
                    val cancelled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                    onResult(false, !cancelled)
                }
            })
    }

    @Suppress("DEPRECATION")
    private fun authenticateCredential() {
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            activity.getString(R.string.app_lock_title),
            activity.getString(R.string.app_lock_device_prompt),
        )
        if (intent == null) onResult(false, true) else credentials.launch(intent)
    }
}
