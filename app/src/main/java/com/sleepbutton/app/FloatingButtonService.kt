package com.sleepbutton.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingButtonService : Service() {

    private lateinit var windowManager: WindowManager
    private val prefs: SharedPreferences by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private var floatView: View? = null
    private var dimmerView: View? = null
    private lateinit var floatParams: WindowManager.LayoutParams

    // Track touch for drag vs tap detection
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var previewResetRunnable: Runnable? = null

    // Last night/day state the schedule applied; null = schedule must (re)sync on next check.
    private var lastAutoAppliedNightState: Boolean? = null

    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = checkAutoSchedule()
    }

    companion object {
        const val CHANNEL_ID = "night_dimmer_channel"
        const val NOTIF_ID = 1

        const val PREFS_NAME = "sleep_button_prefs"
        const val KEY_DARKNESS = "dim_darkness"
        const val KEY_DIM_MODE = "dim_mode"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_AUTO_SCHEDULE = "auto_schedule"
        const val KEY_SUNSET_OFFSET = "sunset_offset_min"
        const val KEY_SUNRISE_OFFSET = "sunrise_offset_min"
        const val KEY_LATITUDE = "latitude"
        const val KEY_LONGITUDE = "longitude"
        private const val KEY_BUTTON_X = "button_x"
        private const val KEY_BUTTON_Y = "button_y"

        const val MIN_DARKNESS = 15
        const val MAX_DARKNESS = 95
        const val DEFAULT_DARKNESS = 75

        const val MODE_TOUCH_THROUGH = "touch_through"
        const val MODE_TAP_TO_WAKE = "tap_to_wake"

        const val ACTION_START = "com.sleepbutton.app.ACTION_START"
        const val ACTION_STOP = "com.sleepbutton.app.ACTION_STOP"
        const val ACTION_TOGGLE_DIM = "com.sleepbutton.app.ACTION_TOGGLE_DIM"
        const val ACTION_UPDATE_SETTINGS = "com.sleepbutton.app.ACTION_UPDATE_SETTINGS"
        const val ACTION_PREVIEW = "com.sleepbutton.app.ACTION_PREVIEW"

        const val EXTRA_PREVIEW_MS = "extra_preview_ms"

        var isRunning = false
            private set
        var isDimmed = false
            private set

        /** Called on the main thread whenever [isRunning] changes (service start/stop is async). */
        var onRunningChanged: (() -> Unit)? = null

        /** The location saved by "Use my location", or null to derive it from the timezone. */
        fun savedPosition(prefs: SharedPreferences): SeasonalSchedule.Position? =
            if (prefs.contains(KEY_LATITUDE) && prefs.contains(KEY_LONGITUDE)) {
                SeasonalSchedule.Position(
                    prefs.getFloat(KEY_LATITUDE, 0f).toDouble(),
                    prefs.getFloat(KEY_LONGITUDE, 0f).toDouble()
                )
            } else null

        fun intent(context: Context, action: String): Intent =
            Intent(context, FloatingButtonService::class.java).setAction(action)
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        onRunningChanged?.invoke()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        registerReceiver(timeTickReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        addFloatingButton()
        checkAutoSchedule()
    }

    private fun getDarknessPercent(): Int =
        prefs.getInt(KEY_DARKNESS, DEFAULT_DARKNESS).coerceIn(MIN_DARKNESS, MAX_DARKNESS)

    /**
     * Applies the schedule only when it crosses sunset/sunrise (or was just enabled / the service
     * just started), so manual toggles and settings changes in between are left alone.
     */
    private fun checkAutoSchedule() {
        if (!prefs.getBoolean(KEY_AUTO_SCHEDULE, false)) {
            lastAutoAppliedNightState = null
            return
        }
        val shouldBeNight = SeasonalSchedule.isNightTime(
            position = savedPosition(prefs),
            sunsetOffsetMin = prefs.getInt(KEY_SUNSET_OFFSET, 0),
            sunriseOffsetMin = prefs.getInt(KEY_SUNRISE_OFFSET, 0)
        )
        if (lastAutoAppliedNightState != shouldBeNight) {
            lastAutoAppliedNightState = shouldBeNight
            toggleDimmer(shouldBeNight)
        }
    }

    private fun addFloatingButton() {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_float_button, null)
        floatView = view

        floatParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Restore where the driver last parked the button (head units restart every ignition)
            x = prefs.getInt(KEY_BUTTON_X, 0)
            y = prefs.getInt(KEY_BUTTON_Y, 300)
        }

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = floatParams.x
                    initialY = floatParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (!isDragging && (abs(dx) > 10 || abs(dy) > 10)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        floatParams.x = initialX + dx
                        floatParams.y = initialY + dy
                        updateFloatLayout()
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        vibrate()
                        toggleDimmer()
                    } else {
                        snapToEdge()
                    }
                    true
                }

                else -> false
            }
        }

        try {
            windowManager.addView(view, floatParams)
        } catch (_: Exception) {
            floatView = null
            stopSelf()
        }
    }

    private fun updateFloatLayout() {
        try {
            floatView?.let { windowManager.updateViewLayout(it, floatParams) }
        } catch (_: Exception) {}
    }

    private fun toggleDimmer(targetState: Boolean? = null) {
        val newState = targetState ?: !isDimmed
        if (newState == isDimmed) return

        isDimmed = newState

        if (isDimmed) {
            showDimmerOverlay()
        } else {
            hideDimmerOverlay()
        }

        val iconRes = if (isDimmed) R.drawable.ic_sun else R.drawable.ic_sleep
        floatView?.findViewById<ImageView>(R.id.ivMoon)?.setImageResource(iconRes)
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    /** Adds the dimmer, or refreshes darkness and touch mode in place if it is already showing. */
    private fun showDimmerOverlay() {
        val isTouchThrough = prefs.getString(KEY_DIM_MODE, MODE_TOUCH_THROUGH) != MODE_TAP_TO_WAKE
        val color = Color.argb(getDarknessPercent() * 255 / 100, 0, 0, 0)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                    (if (isTouchThrough) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            dimmerView?.let {
                it.setBackgroundColor(color)
                windowManager.updateViewLayout(it, params)
                return
            }

            val dimmer = View(this).apply {
                setBackgroundColor(color)
                // Tap-to-wake: only ever fires in blackout mode, FLAG_NOT_TOUCHABLE swallows it otherwise
                setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) toggleDimmer(false)
                    true
                }
            }
            windowManager.addView(dimmer, params)
            dimmerView = dimmer

            // Re-add floatView so it stays on top of the dimmer
            floatView?.let { fv ->
                windowManager.removeView(fv)
                windowManager.addView(fv, floatParams)
            }
        } catch (_: Exception) {}
    }

    private fun hideDimmerOverlay() {
        cancelPreviewTimer()
        dimmerView?.let { dv ->
            try {
                windowManager.removeView(dv)
            } catch (_: Exception) {}
            dimmerView = null
        }
    }

    private fun applySettingsUpdate() {
        if (isDimmed) showDimmerOverlay()
        checkAutoSchedule()
    }

    private fun startPreview(durationMs: Long) {
        // Already dimmed for real (not by a running preview): nothing to show, and nothing to undo.
        if (isDimmed && previewResetRunnable == null) return

        cancelPreviewTimer()
        toggleDimmer(true)
        val reset = Runnable { toggleDimmer(false) }
        previewResetRunnable = reset
        mainHandler.postDelayed(reset, durationMs)
    }

    private fun cancelPreviewTimer() {
        previewResetRunnable?.let {
            mainHandler.removeCallbacks(it)
            previewResetRunnable = null
        }
    }

    private fun snapToEdge() {
        val screenWidth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            val point = android.graphics.Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(point)
            point.x
        }
        val buttonWidth = floatView?.width ?: 160

        val centerX = floatParams.x + buttonWidth / 2
        floatParams.x = if (centerX < screenWidth / 2) 0 else screenWidth - buttonWidth
        updateFloatLayout()

        prefs.edit().putInt(KEY_BUTTON_X, floatParams.x).putInt(KEY_BUTTON_Y, floatParams.y).apply()
    }

    private fun vibrate() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getService(
            this, 1, intent(this, ACTION_TOGGLE_DIM), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2, intent(this, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (isDimmed) {
            getString(R.string.notif_text_on) + " (${getDarknessPercent()}%)"
        } else {
            getString(R.string.notif_text_off)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_sleep)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notif_action_toggle), toggleIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_desc)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_TOGGLE_DIM -> {
                vibrate()
                toggleDimmer()
            }
            ACTION_UPDATE_SETTINGS -> applySettingsUpdate()
            ACTION_PREVIEW -> startPreview(intent.getLongExtra(EXTRA_PREVIEW_MS, 3000L))
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(timeTickReceiver)
        } catch (_: Exception) {}
        hideDimmerOverlay()
        floatView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
            floatView = null
        }
        // Static state must not outlive the service, or the next start believes it is still dimmed
        isDimmed = false
        isRunning = false
        onRunningChanged?.invoke()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
