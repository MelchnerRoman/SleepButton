package com.sleepbutton.app

import android.content.Context
import android.provider.Settings

object PermissionUtils {

    fun hasOverlayPermission(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isReady(context: Context): Boolean = hasOverlayPermission(context)
}
