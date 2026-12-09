package com.sleepbutton.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional legacy accessibility service stub kept for backward compatibility.
 * Dimming is now performed purely via WindowManager overlays without system lock,
 * keeping the radio running and touch digitizer fully responsive.
 */
class LockScreenService : AccessibilityService() {

    companion object {
        fun executeSleep(context: Context) {
            val intent = Intent(context, FloatingButtonService::class.java).apply {
                action = FloatingButtonService.ACTION_TOGGLE_DIM
            }
            context.startService(intent)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}
