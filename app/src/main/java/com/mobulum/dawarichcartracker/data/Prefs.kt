package com.mobulum.dawarichcartracker.data

import android.content.Context
import android.os.Build

object Prefs {
    private const val PREFS_NAME = "dawarich_car_tracker_prefs"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_EMAIL = "email"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_TRACKING_ENABLED = "tracking_enabled"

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

    fun getApiKey(context: Context): String =
        prefs(context).getString(KEY_API_KEY, "") ?: ""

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
        prefs(context).edit()
            .putString(KEY_SERVER_URL, normalizeServerUrl(serverUrl))
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_EMAIL, email.trim())
            .putString(KEY_DEVICE_ID, deviceId.trim().ifBlank { defaultDeviceId() })
            .putBoolean(KEY_TRACKING_ENABLED, trackingEnabled)
            .apply()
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
}
