package com.sleepbutton.app

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var btnOverlay: Button
    private lateinit var btnAccessibility: Button
    private lateinit var btnToggle: Button
    private lateinit var tvStatus: TextView

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshUi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnOverlay = findViewById(R.id.btnOverlayPermission)
        btnAccessibility = findViewById(R.id.btnAccessibilityPermission)
        btnToggle = findViewById(R.id.btnToggleService)
        tvStatus = findViewById(R.id.tvStatus)

        btnOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
        }

        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnToggle.setOnClickListener {
            if (FloatingButtonService.isRunning) {
                stopService(Intent(this, FloatingButtonService::class.java))
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(Intent(this, FloatingButtonService::class.java))
                } else {
                    startService(Intent(this, FloatingButtonService::class.java))
                }
            }
            refreshUi()
        }

        // Request POST_NOTIFICATIONS for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAccessibility = isAccessibilityEnabled()
        val allGranted = hasOverlay && hasAccessibility

        btnOverlay.text = if (hasOverlay) getString(R.string.granted) else getString(R.string.grant)
        btnOverlay.isEnabled = !hasOverlay
        btnOverlay.backgroundTintList = getColorStateList(
            if (hasOverlay) android.R.color.holo_green_dark else R.color.colorAccent
        )

        btnAccessibility.text = if (hasAccessibility) getString(R.string.granted) else getString(R.string.grant)
        btnAccessibility.isEnabled = !hasAccessibility
        btnAccessibility.backgroundTintList = getColorStateList(
            if (hasAccessibility) android.R.color.holo_green_dark else R.color.colorAccent
        )

        btnToggle.isEnabled = allGranted
        tvStatus.text = if (allGranted)
            getString(R.string.status_ready)
        else
            getString(R.string.status_missing)

        if (FloatingButtonService.isRunning) {
            btnToggle.text = getString(R.string.btn_stop)
            btnToggle.backgroundTintList = getColorStateList(android.R.color.holo_red_dark)
        } else {
            btnToggle.text = getString(R.string.btn_start)
            btnToggle.backgroundTintList = getColorStateList(R.color.colorAccent)
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val services = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        return services.any { it.resolveInfo.serviceInfo.packageName == packageName }
    }
}
