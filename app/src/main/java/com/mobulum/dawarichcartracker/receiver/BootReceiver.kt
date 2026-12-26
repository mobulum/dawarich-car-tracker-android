package com.mobulum.dawarichcartracker.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mobulum.dawarichcartracker.data.Prefs
import com.mobulum.dawarichcartracker.service.TrackingService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return
        if (!Prefs.isConfiguredAndEnabled(context)) return
        if (!TrackingService.hasLocationPermission(context)) return

        try {
            TrackingService.start(context)
        } catch (_: SecurityException) {
            // Android may restrict background foreground-service start if permissions were revoked.
        } catch (_: IllegalStateException) {
            // Ignored when OS blocks foreground service launch from background.
        }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
        )
    }
}
