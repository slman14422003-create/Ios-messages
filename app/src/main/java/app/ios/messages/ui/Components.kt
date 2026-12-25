package app.ios.messages.ui

import com.iosuite.core.elasticPress

import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.launch
import app.ios.messages.R

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.sp

/** Row highlight on press (gray, no ripple) like UITableView cells. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.iosClickable(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed = src.collectIsPressedAsState()
    val base = LocalPalette.current.pressed
    this
        .drawBehind { if (pressed.value) drawRect(base) }
        .combinedClickable(
            interactionSource = src,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick
        )
}

/** Tap with no visual feedback (nav bar buttons). */
fun Modifier.plainClickable(onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )
}

fun Modifier.dimClickable(onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val a by animateFloatAsState(
        if (pressed) 0.35f else 1f,
        if (pressed) snap<Float>() else Motion.fade(300),
        label = "dim"
    )
    this
        .elasticPress(swell = 0f, stretch = 0.05f, reach = 2.dp)
        .graphicsLayer { alpha = a }
        .clickable(interactionSource = src, indication = null, onClick = onClick)
}

fun Modifier.pressScale(src: InteractionSource, pressedScale: Float = 0.9f): Modifier = composed {
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        Motion.press(),
        label = "press"
    )
    this.graphicsLayer { scaleX = s; scaleY = s }.elasticPress(swell = 0f, stretch = 0.06f, reach = 3.dp)
}

@Composable
fun rememberTick(): () -> Unit {
    val h = LocalHapticFeedback.current
    return remember(h) { { h.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
}

@Composable
fun rememberThud(): () -> Unit {
    val h = LocalHapticFeedback.current
    return remember(h) { { h.performHapticFeedback(HapticFeedbackType.LongPress) } }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(Dp.Hairline).background(LocalPalette.current.separator))
}

/** Message bubble with the iOS tail. Body is inset by 6dp on the tail side so grouped bubbles align. */
class BubbleShape(private val mine: Boolean, private val tail: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val tw = with(density) { 6.dp.toPx() }
        val r = with(density) { 18.dp.toPx() }.coerceAtMost(size.height / 2f)
        val w = size.width
        val h = size.height
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun fx(x: Float) = if (mine != rtl) x else w - x
        val right = w - tw // body right edge in "mine" coordinates

        val body = Path().apply {
            val l = fx(0f)
            val rr = fx(right)
            addRoundRect(
                RoundRect(minOf(l, rr), 0f, maxOf(l, rr), h, CornerRadius(r, r))
            )
        }
        if (!tail) return Outline.Generic(body)

        val t = Path().apply {
            moveTo(fx(right - r), h - r)
            lineTo(fx(right), h - r)
            cubicTo(fx(right), h - r * 0.30f, fx(right + tw * 0.40f), h - tw * 0.45f, fx(w), h)
            cubicTo(fx(w - tw * 0.55f), h, fx(right - tw * 0.55f), h, fx(right - r), h)
            close()
        }
        val out = Path()
        out.op(body, t, PathOperation.Union)
        return Outline.Generic(out)
    }
}

private fun initialsOf(name: String): String =
    name.trim().split(" ")
        .filter { it.isNotEmpty() && it.first().isLetter() }
        .take(2)
        .joinToString("") { it.first().uppercase() }

/**
 * The photo cache moved to core (com.iosuite.core.AvatarPhotos), shared with Phone and Contacts: it is keyed by contact,
 * decodes on a bounded pool, and is refreshed precisely by ContactCache for the contacts that actually changed.
 */
object PhotoCache {
    /** Nothing to do any more: ContactCache marks exactly the changed contacts stale. Kept for existing callers. */
    fun invalidate() {}
}

