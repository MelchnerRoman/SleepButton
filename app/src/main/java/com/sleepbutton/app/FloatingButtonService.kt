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

    private var lastAutoAppliedNightState: Boolean? = null

    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    checkAutoSchedule(isScheduledTick = true)
                }
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "night_dimmer_channel"
        const val NOTIF_ID = 1

        const val PREFS_NAME = "sleep_button_prefs"
        const val KEY_DARKNESS = "dim_darkness"
        const val KEY_DIM_MODE = "dim_mode"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_AUTO_SCHEDULE = "auto_schedule"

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
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        registerTimeReceiver()
        addFloatingButton()
        checkAutoSchedule(isScheduledTick = false)
    }

    private fun registerTimeReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        registerReceiver(timeTickReceiver, filter)
    }

    private fun getDarknessPercent(): Int {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_DARKNESS, 75).coerceIn(10, 95)
    }

    private fun getDimMode(): String {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_DIM_MODE, MODE_TOUCH_THROUGH) ?: MODE_TOUCH_THROUGH
    }

    private fun isAutoScheduleEnabled(): Boolean {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_SCHEDULE, false)
    }

    private fun checkAutoSchedule(isScheduledTick: Boolean) {
        if (!isAutoScheduleEnabled()) return

        val shouldBeNight = SeasonalSchedule.isNightTime()
        if (!isScheduledTick) {
            lastAutoAppliedNightState = shouldBeNight
            if (shouldBeNight != isDimmed) {
                toggleDimmer(shouldBeNight)
            }
        } else {
            // On minute ticks, only toggle when schedule crosses sunset/sunrise threshold
            if (lastAutoAppliedNightState != shouldBeNight) {
                lastAutoAppliedNightState = shouldBeNight
                toggleDimmer(shouldBeNight)
            }
        }
    }

    private fun addFloatingButton() {
        val inflater = LayoutInflater.from(this)
        floatView = inflater.inflate(R.layout.layout_float_button, null)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        floatParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 300
        }

        floatView?.setOnTouchListener { view, event ->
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
                        try {
                            windowManager.updateViewLayout(view, floatParams)
                        } catch (_: Exception) {}
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        // TAP → toggle night dimmer!
                        vibrate()
                        toggleDimmer()
                    } else {
                        snapToEdge(floatParams)
                    }
                    true
                }

                else -> false
            }
        }

        try {
            windowManager.addView(floatView, floatParams)
        } catch (_: Exception) {
            floatView = null
            stopSelf()
        }
    }

    fun toggleDimmer(targetState: Boolean? = null) {
        val newState = targetState ?: !isDimmed
        if (newState == isDimmed) return

        isDimmed = newState

        if (isDimmed) {
            showDimmerOverlay()
        } else {
            hideDimmerOverlay()
        }

        updateButtonIcon()
        updateNotification()
    }

    private fun showDimmerOverlay() {
        val darkness = getDarknessPercent()
        val mode = getDimMode()
        val isTouchThrough = (mode == MODE_TOUCH_THROUGH)

        val alpha = ((darkness / 100f) * 255).toInt().coerceIn(0, 255)
        val dimmer = View(this).apply {
            setBackgroundColor(Color.argb(alpha, 0, 0, 0))
        }

        if (!isTouchThrough) {
            // Screen Blackout / Tap to wake mode:
            // Tapping anywhere immediately removes the dimmer and restores brightness!
            dimmer.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    toggleDimmer(false)
                }
                true
            }
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                (if (isTouchThrough) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)

        val dimmerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.MATCH_PARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            // Remove previous dimmer if any
            dimmerView?.let { windowManager.removeView(it) }
            dimmerView = dimmer
            windowManager.addView(dimmer, dimmerParams)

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

    private fun updateButtonIcon() {
        val iconRes = if (isDimmed) R.drawable.ic_sun else R.drawable.ic_sleep
        floatView?.findViewById<ImageView>(R.id.ivMoon)?.setImageResource(iconRes)
    }

    private fun applySettingsUpdate() {
        if (isDimmed && dimmerView != null) {
            // If already dimmed, refresh opacity and touch-through flag immediately
            val darkness = getDarknessPercent()
            val alpha = ((darkness / 100f) * 255).toInt().coerceIn(0, 255)
            dimmerView?.setBackgroundColor(Color.argb(alpha, 0, 0, 0))

            val mode = getDimMode()
            val isTouchThrough = (mode == MODE_TOUCH_THROUGH)

            if (isTouchThrough) {
                dimmerView?.setOnTouchListener(null)
            } else {
                dimmerView?.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        toggleDimmer(false)
                    }
                    true
                }
            }

            showDimmerOverlay()
        }

        checkAutoSchedule(isScheduledTick = false)
    }

    private fun startPreview(durationMs: Long) {
        cancelPreviewTimer()
        toggleDimmer(true)
        val reset = Runnable {
            toggleDimmer(false)
        }
        previewResetRunnable = reset
        mainHandler.postDelayed(reset, durationMs)
    }

    private fun cancelPreviewTimer() {
        previewResetRunnable?.let {
            mainHandler.removeCallbacks(it)
            previewResetRunnable = null
        }
    }

    private fun snapToEdge(params: WindowManager.LayoutParams) {
        val screenWidth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            val point = android.graphics.Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(point)
            point.x
        }
        val buttonWidth = floatView?.width ?: 160

        val centerX = params.x + buttonWidth / 2
        params.x = if (centerX < screenWidth / 2) 0 else screenWidth - buttonWidth

        floatView?.let {
            try {
                windowManager.updateViewLayout(it, params)
            } catch (_: Exception) {}
        }
    }

    private fun vibrate() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(40)
                }
            }
        } catch (_: Exception) {}
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getService(
            this, 1,
            Intent(this, FloatingButtonService::class.java).apply {
                action = ACTION_TOGGLE_DIM
            },
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, FloatingButtonService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_IMMUTABLE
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

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIF_ID, buildNotification())
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_desc)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
            }
            ACTION_TOGGLE_DIM -> {
                vibrate()
                toggleDimmer()
            }
            ACTION_UPDATE_SETTINGS -> {
                applySettingsUpdate()
            }
            ACTION_PREVIEW -> {
                val duration = intent.getLongExtra(EXTRA_PREVIEW_MS, 3000L)
                startPreview(duration)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        try {
            unregisterReceiver(timeTickReceiver)
        } catch (_: Exception) {}
        cancelPreviewTimer()
        hideDimmerOverlay()
        floatView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
            floatView = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
