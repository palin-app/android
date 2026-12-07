package org.persiansms.app.sms

import android.os.Build
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class SmsBackupEncryption private constructor(
    val header: String,
    password: CharArray,
    salt: ByteArray,
    private val noncePrefix: ByteArray,
) {
    private val key = backupKey(password, salt).let { bytes ->
        try {
            SecretKeySpec(bytes, "AES")
        } finally {
            bytes.fill(0)
        }
    }
    private val context = header.toByteArray(Charsets.US_ASCII)
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private var record = 0

    fun encrypt(value: String): String = base64(crypt(Cipher.ENCRYPT_MODE, value.toByteArray(Charsets.UTF_8)))

    fun decrypt(value: String): String = crypt(Cipher.DECRYPT_MODE, Base64.decode(value, Base64.NO_WRAP))
        .toString(Charsets.UTF_8)

    private fun crypt(mode: Int, bytes: ByteArray): ByteArray {
        check(record < Int.MAX_VALUE)
        val nonce = ByteBuffer.allocate(12).put(noncePrefix).putInt(record++).array()
        return cipher.run {
            init(mode, key, GCMParameterSpec(128, nonce))
            updateAAD(context)
            doFinal(bytes)
        }
    }

    companion object {
        private const val PREFIX = "PALIN Backup 2 "
        private const val LEGACY_PREFIX = "PersianSMS Backup 2 "

        fun recognizes(header: String): Boolean = prefixOf(header) != null

        private fun prefixOf(header: String): String? = when {
            header.startsWith(PREFIX) -> PREFIX
            header.startsWith(LEGACY_PREFIX) -> LEGACY_PREFIX
            else -> null
        }

        fun create(password: CharArray): SmsBackupEncryption {
            val random = SecureRandom()
            val salt = ByteArray(16).also(random::nextBytes)
            val nonce = ByteArray(8).also(random::nextBytes)
            return SmsBackupEncryption(PREFIX + base64(salt) + " " + base64(nonce), password, salt, nonce)
        }

        fun open(header: String, password: CharArray): SmsBackupEncryption {
            val prefix = requireNotNull(prefixOf(header))
            val fields = header.removePrefix(prefix).split(' ')
            require(fields.size == 2 && fields[0].length == 24 && fields[1].length == 12)
            val salt = Base64.decode(fields[0], Base64.NO_WRAP).also { require(it.size == 16) }
            val nonce = Base64.decode(fields[1], Base64.NO_WRAP).also { require(it.size == 8) }
            return SmsBackupEncryption(header, password, salt, nonce)
        }

        private fun base64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
}

private const val BACKUP_KDF_ROUNDS = 600_000

private fun backupKey(password: CharArray, salt: ByteArray): ByteArray {
    if (Build.VERSION.SDK_INT >= 26) {
        val spec = PBEKeySpec(password, salt, BACKUP_KDF_ROUNDS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
    return backupKeyApi24(password, salt, BACKUP_KDF_ROUNDS)
}

internal fun backupKeyApi24(password: CharArray, salt: ByteArray, rounds: Int): ByteArray {
    val encoded = Charsets.UTF_8.encode(CharBuffer.wrap(password))
    val passwordBytes = ByteArray(encoded.remaining()).also { encoded.get(it) }
    val mac = try {
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(passwordBytes, "HmacSHA256")) }
    } finally {
        passwordBytes.fill(0)
        if (encoded.hasArray()) encoded.array().fill(0)
    }
    val first = ByteBuffer.allocate(salt.size + Int.SIZE_BYTES).put(salt).putInt(1).array()
    val block = mac.doFinal(first)
    val result = block.copyOf()
    repeat(rounds - 1) {
        mac.update(block)
        mac.doFinal(block, 0)
        for (index in result.indices) result[index] = (result[index].toInt() xor block[index].toInt()).toByte()
    }
    block.fill(0)
    return result
}
