package app.ios.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import com.iosuite.core.glass.GlassView

import android.app.Activity
import com.iosuite.core.elasticPress
import com.iosuite.core.liquidRim
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Shape

/** Global switch: true = lists use cheap static bars instead of live blur (far smoother, esp. at 90/120 Hz). */
object Perf {
    private val cheap = androidx.compose.runtime.mutableStateOf(true)
    var cheapBlur: Boolean
        get() = cheap.value
        set(value) {
            com.iosuite.core.glass.Glass.setQuality(
                if (value) com.iosuite.core.glass.Glass.QUALITY_FLAT else com.iosuite.core.glass.Glass.QUALITY_LIGHT
            )
            cheap.value = value
        }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCheapBar(
    bottom: Boolean, hh: Float, a: Float, bg: Color, fade: Boolean
) {
    val c = bg.copy(alpha = 0.95f * a)
    val y = if (bottom) size.height - hh else 0f
    val sz = Size(size.width, hh)
    if (!fade) {
        drawRect(c, topLeft = androidx.compose.ui.geometry.Offset(0f, y), size = sz)
        return
    }
    val brush = if (bottom) {
        Brush.verticalGradient(0f to Color.Transparent, 0.3f to c, 1f to c, startY = y, endY = y + hh)
    } else {
        Brush.verticalGradient(0f to c, 0.7f to c, 1f to Color.Transparent, startY = y, endY = y + hh)
    }
    drawRect(brush, topLeft = androidx.compose.ui.geometry.Offset(0f, y), size = sz)
}

fun Modifier.barFades(
    topHeightPx: () -> Float,
    topAmount: () -> Float,
    bottomHeightPx: () -> Float,
    bottomAmount: () -> Float,
    bg: Color,
    fade: Boolean = false
): Modifier = drawWithContent {
    drawContent()
    val ta = topAmount().coerceIn(0f, 1f)
    val ba = bottomAmount().coerceIn(0f, 1f)
    val th = topHeightPx().coerceAtMost(size.height)
    val bh = bottomHeightPx().coerceAtMost(size.height)
    if (ba > 0.01f && bh > 1f) drawCheapBar(true, bh, ba, bg, fade)
    if (ta > 0.01f && th > 1f) drawCheapBar(false, th, ta, bg, fade)
}


/** Press feedback shared with the phone app: quick squash, soft release. */
fun Modifier.springPress(src: androidx.compose.foundation.interaction.InteractionSource, pressedScale: Float = 0.94f): Modifier = composed {
    val pressed by src.collectIsPressedAsState()
    // Apple's interactive spring (response .15, damping .86): in on the touch-down frame, out without a wobble.
    val s by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        Motion.press(),
        label = "springPress"
    )
    this.graphicsLayer { scaleX = s; scaleY = s }.elasticPress(swell = 0f, stretch = 0.05f, reach = 2.dp)
}

/** The same rim as Phone and Contacts: one implementation in core (com.iosuite.core.liquidRim). */
fun Modifier.liquidEdge(shape: Shape, dark: Boolean, strength: Float = 1f): Modifier = liquidRim(shape, dark, strength)

@Composable
fun GlassBox(
    shape: Shape,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    blurRadius: Float = 36f,
    overlay: Color? = null,
    live: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = LocalDark.current
    val target = LocalGlassSource.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val corner = remember { mutableFloatStateOf(0f) }
    val fill = overlay ?: glassFill(dark)
    Box(
        modifier = modifier
            .shadow(
                3.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.35f else 0.08f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.18f)
            )
            .clip(shape)
            .border(0.7.dp, if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f), shape)
            .onSizeChanged { corner.floatValue = glassCorner(shape, it.width, it.height, density, direction) },
        contentAlignment = contentAlignment
    ) {
        if (live && target != null && !Perf.cheapBlur) {
            val tint = fill.toArgb()
            AndroidView(
                factory = { ctx -> GlassView(ctx).also { v -> v.source = target } },
                update = { v ->
                    v.source = target
                    v.tint = tint
                    v.blurDp = blurRadius / 6.5f
                    v.corner = corner.floatValue
                },
                modifier = Modifier.matchParentSize()
            )
        } else {
            val solid = if (target != null) fill.copy(alpha = maxOf(fill.alpha, if (Perf.cheapBlur) 0.95f else 0.88f)) else fill
            Box(Modifier.matchParentSize().background(solid).liquidEdge(shape, dark))
        }
        content()
    }
}

private fun glassCorner(shape: Shape, width: Int, height: Int, density: Density, direction: LayoutDirection): Float {
    if (width <= 0 || height <= 0) return 0f
    return when (val o = shape.createOutline(Size(width.toFloat(), height.toFloat()), direction, density)) {
        is Outline.Rounded -> o.roundRect.topLeftCornerRadius.x
        is Outline.Rectangle -> 0f
        else -> minOf(width, height) / 2f
    }
}

@Composable
fun GlassPressBox(
    shape: Shape,
    modifier: Modifier,
    interaction: MutableInteractionSource,
    swell: Float = 1.1f,
    onClick: (() -> Unit)?,
    content: @Composable () -> Unit
) {
    val dark = LocalDark.current
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) swell else 1f, Motion.bouncy(0.28f), label = "glassScale")
    val lit = animateFloatAsState(if (pressed) 1f else 0f, Motion.fade(160), label = "glassLit")
    val peak = if (dark) 0.16f else 0.45f
    GlassBox(
        shape = shape,
        modifier = modifier
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .elasticPress(swell = 0f, stretch = 0.07f, reach = 3.dp)
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = lit.value * peak }.background(Color.White))
        content()
    }
}

/** Fill used by the floating glass buttons and capsules. */
fun glassFill(dark: Boolean): Color {
    val c = if (dark) Color(0xC23A3A3F) else Color(0xDEFFFFFF)
    return c.copy(alpha = (c.alpha * com.iosuite.core.SuiteGlass.factor()).coerceIn(0f, 0.97f))
}


/** Counts open menus/dialogs/sheets; the app root blurs and dims the whole screen while it is above zero (same as the phone app). */
object ScreenBlur {
    var count by androidx.compose.runtime.mutableIntStateOf(0)
}

/** Registers a menu/dialog/sheet with [ScreenBlur] for as long as it is on screen. */
@Composable
fun ScreenBlurEffect(active: Boolean = true) {
    androidx.compose.runtime.DisposableEffect(active) {
        if (active) ScreenBlur.count++
        onDispose { if (active) ScreenBlur.count-- }
    }
}

/** Popup menu surface, identical to the phone app: soft shadow, translucent fill, hairline border. */
fun Modifier.menuSurface(shape: Shape, dark: Boolean): Modifier = this
    .shadow(
        24.dp, shape, clip = false,
        ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.12f),
        spotColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.22f)
    )
    .clip(shape)
    .background(if (dark) Color(0xC7303034) else Color(0xCCF7F7F9))
    .liquidEdge(shape, dark, 0.8f)