/** iOS-style contact avatar: the contact's photo when there is one, else gray gradient + initials, or a silhouette for unknown numbers. */
@Composable
fun Avatar(name: String, size: Dp, photo: String? = null, tint: Pair<Color, Color>? = null) {
    val p = LocalPalette.current
    val initials = remember(name) { initialsOf(name) }
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    // A cached photo is on screen in the first frame; a loading one shows its smaller version blurred and comes into focus.
    val handle = com.iosuite.core.rememberAvatarPhoto(photo, px)
    val entry = handle.entry
    val dark = LocalDark.current
    val ink = if (dark) Color.White else Color(0xFF3A3A3C)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.07f))
            .drawWithContent {
                drawContent()
                val line = 1.dp.toPx()
                drawCircle(
                    Color.White.copy(alpha = if (dark) 0.16f else 0.55f),
                    radius = (this.size.minDimension - line) / 2f,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(line)
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (entry != null) {
            com.iosuite.core.AvatarPhotoImage(entry, photo, px, Modifier.fillMaxSize())
        } else if (photo != null && !handle.failed) {
            // Still loading and nothing smaller is known: the plain gradient, no initials that would be replaced a moment later.
        } else if (initials.isNotEmpty()) {
            Text(
                initials,
                color = ink,
                fontSize = (size.value * 0.40f).sp,
                fontWeight = FontWeight.Medium
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val c = ink.copy(alpha = 0.92f)
                drawCircle(c, radius = this.size.width * 0.17f, center = Offset(this.size.width / 2f, this.size.height * 0.38f))
                drawCircle(c, radius = this.size.width * 0.31f, center = Offset(this.size.width / 2f, this.size.height * 0.98f))
            }
        }
    }
}

/** iOS 26 style floating "glass" circular button. */
@Composable
fun GlassCircle(size: Dp, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val dark = LocalDark.current
    val src = remember { MutableInteractionSource() }
    GlassPressBox(CircleShape, modifier.size(size), src, onClick = onClick, content = content)
}

/** Capsule version of [GlassCircle], used for the contact name under the avatar. */
@Composable
fun GlassPill(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val dark = LocalDark.current
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    GlassPressBox(shape, modifier, src, 1.05f, onClick, content)
}

private class MenuPosition(private val padPx: Int, startOriginX: Float) : PopupPositionProvider {
    var originX by mutableFloatStateOf(startOriginX)
    var originY by mutableFloatStateOf(0f)

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2)
            .coerceIn(8, maxOf(8, windowSize.width - popupContentSize.width - 8))
        val below = anchorBounds.bottom - 14
        val fits = below + popupContentSize.height <= windowSize.height - 8
        val y = if (fits) below else maxOf(8, anchorBounds.top - popupContentSize.height + 14)
        val cardW = popupContentSize.width - 2 * padPx
        if (cardW > 0) {
            originX = ((anchorBounds.center.x - (x + padPx)).toFloat() / cardW).coerceIn(0.05f, 0.95f)
        }
        originY = if (fits) 0f else 1f
        return IntOffset(x, y)
    }
}

@Composable
private fun MenuCard(
    modifier: Modifier,
    contentAlpha: () -> Float = { 1f },
    content: @Composable ColumnScope.() -> Unit
) {
    GlassBox(RoundedCornerShape(32.dp), modifier, blurRadius = 44f) {
        Column(
            Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 250.dp, max = 290.dp)
                .padding(vertical = 8.dp)
                .graphicsLayer { alpha = contentAlpha() },
            content = content
        )
    }
}

@Composable
fun IosMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    originX: Float = 0.5f,
    content: @Composable ColumnScope.() -> Unit
) {
    val a = remember { Animatable(0f) }
    var alive by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<IntRect?>(null) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Spacer(
        Modifier.onGloballyPositioned { c ->
            c.parentLayoutCoordinates?.boundsInWindow()?.let {
                anchor = IntRect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt())
            }
        }
    )
    LaunchedEffect(expanded) {
        if (expanded) {
            runCatching { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
            alive = true
            androidx.compose.runtime.withFrameNanos { }
            a.animateTo(1f, Motion.menuIn())
        } else if (alive) {
            a.animateTo(0f, Motion.snappy(0.24f))
            alive = false
        }
    }
    val at = anchor
    if (!alive || at == null) return
    androidx.activity.compose.BackHandler(enabled = expanded, onBack = onDismissRequest)
    val padPx = with(LocalDensity.current) { 20.dp.roundToPx() }
    val provider = remember(padPx) { MenuPosition(padPx, originX) }
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    ChromePortal(MenuLayer) {
        androidx.compose.ui.layout.Layout(
            modifier = Modifier.fillMaxSize().plainClickable(onDismissRequest),
            content = {
                Box(Modifier.padding(20.dp)) {
                    MenuCard(
                        Modifier.graphicsLayer {
                            val s = 0.8f + 0.2f * a.value
                            scaleX = s
                            scaleY = s
                            alpha = (a.value * 2.4f).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(provider.originX, provider.originY)
                        },
                        contentAlpha = { ((a.value - 0.3f) / 0.5f).coerceIn(0f, 1f) },
                        content = content
                    )
                }
            }
        ) { ms, c ->
            val card = ms[0].measure(c.copy(minWidth = 0, minHeight = 0))
            val spot = provider.calculatePosition(at, IntSize(c.maxWidth, c.maxHeight), direction, IntSize(card.width, card.height))
            layout(c.maxWidth, c.maxHeight) { card.place(spot.x, spot.y) }
        }
    }
}

