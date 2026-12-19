package com.iosuite.core

import android.app.ActivityManager
import android.content.Context

object Tier {
    @Volatile
    private var cached = -1

    fun low(context: Context): Boolean {
        val c = cached
        if (c >= 0) return c == 1
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val weak = am?.isLowRamDevice == true ||
            (am?.memoryClass ?: 256) <= 128 ||
            Runtime.getRuntime().availableProcessors() <= 4
        cached = if (weak) 1 else 0
        return weak
    }
}
