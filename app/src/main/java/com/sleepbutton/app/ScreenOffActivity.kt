package com.sleepbutton.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Legacy activity stub that safely forwards to FloatingButtonService toggle
 * without modifying hardware backlight or blocking touch input.
 */
class ScreenOffActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val serviceIntent = Intent(this, FloatingButtonService::class.java).apply {
            action = FloatingButtonService.ACTION_TOGGLE_DIM
        }
        startService(serviceIntent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