/** Puts a popover right under [anchor] (window coordinates), centred on it and kept inside the window. */
private class PopoverPosition(
    private val padPx: Int,
    private val gapPx: Int,
    private val anchor: Rect?
) : PopupPositionProvider {
    var originX by mutableFloatStateOf(0.5f)

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val cx = anchor?.center?.x ?: anchorBounds.center.x.toFloat()
        val bottom = anchor?.bottom ?: anchorBounds.bottom.toFloat()
        val x = (cx - popupContentSize.width / 2f).roundToInt()
            .coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (bottom - padPx + gapPx).roundToInt().coerceAtLeast(0)
        val cardW = popupContentSize.width - 2 * padPx
        if (cardW > 0) originX = ((cx - (x + padPx)) / cardW).coerceIn(0.08f, 0.92f)
        return IntOffset(x, y)
    }
}

/**
 * iOS-style popover bubble: drops down from the control it belongs to (the contact name pill), scaling out of
 * the point under it. Tapping outside closes it. The screen behind blurs like every other menu of the app.
 */
@Composable
fun IosPopover(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    anchor: Rect?,
    width: androidx.compose.ui.unit.Dp = 300.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val a = remember { Animatable(0f) }
    var alive by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    ScreenBlurEffect(expanded)
    LaunchedEffect(expanded) {
        if (expanded) {
            runCatching { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
            alive = true
            androidx.compose.runtime.withFrameNanos { }
            a.animateTo(1f, Motion.menuIn())
        } else if (alive) {
            a.animateTo(0f, Motion.snappy(0.24f))
            alive = false
        }
    }
    if (!alive) return
    androidx.activity.compose.BackHandler(enabled = expanded, onBack = onDismissRequest)
    val density = LocalDensity.current
    val padPx = with(density) { 20.dp.roundToPx() }
    val gapPx = with(density) { 6.dp.roundToPx() }
    val provider = remember(padPx, gapPx, anchor) { PopoverPosition(padPx, gapPx, anchor) }
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    ChromePortal(MenuLayer) {
        androidx.compose.ui.layout.Layout(
            modifier = Modifier.fillMaxSize().plainClickable(onDismissRequest),
            content = {
                Box(Modifier.padding(20.dp)) {
                    GlassBox(
                        shape = RoundedCornerShape(32.dp),
                        blurRadius = 44f,
                        modifier = Modifier
                            .graphicsLayer {
                                val s = 0.55f + 0.45f * a.value
                                scaleX = s
                                scaleY = s
                                alpha = (a.value * 2.4f).coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(provider.originX, 0f)
                            }
                            .plainClickable {}
                    ) {
                        Column(
                            Modifier
                                .width(width)
                                .verticalScroll(rememberScrollState())
                                .graphicsLayer { alpha = ((a.value - 0.25f) / 0.5f).coerceIn(0f, 1f) },
                            content = content
                        )
                    }
                }
            }
        ) { ms, c ->
            val card = ms[0].measure(c.copy(minWidth = 0, minHeight = 0))
            val spot = provider.calculatePosition(IntRect.Zero, IntSize(c.maxWidth, c.maxHeight), direction, IntSize(card.width, card.height))
            layout(c.maxWidth, c.maxHeight) { card.place(spot.x, spot.y) }
        }
    }
}

@Composable
fun ContextOverlay(
    bounds: Rect,
    menuAtEnd: Boolean,
    previewWidth: Int?,
    onDismiss: () -> Unit,
    visible: Boolean = true,
    centered: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    preview: @Composable () -> Unit,
    menu: @Composable ColumnScope.() -> Unit
) {
    val a = remember { Animatable(0f) }
    var alive by remember { mutableStateOf(false) }
    ScreenBlurEffect(visible)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(visible) {
        if (visible) {
            runCatching { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
            alive = true
            androidx.compose.runtime.withFrameNanos { }
            a.animateTo(1f, Motion.menuIn())
        } else if (alive) {
            a.animateTo(0f, Motion.snappy(0.24f))
            alive = false
        }
    }
    if (!alive) return
    androidx.activity.compose.BackHandler(enabled = visible, onBack = onDismiss)
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val alignRight = menuAtEnd != rtl
    val density = LocalDensity.current
    val statusPx = WindowInsets.statusBars.getTop(density)
    val navPx = maxOf(WindowInsets.navigationBars.getBottom(density), WindowInsets.ime.getBottom(density))
    val lift = remember { mutableFloatStateOf(0f) }
    val flipped = remember { mutableStateOf(false) }
    ChromePortal(MenuLayer) {
        Box(Modifier.fillMaxSize().plainClickable(onDismiss)) {
            androidx.compose.ui.layout.Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Box(
                        Modifier.graphicsLayer {
                            val s = 1f + 0.03f * a.value
                            scaleX = s
                            scaleY = s
                            translationY = lift.floatValue * (1f - a.value)
                            if (centered) alpha = (a.value * 3f).coerceIn(0f, 1f)
                        }
                    ) { preview() }
                    GlassBox(
                        shape = RoundedCornerShape(26.dp),
                        blurRadius = 40f,
                        modifier = Modifier
                            .width(250.dp)
                            .graphicsLayer {
                                val s = 0.4f + 0.6f * a.value
                                scaleX = s
                                scaleY = s
                                alpha = (a.value * 1.8f).coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(if (alignRight) 1f else 0f, if (flipped.value) 1f else 0f)
                            }
                    ) {
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                            content = menu
                        )
                    }
                    if (header != null) {
                        Box(
                            Modifier.graphicsLayer {
                                val s = 0.5f + 0.5f * a.value
                                scaleX = s
                                scaleY = s
                                alpha = (a.value * 2f).coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(if (alignRight) 1f else 0f, 1f)
                            }
                        ) { header() }
                    }
                }
            ) { ms, c ->
                val margin = 12.dp.roundToPx()
                val gap = 8.dp.roundToPx()
                val minTop = statusPx + margin
                val maxBottom = c.maxHeight - navPx - margin
                val loose = c.copy(minWidth = 0, minHeight = 0)
                val pc = if (previewWidth != null) loose.copy(minWidth = previewWidth, maxWidth = previewWidth) else loose
                val hd = if (header != null) ms[2].measure(loose) else null
                val hh = if (hd != null) hd.height + gap else 0
                val pv = ms[0].measure(pc)
                val room = (maxBottom - minTop - hh - gap - pv.height).coerceAtLeast(160.dp.roundToPx())
                val mn = ms[1].measure(loose.copy(maxHeight = room))
                val want = bounds.top.roundToInt().coerceIn(minTop + hh, maxOf(minTop + hh, maxBottom - pv.height))
                val fitsBelow = want + pv.height + gap + mn.height <= maxBottom
                val above = !fitsBelow && header == null && want - gap - mn.height >= minTop
                val top = if (fitsBelow || above) want
                else (maxBottom - mn.height - gap - pv.height).coerceAtLeast(minTop + hh)
                flipped.value = above
                lift.floatValue = (bounds.top - top).coerceIn(-c.maxHeight / 3f, c.maxHeight / 3f)
                fun clampX(x: Int, w: Int) = x.coerceIn(margin, maxOf(margin, c.maxWidth - w - margin))
                val left = clampX(if (centered) (c.maxWidth - pv.width) / 2 else bounds.left.roundToInt(), pv.width)
                fun alignedX(w: Int) = clampX(if (alignRight) left + pv.width - w else left, w)
                layout(c.maxWidth, c.maxHeight) {
                    pv.place(left, top)
                    mn.place(alignedX(mn.width), if (above) top - gap - mn.height else top + pv.height + gap)
                    hd?.place(alignedX(hd.width), top - hh)
                }
            }
        }
    }
}

