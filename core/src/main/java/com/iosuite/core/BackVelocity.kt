package com.iosuite.core

class BackVelocity(start: Float) {
    private var last = start
    private var at = System.nanoTime()

    var value = 0f
        private set

    fun update(progress: Float) {
        val now = System.nanoTime()
        val dt = (now - at) / 1_000_000_000f
        if (dt > 0f) value = value * 0.4f + ((progress - last) / dt) * 0.6f
        last = progress
        at = now
    }
}
