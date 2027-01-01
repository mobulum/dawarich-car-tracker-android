package com.mobulum.dawarichcartracker.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object Prefs {
    private const val PREFS_NAME = "dawarich_car_tracker_prefs"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_API_KEY_ENC = "api_key_enc"
    private const val KEY_API_KEY_IV = "api_key_iv"
    private const val KEY_EMAIL = "email"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_TRACKING_ENABLED = "tracking_enabled"

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "dawarich_api_key_v1"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme.trimEnd('/')
    }

    fun defaultDeviceId(): String {
        val raw = Build.MODEL.orEmpty().trim()
        val sanitized = raw.lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
        return if (sanitized.isNotEmpty()) sanitized else "car-tablet"
    }

    fun getServerUrl(context: Context): String =
        prefs(context).getString(KEY_SERVER_URL, "") ?: ""

    fun getApiKey(context: Context): String {
        val p = prefs(context)
        val enc = p.getString(KEY_API_KEY_ENC, null)
        val iv = p.getString(KEY_API_KEY_IV, null)
        if (!enc.isNullOrBlank() && !iv.isNullOrBlank()) {
            return decryptApiKey(enc, iv) ?: ""
        }

        // One-time transparent migration from legacy plaintext storage.
        val legacyPlaintext = p.getString(KEY_API_KEY, "") ?: ""
        if (legacyPlaintext.isNotBlank()) {
            val encrypted = encryptApiKey(legacyPlaintext)
            if (encrypted != null) {
                p.edit()
                    .putString(KEY_API_KEY_ENC, encrypted.first)
                    .putString(KEY_API_KEY_IV, encrypted.second)
                    .remove(KEY_API_KEY)
                    .apply()
            }
        }
        return legacyPlaintext
    }

    fun getEmail(context: Context): String =
        prefs(context).getString(KEY_EMAIL, "") ?: ""

    fun getDeviceId(context: Context): String {
        val stored = prefs(context).getString(KEY_DEVICE_ID, "") ?: ""
        return stored.ifBlank { defaultDeviceId() }
    }

    fun isTrackingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRACKING_ENABLED, false)

    fun setTrackingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRACKING_ENABLED, enabled).apply()
    }

    fun saveSession(
        context: Context,
        serverUrl: String,
        apiKey: String,
        email: String,
        deviceId: String,
        trackingEnabled: Boolean,
    ) {
        val trimmedKey = apiKey.trim()
        val editor = prefs(context).edit()
            .putString(KEY_SERVER_URL, normalizeServerUrl(serverUrl))
            .putString(KEY_EMAIL, email.trim())
            .putString(KEY_DEVICE_ID, deviceId.trim().ifBlank { defaultDeviceId() })
            .putBoolean(KEY_TRACKING_ENABLED, trackingEnabled)

        val encrypted = if (trimmedKey.isNotEmpty()) encryptApiKey(trimmedKey) else null
        if (encrypted != null) {
            editor
                .putString(KEY_API_KEY_ENC, encrypted.first)
                .putString(KEY_API_KEY_IV, encrypted.second)
                .remove(KEY_API_KEY)
        } else {
            editor
                .putString(KEY_API_KEY, trimmedKey)
                .remove(KEY_API_KEY_ENC)
                .remove(KEY_API_KEY_IV)
        }
        editor.apply()
    }

    fun clearSession(context: Context) {
        val existingServer = getServerUrl(context)
        val existingDevice = getDeviceId(context)
        prefs(context).edit()
            .clear()
            .putString(KEY_SERVER_URL, existingServer)
            .putString(KEY_DEVICE_ID, existingDevice)
            .putBoolean(KEY_TRACKING_ENABLED, false)
            .apply()
    }

    fun isConfigured(context: Context): Boolean =
        getServerUrl(context).isNotBlank() && getApiKey(context).isNotBlank()

    fun isConfiguredAndEnabled(context: Context): Boolean =
        isConfigured(context) && isTrackingEnabled(context)

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptApiKey(plaintext: String): Pair<String, String>? {
        return try {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val encB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            encB64 to ivB64
        } catch (_: Exception) {
            // Safe fallback if Android Keystore is unavailable in unusual environments or tests.
            null
        }
    }

    private fun decryptApiKey(encB64: String, ivB64: String): String? {
        return try {
            val ciphertext = Base64.decode(encB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
