package com.iosuite.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableFloatStateOf

object SuiteGlass {
    private const val FILE = "iosuite_glass"
    private const val KEY = "clarity"
    private const val DEFAULT = 0.45f
    private const val SEND_DELAY_MS = 180L

    private val state = mutableFloatStateOf(DEFAULT)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var loaded = false
    private var pending: Runnable? = null

    val clarity: Float get() = state.floatValue

    fun factor(): Float = 0.35f + clarity * 1.45f

    fun init(context: Context, legacy: Float = DEFAULT) {
        if (loaded) return
        loaded = true
        val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val v = if (sp.contains(KEY)) sp.getFloat(KEY, DEFAULT) else legacy
        state.floatValue = v.coerceIn(0f, 1f)
    }

    fun apply(context: Context, value: Float) {
        val v = value.coerceIn(0f, 1f)
        loaded = true
        state.floatValue = v
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(KEY, v).apply()
    }

    fun set(context: Context, value: Float) {
        val app = context.applicationContext
        val v = value.coerceIn(0f, 1f)
        loaded = true
        state.floatValue = v
        pending?.let { main.removeCallbacks(it) }
        val r = Runnable {
            app.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(KEY, v).apply()
            Thread { SuiteBridge.notifyGlass(app, v) }.start()
        }
        pending = r
        main.postDelayed(r, SEND_DELAY_MS)
    }
}
