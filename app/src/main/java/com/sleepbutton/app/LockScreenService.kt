package com.sleepbutton.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Minimal accessibility service whose sole job is to call
 * performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) when asked.
 *
 * No events are consumed; no user data is read.
 */
class LockScreenService : AccessibilityService() {

    companion object {
        private var instance: LockScreenService? = null

        fun isRunning(): Boolean = instance != null

        /** Called by FloatingButtonService when the button is tapped. */
        fun lockScreen(): Boolean {
            val svc = instance ?: return false
            return svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // We don't need any events – intentionally empty
    }

    override fun onInterrupt() {
        // Required override – nothing to interrupt
    }
}
