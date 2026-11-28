package com.iosuite.core

import android.app.Activity
import android.os.Build
import android.view.Display

object SmoothDisplay {
    fun apply(activity: Activity) {
        runCatching {
            val display: Display = (if (Build.VERSION.SDK_INT >= 30) activity.display else null) ?: return
            val current = display.mode
            val best = display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .map { it.refreshRate }
                .filter { it <= 91f }
                .maxOrNull() ?: return
            if (best <= current.refreshRate + 1f) return
            val lp = activity.window.attributes
            lp.preferredRefreshRate = best
            activity.window.attributes = lp
        }
    }
}
