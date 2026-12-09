package com.sleepbutton.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var btnOverlay: Button
    private lateinit var tvDarknessValue: TextView
    private lateinit var sbDarkness: SeekBar
    private lateinit var btnPreset50: Button
    private lateinit var btnPreset75: Button
    private lateinit var btnPreset90: Button
    private lateinit var rgDimMode: RadioGroup
    private lateinit var rbTouchThrough: RadioButton
    private lateinit var rbTapToWake: RadioButton
    private lateinit var cbAutoSchedule: CheckBox
    private lateinit var tvScheduleInfo: TextView
    private lateinit var cbAutoStart: CheckBox
    private lateinit var btnPreview: Button
    private lateinit var tvStatus: TextView
    private lateinit var btnToggleService: Button

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshUi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnOverlay = findViewById(R.id.btnOverlayPermission)
        tvDarknessValue = findViewById(R.id.tvDarknessValue)
        sbDarkness = findViewById(R.id.sbDarkness)
        btnPreset50 = findViewById(R.id.btnPreset50)
        btnPreset75 = findViewById(R.id.btnPreset75)
        btnPreset90 = findViewById(R.id.btnPreset90)
        rgDimMode = findViewById(R.id.rgDimMode)
        rbTouchThrough = findViewById(R.id.rbTouchThrough)
        rbTapToWake = findViewById(R.id.rbTapToWake)
        cbAutoSchedule = findViewById(R.id.cbAutoSchedule)
        tvScheduleInfo = findViewById(R.id.tvScheduleInfo)
        cbAutoStart = findViewById(R.id.cbAutoStart)
        btnPreview = findViewById(R.id.btnPreview)
        tvStatus = findViewById(R.id.tvStatus)
        btnToggleService = findViewById(R.id.btnToggleService)

        loadSavedPreferences()
        setupListeners()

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

    private fun loadSavedPreferences() {
        val prefs = getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)

        val darkness = prefs.getInt(FloatingButtonService.KEY_DARKNESS, 75).coerceIn(15, 95)
        sbDarkness.progress = darkness
        updateDarknessDisplay(darkness)

        val mode = prefs.getString(
            FloatingButtonService.KEY_DIM_MODE,
            FloatingButtonService.MODE_TOUCH_THROUGH
        ) ?: FloatingButtonService.MODE_TOUCH_THROUGH

        if (mode == FloatingButtonService.MODE_TAP_TO_WAKE) {
            rbTapToWake.isChecked = true
        } else {
            rbTouchThrough.isChecked = true
        }

        val autoSchedule = prefs.getBoolean(FloatingButtonService.KEY_AUTO_SCHEDULE, false)
        cbAutoSchedule.isChecked = autoSchedule
        updateScheduleDisplay()

        val autoStart = prefs.getBoolean(FloatingButtonService.KEY_AUTO_START, true)
        cbAutoStart.isChecked = autoStart
    }

    private fun setupListeners() {
        btnOverlay.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        sbDarkness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(15, 95)
                if (clamped != progress) {
                    seekBar?.progress = clamped
                    return
                }
                updateDarknessDisplay(clamped)
                saveDarkness(clamped)
                notifyServiceSettingsChanged()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnPreset50.setOnClickListener { setDarknessLevel(50) }
        btnPreset75.setOnClickListener { setDarknessLevel(75) }
        btnPreset90.setOnClickListener { setDarknessLevel(90) }

        rgDimMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = if (checkedId == R.id.rbTapToWake) {
                FloatingButtonService.MODE_TAP_TO_WAKE
            } else {
                FloatingButtonService.MODE_TOUCH_THROUGH
            }
            val prefs = getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(FloatingButtonService.KEY_DIM_MODE, mode).apply()
            notifyServiceSettingsChanged()
        }

        cbAutoSchedule.setOnCheckedChangeListener { _, isChecked ->
            val prefs = getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(FloatingButtonService.KEY_AUTO_SCHEDULE, isChecked).apply()
            updateScheduleDisplay()
            notifyServiceSettingsChanged()
        }

        cbAutoStart.setOnCheckedChangeListener { _, isChecked ->
            val prefs = getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(FloatingButtonService.KEY_AUTO_START, isChecked).apply()
        }

        btnPreview.setOnClickListener {
            if (!PermissionUtils.hasOverlayPermission(this)) {
                btnOverlay.performClick()
                return@setOnClickListener
            }
            val serviceIntent = Intent(this, FloatingButtonService::class.java).apply {
                action = FloatingButtonService.ACTION_PREVIEW
                putExtra(FloatingButtonService.EXTRA_PREVIEW_MS, 3000L)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            refreshUi()
        }

        btnToggleService.setOnClickListener {
            if (FloatingButtonService.isRunning) {
                stopService(Intent(this, FloatingButtonService::class.java))
            } else {
                val serviceIntent = Intent(this, FloatingButtonService::class.java).apply {
                    action = FloatingButtonService.ACTION_START
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
            }
            refreshUi()
        }
    }

    private fun setDarknessLevel(percent: Int) {
        sbDarkness.progress = percent
        updateDarknessDisplay(percent)
        saveDarkness(percent)
        notifyServiceSettingsChanged()
    }

    private fun updateDarknessDisplay(percent: Int) {
        val label = when {
            percent <= 55 -> "$percent% (Mild)"
            percent in 56..80 -> "$percent% (Night Drive - Recommended)"
            else -> "$percent% (Deep Dark)"
        }
        tvDarknessValue.text = label

        // Highlight active preset
        btnPreset50.backgroundTintList = getColorStateList(
            if (percent == 50) R.color.colorAccent else R.color.button_bg
        )
        btnPreset50.setTextColor(if (percent == 50) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())

        btnPreset75.backgroundTintList = getColorStateList(
            if (percent == 75) R.color.colorAccent else R.color.button_bg
        )
        btnPreset75.setTextColor(if (percent == 75) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())

        btnPreset90.backgroundTintList = getColorStateList(
            if (percent == 90) R.color.colorAccent else R.color.button_bg
        )
        btnPreset90.setTextColor(if (percent == 90) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
    }

    private fun updateScheduleDisplay() {
        tvScheduleInfo.text = SeasonalSchedule.getScheduleDescription()
    }

    private fun saveDarkness(percent: Int) {
        val prefs = getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(FloatingButtonService.KEY_DARKNESS, percent).apply()
    }

    private fun notifyServiceSettingsChanged() {
        if (FloatingButtonService.isRunning) {
            val intent = Intent(this, FloatingButtonService::class.java).apply {
                action = FloatingButtonService.ACTION_UPDATE_SETTINGS
            }
            startService(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        updateScheduleDisplay()
        refreshUi()
    }

    private fun refreshUi() {
        val hasOverlay = PermissionUtils.hasOverlayPermission(this)

        // Overlay status
        btnOverlay.text = if (hasOverlay) getString(R.string.granted) else getString(R.string.grant)
        btnOverlay.isEnabled = !hasOverlay
        btnOverlay.backgroundTintList = getColorStateList(
            if (hasOverlay) android.R.color.holo_green_dark else R.color.colorAccent
        )

        // Toggle button & status text
        btnToggleService.isEnabled = hasOverlay
        btnPreview.isEnabled = hasOverlay
        tvStatus.text = if (hasOverlay)
            getString(R.string.status_ready)
        else
            getString(R.string.status_missing)

        if (FloatingButtonService.isRunning) {
            btnToggleService.text = getString(R.string.btn_stop)
            btnToggleService.backgroundTintList = getColorStateList(android.R.color.holo_red_dark)
        } else {
            btnToggleService.text = getString(R.string.btn_start)
            btnToggleService.backgroundTintList = getColorStateList(R.color.colorAccent)
        }
    }
}