class AlertAction(
    val label: String,
    val bold: Boolean = false,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
fun IosConfirm(title: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    IosAlert(
        title = title,
        actions = listOf(
            AlertAction(stringResource(R.string.cancel), onClick = onDismiss),
            AlertAction(confirmLabel, bold = true, destructive = true, onClick = onConfirm)
        ),
        onDismiss = onDismiss
    )
}

/**
 * Dialog in the phone app's style: a 24dp card (system "card" colour), centered text and rounded tinted buttons.
 * The screen behind blurs and dims through [ScreenBlur], same as menus and the SIM sheet.
 */
@Composable
fun IosAlert(
    title: String,
    message: String? = null,
    actions: List<AlertAction>,
    onDismiss: () -> Unit,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    ScreenBlurEffect()
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, Motion.snappy(0.32f)) }
    ChromePortal(MenuLayer) {
        val p = LocalPalette.current
        Box(
            Modifier.fillMaxSize().plainClickable(onDismiss).statusBarsPadding().navigationBarsPadding().imePadding(),
            contentAlignment = Alignment.Center
        ) {
            GlassBox(
                shape = RoundedCornerShape(34.dp),
                blurRadius = 44f,
                modifier = Modifier
                    .width(300.dp)
                    .graphicsLayer {
                        val s = 1.125f - 0.125f * a.value
                        scaleX = s
                        scaleY = s
                        alpha = (a.value * 2f).coerceIn(0f, 1f)
                    }
                    .plainClickable {}
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp)) {
                        if (header != null) header()
                        Text(title, color = p.label, style = IosType.headline)
                        if (message != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(message, color = p.label.copy(alpha = 0.82f), style = IosType.callout, fontSize = 15.sp)
                        }
                        if (content != null) {
                            Spacer(Modifier.height(14.dp))
                            content()
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    if (actions.size == 2) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            actions.forEach { AlertButton(it, Modifier.weight(1f)) }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            actions.forEach { AlertButton(it, Modifier.fillMaxWidth()) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertButton(act: AlertAction, modifier: Modifier) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(48.dp)
            .then(if (act.enabled) Modifier.springPress(src, 0.96f) else Modifier)
            .clip(RoundedCornerShape(50))
            .background(if (act.bold && !act.destructive && act.enabled) p.blue else p.fieldFill)
            .then(
                if (act.enabled) Modifier.clickable(interactionSource = src, indication = null, onClick = act.onClick)
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            act.label,
            color = when {
                !act.enabled -> p.tertiary
                act.destructive -> Red
                act.bold -> Color.White
                else -> p.label
            },
            style = IosType.callout,
            fontSize = 17.sp,
            fontWeight = if (act.bold) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

/** Text field inside a dialog: same 46dp rounded "fill" field as the phone app. */
@Composable
fun IosField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    password: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = LocalPalette.current
    Box(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.fieldFill)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = IosType.body.copy(color = p.label),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(p.blue),
            visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
        if (value.isEmpty()) Text(placeholder, color = p.secondary, style = IosType.body)
    }
}

/** Row highlight inside glass menus: translucent so the blur stays visible. */
fun Modifier.menuClickable(onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val dark = LocalDark.current
    val base = if (dark) Color(0x30FFFFFF) else Color(0x1C000000)
    val color by animateColorAsState(
        if (pressed) base else base.copy(alpha = 0f),
        if (pressed) snap<Color>() else Motion.fade(280),
        label = "menuRow"
    )
    this
        .elasticPress(swell = 0f, stretch = 0.02f, reach = 1.dp)
        .drawBehind { drawRect(color) }
        .clickable(interactionSource = src, indication = null, onClick = onClick)
}

@Composable
fun IosMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .menuClickable(onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides p.label) {
            ProvideTextStyle(IosType.body) {
                Box(Modifier.weight(1f)) { text() }
            }
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(12.dp))
            trailingIcon()
        }
    }
}

@Composable
fun rtlSign(): Float = if (androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f

/** Phone-style menu row: checkmark column, label, icon at the end. */
@Composable
fun IosMenuRow(
    checked: Boolean = false,
    checkColumn: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    label: @Composable () -> Unit
) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .menuClickable(onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (checkColumn) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.CenterStart) {
                if (checked) CheckMark(p.label, Modifier.size(15.dp))
            }
            Spacer(Modifier.width(6.dp))
        }
        if (icon != null) {
            Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.width(12.dp))
        }
        CompositionLocalProvider(LocalContentColor provides p.label) {
            ProvideTextStyle(IosType.body) {
                Box(Modifier.weight(1f)) { label() }
            }
        }
    }
}

@Composable
fun IosMenuHeader(text: String) {
    val p = LocalPalette.current
    Text(
        text,
        color = p.secondary,
        style = IosType.footnote,
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp)
    )
}

/** Section break inside a menu: a thin tinted band, like iOS. */
@Composable
fun IosMenuDivider() {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp).height(0.7.dp).background(p.separator))
}
