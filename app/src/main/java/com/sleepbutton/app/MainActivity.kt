package com.sleepbutton.app

import android.Manifest
import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.widget.Toast
import androidx.core.location.LocationManagerCompat
import kotlin.math.roundToInt
import android.content.Context
import android.content.SharedPreferences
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

    private companion object {
        const val OFFSET_STEP_MIN = 15
    }

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences(FloatingButtonService.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private lateinit var btnOverlay: Button
    private lateinit var tvDarknessValue: TextView
    private lateinit var sbDarkness: SeekBar
    private lateinit var presetButtons: Map<Int, Button>
    private lateinit var cbAutoSchedule: CheckBox
    private lateinit var tvScheduleInfo: TextView
    private lateinit var cbAutoStart: CheckBox
    private lateinit var btnPreview: Button
    private lateinit var tvStatus: TextView
    private lateinit var btnToggleService: Button

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshUi() }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) fetchLocation() else toast(R.string.location_failed)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnOverlay = findViewById(R.id.btnOverlayPermission)
        tvDarknessValue = findViewById(R.id.tvDarknessValue)
        sbDarkness = findViewById(R.id.sbDarkness)
        presetButtons = mapOf(
            50 to findViewById(R.id.btnPreset50),
            75 to findViewById(R.id.btnPreset75),
            90 to findViewById(R.id.btnPreset90)
        )
        cbAutoSchedule = findViewById(R.id.cbAutoSchedule)
        tvScheduleInfo = findViewById(R.id.tvScheduleInfo)
        cbAutoStart = findViewById(R.id.cbAutoStart)
        btnPreview = findViewById(R.id.btnPreview)
        tvStatus = findViewById(R.id.tvStatus)
        btnToggleService = findViewById(R.id.btnToggleService)

        loadSavedPreferences()
        setupListeners()
        setupOffsetBar(R.id.sbSunsetOffset, R.id.tvSunsetOffset,
            FloatingButtonService.KEY_SUNSET_OFFSET, R.string.sunset_offset_label)
        setupOffsetBar(R.id.sbSunriseOffset, R.id.tvSunriseOffset,
            FloatingButtonService.KEY_SUNRISE_OFFSET, R.string.sunrise_offset_label)

        // Request POST_NOTIFICATIONS for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun loadSavedPreferences() {
        val darkness = prefs.getInt(FloatingButtonService.KEY_DARKNESS, FloatingButtonService.DEFAULT_DARKNESS)
            .coerceIn(FloatingButtonService.MIN_DARKNESS, FloatingButtonService.MAX_DARKNESS)
        sbDarkness.progress = darkness
        updateDarknessDisplay(darkness)

        val mode = prefs.getString(FloatingButtonService.KEY_DIM_MODE, FloatingButtonService.MODE_TOUCH_THROUGH)
        val checkedId = if (mode == FloatingButtonService.MODE_TAP_TO_WAKE) R.id.rbTapToWake else R.id.rbTouchThrough
        findViewById<RadioButton>(checkedId).isChecked = true

        cbAutoSchedule.isChecked = prefs.getBoolean(FloatingButtonService.KEY_AUTO_SCHEDULE, false)
        cbAutoStart.isChecked = prefs.getBoolean(FloatingButtonService.KEY_AUTO_START, true)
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

        // Fires for both drags and preset buttons (which just set progress)
        sbDarkness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateDarknessDisplay(progress)
                prefs.edit().putInt(FloatingButtonService.KEY_DARKNESS, progress).apply()
                notifyServiceSettingsChanged()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        presetButtons.forEach { (percent, button) ->
            button.setOnClickListener { sbDarkness.progress = percent }
        }

        findViewById<RadioGroup>(R.id.rgDimMode).setOnCheckedChangeListener { _, checkedId ->
            val mode = if (checkedId == R.id.rbTapToWake) {
                FloatingButtonService.MODE_TAP_TO_WAKE
            } else {
                FloatingButtonService.MODE_TOUCH_THROUGH
            }
            prefs.edit().putString(FloatingButtonService.KEY_DIM_MODE, mode).apply()
            notifyServiceSettingsChanged()
        }

        cbAutoSchedule.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(FloatingButtonService.KEY_AUTO_SCHEDULE, isChecked).apply()
            notifyServiceSettingsChanged()
        }

        findViewById<Button>(R.id.btnUseLocation).setOnClickListener {
            // Asked together so Android 12+ can offer the precise/approximate choice
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }

        cbAutoStart.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(FloatingButtonService.KEY_AUTO_START, isChecked).apply()
        }

        btnPreview.setOnClickListener {
            startForegroundService(
                FloatingButtonService.intent(this, FloatingButtonService.ACTION_PREVIEW)
                    .putExtra(FloatingButtonService.EXTRA_PREVIEW_MS, 3000L)
            )
        }

        btnToggleService.setOnClickListener {
            if (FloatingButtonService.isRunning) {
                stopService(Intent(this, FloatingButtonService::class.java))
            } else {
                startForegroundService(
                    FloatingButtonService.intent(this, FloatingButtonService.ACTION_START)
                )
            }
        }
    }

    /**
     * One-time lookup while the settings screen is open: the newest last-known fix if there is
     * one (a stale fix is fine, sun times barely move over a few km), otherwise a fresh one.
     */
    @SuppressLint("MissingPermission") // only called from the permission result callback
    private fun fetchLocation() {
        val locationManager = getSystemService(LocationManager::class.java)
        try {
            val providers = locationManager.getProviders(true)
            val lastKnown = providers.mapNotNull { locationManager.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
            if (lastKnown != null) return saveLocation(lastKnown)

            val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .firstOrNull { it in providers } ?: return toast(R.string.location_failed)
            toast(R.string.location_searching)
            LocationManagerCompat.getCurrentLocation(
                locationManager, provider, null, ContextCompat.getMainExecutor(this)
            ) { location ->
                if (location != null) saveLocation(location) else toast(R.string.location_failed)
            }
        } catch (_: SecurityException) {
            toast(R.string.location_failed)
        }
    }

    private fun saveLocation(location: Location) {
        // Stored to 0.1° (~11 km): plenty for sun times, and no precise position kept on disk
        prefs.edit()
            .putFloat(FloatingButtonService.KEY_LATITUDE, (location.latitude * 10).roundToInt() / 10f)
            .putFloat(FloatingButtonService.KEY_LONGITUDE, (location.longitude * 10).roundToInt() / 10f)
            .apply()
        toast(R.string.location_saved)
        refreshUi()
        notifyServiceSettingsChanged()
    }

    private fun toast(messageRes: Int) = Toast.makeText(this, messageRes, Toast.LENGTH_LONG).show()

    /** Sunset/sunrise calibration slider: 15-minute steps, stored in prefs as minutes. */
    private fun setupOffsetBar(seekBarId: Int, labelId: Int, key: String, labelRes: Int) {
        val label = findViewById<TextView>(labelId)
        fun show(minutes: Int) {
            label.text = getString(
                labelRes,
                if (minutes == 0) "no shift" else "%+d min".format(minutes)
            )
        }
        val seekBar = findViewById<SeekBar>(seekBarId)
        val saved = prefs.getInt(key, 0)
        seekBar.progress = saved / OFFSET_STEP_MIN
        show(saved)
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val minutes = progress * OFFSET_STEP_MIN
                show(minutes)
                prefs.edit().putInt(key, minutes).apply()
                refreshUi()
                notifyServiceSettingsChanged()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateDarknessDisplay(percent: Int) {
        tvDarknessValue.text = when {
            percent <= 55 -> "$percent% (Mild)"
            percent <= 80 -> "$percent% (Night Drive - Recommended)"
            else -> "$percent% (Deep Dark)"
        }

        // Highlight active preset
        presetButtons.forEach { (preset, button) ->
            val active = percent == preset
            button.backgroundTintList = getColorStateList(if (active) R.color.colorAccent else R.color.button_bg)
            button.setTextColor(if (active) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        }
    }

    private fun notifyServiceSettingsChanged() {
        if (FloatingButtonService.isRunning) {
            startService(FloatingButtonService.intent(this, FloatingButtonService.ACTION_UPDATE_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()
        // Service start/stop completes asynchronously, so let it tell us when the state flips
        FloatingButtonService.onRunningChanged = ::refreshUi
        refreshUi()
    }

    override fun onPause() {
        FloatingButtonService.onRunningChanged = null
        super.onPause()
    }

    private fun refreshUi() {
        val hasOverlay = Settings.canDrawOverlays(this)

        tvScheduleInfo.text = SeasonalSchedule.getScheduleDescription(
            position = FloatingButtonService.savedPosition(prefs),
            sunsetOffsetMin = prefs.getInt(FloatingButtonService.KEY_SUNSET_OFFSET, 0),
            sunriseOffsetMin = prefs.getInt(FloatingButtonService.KEY_SUNRISE_OFFSET, 0)
        )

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
