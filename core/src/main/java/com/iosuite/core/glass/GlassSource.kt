package com.iosuite.core.glass

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout

class GlassSource @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    internal val node: RenderNode? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RenderNode("glass-source") else null

    private var dirty = true
    private var recordedEpoch = -1

    internal fun ground(): Int = (background as? android.graphics.drawable.ColorDrawable)?.color ?: 0

    override fun onDescendantInvalidated(child: View, target: View) {
        dirty = true
        super.onDescendantInvalidated(child, target)
    }

    override fun invalidate() {
        dirty = true
        super.invalidate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) dirty = true
    }

    override fun dispatchDraw(canvas: Canvas) {
        val n = node
        if (n == null || width <= 0 || height <= 0 || !canvas.isHardwareAccelerated || !Glass.liveBlur()) {
            super.dispatchDraw(canvas)
            return
        }
        val resized = n.width != width || n.height != height
        if (dirty || resized || recordedEpoch != Glass.epoch) {
            dirty = false
            recordedEpoch = Glass.epoch
            n.setPosition(0, 0, width, height)
            val recording = n.beginRecording()
            try {
                super.dispatchDraw(recording)
            } finally {
                n.endRecording()
            }
        }
        canvas.drawRenderNode(n)
    }
}
