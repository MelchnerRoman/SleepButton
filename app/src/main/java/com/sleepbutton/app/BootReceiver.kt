package com.sleepbutton.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Auto-starts the floating dimmer button after boot, if overlay permission is granted.
 *
 * Also listens for QUICKBOOT_POWERON: many cheap MediaTek-based car head units don't do a full
 * Linux reboot on an ignition cycle, they suspend/resume, and fire this instead of (or in
 * addition to) BOOT_COMPLETED.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.QUICKBOOT_POWERON"
        ) return

        val prefs = context.getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(FloatingButtonService.KEY_AUTO_START, true)) return
        if (!Settings.canDrawOverlays(context)) return

        context.startForegroundService(
            FloatingButtonService.intent(context, FloatingButtonService.ACTION_START)
        )
    }
}
