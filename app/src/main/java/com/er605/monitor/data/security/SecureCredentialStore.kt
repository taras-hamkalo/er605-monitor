package com.er605.monitor.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedRouterProfile(
    val routerUrl: String = "https://192.168.0.1",
    val username: String = "admin",
    val password: String = "",
    val rememberCredentials: Boolean = true,
)

/**
 * Stores router connection profile with the password encrypted via Android Keystore (AES-256-GCM).
 * Never persists session tokens (`stok`) or WireGuard `private_key`.
 */
class SecureCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("er605_profile_v1", Context.MODE_PRIVATE)

    fun load(): SavedRouterProfile {
        val url = prefs.getString(KEY_URL, "https://192.168.0.1") ?: "https://192.168.0.1"
        val username = prefs.getString(KEY_USER, "admin") ?: "admin"
        val remember = prefs.getBoolean(KEY_REMEMBER, true)
        val encryptedPwd = prefs.getString(KEY_PWD_ENC, null)
        val password = if (remember && !encryptedPwd.isNullOrBlank()) {
            runCatching { decrypt(encryptedPwd) }.getOrDefault("")
        } else {
            ""
        }
        return SavedRouterProfile(
            routerUrl = url,
            username = username,
            password = password,
            rememberCredentials = remember,
        )
    }

    fun save(profile: SavedRouterProfile) {
        val editor = prefs.edit()
            .putString(KEY_URL, profile.routerUrl.trim())
            .putString(KEY_USER, profile.username.trim())
            .putBoolean(KEY_REMEMBER, profile.rememberCredentials)

        if (profile.rememberCredentials && profile.password.isNotEmpty()) {
            val enc = runCatching { encrypt(profile.password) }.getOrNull()
            if (enc != null) {
                editor.putString(KEY_PWD_ENC, enc)
            } else {
                editor.remove(KEY_PWD_ENC)
            }
        } else {
            editor.remove(KEY_PWD_ENC)
        }
        editor.apply()
    }

    fun clearPassword() {
        prefs.edit().remove(KEY_PWD_ENC).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        iv.copyInto(combined, destinationOffset = 1)
        cipherBytes.copyInto(combined, destinationOffset = 1 + iv.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "er605_monitor_cred_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_URL = "router_url"
        private const val KEY_USER = "username"
        private const val KEY_PWD_ENC = "password_gcm"
        private const val KEY_REMEMBER = "remember"
    }
}
