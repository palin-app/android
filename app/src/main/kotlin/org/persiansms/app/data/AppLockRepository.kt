package org.persiansms.app.data

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.appLockStore by preferencesDataStore(name = "app_lock")

internal enum class AppLockMethod { Off, Pin, Device }
internal enum class AppLockTimeout(val millis: Long?) { ScreenOff(null), FiveMinutes(300_000), TenMinutes(600_000) }
internal data class AppLockSettings(val method: AppLockMethod, val timeout: AppLockTimeout)
internal data class PinCheck(val matched: Boolean, val retrySeconds: Int = 0)

internal class AppLockRepository(context: Context) {
    private val store = context.applicationContext.appLockStore
    private val resolver = context.applicationContext.contentResolver
    val settings = store.data.map { preferences ->
        val method = when (preferences[methodKey]) {
            null, AppLockMethod.Off.name -> AppLockMethod.Off
            AppLockMethod.Device.name -> AppLockMethod.Device
            else -> AppLockMethod.Pin
        }
        val timeout = AppLockTimeout.entries.firstOrNull { it.name == preferences[timeoutKey] } ?: AppLockTimeout.ScreenOff
        AppLockSettings(method, timeout)
    }.distinctUntilChanged()

    suspend fun isEnabled(): Boolean = settings.first().method != AppLockMethod.Off

    suspend fun setTimeout(timeout: AppLockTimeout) {
        store.edit { it[timeoutKey] = timeout.name }
    }

    suspend fun setMethod(method: AppLockMethod, pin: String? = null) = verification.withLock {
        val credential = if (method == AppLockMethod.Pin) {
            require(pin != null && validPin(pin))
            withContext(Dispatchers.IO) {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val algorithm = if (Build.VERSION.SDK_INT >= 26) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
                val encoded = derive(pin, salt, algorithm, createKey = true)
                "$algorithm:${encode(salt)}:${encode(encoded)}"
            }
        } else null
        store.edit {
            it[methodKey] = method.name
            if (credential == null) it.remove(pinKey) else it[pinKey] = credential
            it.remove(failuresKey)
            it.remove(retryKey)
            it.remove(retryElapsedKey)
            it.remove(retryBootKey)
        }
        Unit
    }

    suspend fun verifyPin(pin: String): PinCheck = verification.withLock {
        val preferences = store.data.first()
        if (preferences[methodKey] != AppLockMethod.Pin.name || !validPin(pin)) return@withLock PinCheck(false)
        val boot = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1)
        val retryElapsed = preferences[retryElapsedKey]
        val remaining = if (boot >= 0 && boot == preferences[retryBootKey] && retryElapsed != null) {
            retryElapsed - SystemClock.elapsedRealtime()
        } else (preferences[retryKey] ?: 0L) - System.currentTimeMillis()
        val delayMillis = remaining.coerceIn(0L, MAX_RETRY_MILLIS)
        if (delayMillis > 0) return@withLock PinCheck(false, ((delayMillis + 999) / 1000).toInt())
        val (algorithm, salt, expected) = checkNotNull(preferences[pinKey]).split(':', limit = 3)
        check(algorithm in setOf("PBKDF2WithHmacSHA256", "PBKDF2WithHmacSHA1"))
        val matches = withContext(Dispatchers.IO) {
            MessageDigest.isEqual(decode(expected), derive(pin, decode(salt), algorithm, createKey = false))
        }
        val failures = if (matches) 0 else ((preferences[failuresKey] ?: 0) + 1).coerceAtMost(12)
        val retry = if (failures < 5) 0L else minOf(MAX_RETRY_MILLIS, 30_000L shl (failures - 5))
        store.edit {
            it[failuresKey] = failures
            it[retryKey] = if (retry == 0L) 0L else System.currentTimeMillis() + retry
            it[retryElapsedKey] = if (retry == 0L) 0L else SystemClock.elapsedRealtime() + retry
            it[retryBootKey] = boot
        }
        PinCheck(matches, (retry / 1000).toInt())
    }

    private fun derive(pin: String, salt: ByteArray, algorithm: String, createKey: Boolean): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, if (algorithm.endsWith("SHA256")) 600_000 else 1_300_000, 256)
        chars.fill('\u0000')
        val derived = try {
            SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Mac.getInstance("HmacSHA256").apply { init(key(createKey)) }.doFinal(derived)
        } finally {
            derived.fill(0)
        }
    }

    private fun key(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).setKeySize(256).build())
            generateKey()
        }
    }

    private fun encode(value: ByteArray) = Base64.encodeToString(value, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)

    companion object {
        private val verification = Mutex()
        private val methodKey = stringPreferencesKey("method")
        private val timeoutKey = stringPreferencesKey("timeout")
        private val pinKey = stringPreferencesKey("pin_verifier")
        private val failuresKey = intPreferencesKey("pin_failures")
        private val retryKey = longPreferencesKey("pin_retry_after")
        private val retryElapsedKey = longPreferencesKey("pin_retry_elapsed")
        private val retryBootKey = intPreferencesKey("pin_retry_boot")
        private const val KEY_ALIAS = "palin.app.lock"
        private const val MAX_RETRY_MILLIS = 15 * 60_000L

        fun validPin(pin: String) = pin.length in 6..12 && pin.all { it in '0'..'9' }
    }
}
