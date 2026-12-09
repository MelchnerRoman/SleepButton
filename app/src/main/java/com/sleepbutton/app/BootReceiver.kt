package com.sleepbutton.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Auto-starts the floating dimmer button after boot, if overlay permission is granted.
 *
 * Also listens for QUICKBOOT_POWERON: many cheap MediaTek-based car head units don't do a full
 * Linux reboot on an ignition cycle, they suspend/resume, and fire this instead of (or in
 * addition to) BOOT_COMPLETED.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != ACTION_QUICKBOOT_POWERON
        ) return

        val prefs = context.getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
        val autoStart = prefs.getBoolean(FloatingButtonService.KEY_AUTO_START, true)
        if (!autoStart) return

        if (!PermissionUtils.hasOverlayPermission(context)) return

        val serviceIntent = Intent(context, FloatingButtonService::class.java).apply {
            action = FloatingButtonService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    }
}
