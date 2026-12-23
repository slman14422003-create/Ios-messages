package com.iosuite.core.glass

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver

class GlassView(context: Context) : View(context) {

    var source: GlassSource? = null
        set(value) {
            if (field !== value) {
                field = value
                lastX = Int.MIN_VALUE
                invalidate()
            }
        }

    var tint: Int = 0x66121212
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var corner: Float = 24f * resources.displayMetrics.density
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                rebuildRim()
                invalidateOutline()
                invalidate()
            }
        }

    var blurDp: Float = 4f
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                invalidate()
            }
        }

    var liquid: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private val node: RenderNode? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RenderNode("glass") else null
    private val tintPaint = Paint()
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) blendMode = BlendMode.PLUS
    }
    private val rimRect = RectF()
    private val loc = IntArray(2)
    private val srcLoc = IntArray(2)
    private var lastX = Int.MIN_VALUE
    private var lastY = 0
    private var lastSrcX = 0
    private var lastSrcY = 0
    private var effectDirty = true
    private var effectEpoch = -1
    private var lens: Any? = null
    private var lensQuality = -1
    private var highlight: Any? = null

    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (source != null && isShown) {
            getLocationInWindow(loc)
            source?.getLocationInWindow(srcLoc)
            if (loc[0] != lastX || loc[1] != lastY || srcLoc[0] != lastSrcX || srcLoc[1] != lastSrcY) {
                lastX = loc[0]
                lastY = loc[1]
                lastSrcX = srcLoc[0]
                lastSrcY = srcLoc[1]
                invalidate()
            }
        }
        true
    }

    init {
        setWillNotDraw(false)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius(view.width, view.height))
            }
        }
        clipToOutline = true
    }

    private fun radius(w: Int, h: Int): Float = minOf(corner, minOf(w, h) / 2f)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(preDraw)
    }

    override fun onDetachedFromWindow() {
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(preDraw)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        effectDirty = true
        rebuildRim()
    }

    private fun rebuildRim() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        rimRect.set(0f, 0f, w.toFloat(), h.toFloat())
        val r = radius(w, h)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = (highlight as? RuntimeShader) ?: RuntimeShader(GlassShaders.HIGHLIGHT).also {
                it.setColorUniform("color", 0x80FFFFFF.toInt())
                it.setFloatUniform("angle", Math.toRadians(45.0).toFloat())
                it.setFloatUniform("falloff", 1f)
                highlight = it
            }
            shader.setFloatUniform("size", w.toFloat(), h.toFloat())
            shader.setFloatUniform("radius", r)
            rimPaint.shader = shader
        } else {
            rimPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0x66FFFFFF, 0x14FFFFFF, 0x0AFFFFFF, 0x2EFFFFFF),
                floatArrayOf(0f, 0.35f, 0.7f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val src = source
        val srcNode = src?.node
        val live = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            node != null && srcNode != null && Glass.liveBlur() && canvas.isHardwareAccelerated
        if (live) {
            drawBackdrop(canvas, src!!, srcNode!!, w, h)
            tintPaint.color = tint
        } else {
            tintPaint.color = (tint and 0x00FFFFFF) or (0xEB shl 24)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), tintPaint)
        if (liquid && Glass.quality != Glass.QUALITY_FLAT) {
            val r = radius(w, h)
            canvas.drawRoundRect(rimRect, r, r, rimPaint)
        }
    }

    private fun drawBackdrop(canvas: Canvas, src: GlassSource, srcNode: RenderNode, w: Int, h: Int) {
        val n = node ?: return
        getLocationInWindow(loc)
        src.getLocationInWindow(srcLoc)
        lastX = loc[0]
        lastY = loc[1]
        lastSrcX = srcLoc[0]
        lastSrcY = srcLoc[1]
        n.setPosition(0, 0, w, h)
        if (effectDirty || effectEpoch != Glass.epoch) {
            effectDirty = false
            effectEpoch = Glass.epoch
            n.setRenderEffect(buildEffect(w, h))
        }
        val recording = n.beginRecording()
        try {
            val ground = src.ground()
            if (ground != 0) recording.drawColor(ground)
            recording.translate((srcLoc[0] - loc[0]).toFloat(), (srcLoc[1] - loc[1]).toFloat())
            recording.drawRenderNode(srcNode)
        } finally {
            n.endRecording()
        }
        canvas.drawRenderNode(n)
    }

    private fun buildEffect(w: Int, h: Int): RenderEffect {
        val full = Glass.quality == Glass.QUALITY_FULL
        val blur = blurDp * density * (if (full) 1f else 0.75f)
        val saturate = ColorMatrix().apply { setSaturation(1.5f) }
        val frost = RenderEffect.createBlurEffect(
            blur, blur,
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(saturate)),
            Shader.TileMode.CLAMP,
        )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !liquid || !lensAllowed(w, h)) return frost
        if (lens == null || lensQuality != Glass.quality) {
            lens = RuntimeShader(if (full) GlassShaders.REFRACTION else GlassShaders.LITE)
            lensQuality = Glass.quality
        }
        val shader = lens as RuntimeShader
        shader.setFloatUniform("size", w.toFloat(), h.toFloat())
        shader.setFloatUniform("radius", radius(w, h))
        shader.setFloatUniform("refractionHeight", 24f * density)
        shader.setFloatUniform("refractionAmount", -24f * density)
        shader.setFloatUniform("depthEffect", 1f)
        if (full) shader.setFloatUniform("chromaticAberration", 1f)
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), frost)
    }

    private fun lensAllowed(w: Int, h: Int): Boolean {
        if (Glass.quality == Glass.QUALITY_FLAT) return false
        val m = resources.displayMetrics
        return w.toLong() * h <= 0.4f * m.widthPixels * m.heightPixels
    }
}
