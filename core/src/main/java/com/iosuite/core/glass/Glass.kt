package com.iosuite.core.glass

import android.content.Context
import android.os.PowerManager
import android.provider.Settings

object Glass {
    const val QUALITY_FULL = 0
    const val QUALITY_LIGHT = 1
    const val QUALITY_FLAT = 2

    @Volatile var quality: Int = QUALITY_LIGHT
        private set

    @Volatile var epoch: Int = 0
        private set

    @Volatile private var powerSave = false
    @Volatile private var highContrast = false

    fun init(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        powerSave = pm?.isPowerSaveMode == true
        highContrast = Settings.Secure.getInt(context.contentResolver, "high_text_contrast_enabled", 0) == 1
        epoch++
    }

    fun setQuality(value: Int) {
        if (quality != value) {
            quality = value
            epoch++
        }
    }

    fun liveBlur(): Boolean = quality != QUALITY_FLAT && !powerSave && !highContrast
}
