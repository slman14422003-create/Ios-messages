package com.iosuite.core

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
fun SpringSwitch(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    trackOn: Color,
    trackOff: Color,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val pos = remember { Animatable(if (checked) 1f else 0f) }
    val grow = remember { Animatable(0f) }
    val live = remember { mutableFloatStateOf(-1f) }
    val latestChecked = rememberUpdatedState(checked)
    val latestChange = rememberUpdatedState(onChange)
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val track = animateColorAsState(if (checked) trackOn else trackOff, Motion.fade(220), label = "switchTrack")
    LaunchedEffect(checked) { pos.animateTo(if (checked) 1f else 0f, Motion.knob()) }
    androidx.compose.foundation.layout.Box(
        modifier
            .width(51.dp)
            .height(31.dp)
            .clip(CircleShape)
            .background(track.value)
            .pointerInput(rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    scope.launch { grow.animateTo(1f, Motion.apple(0.2f, 0.7f)) }
                    val travel = (size.width - 4.dp.toPx() - 27.dp.toPx()).coerceAtLeast(1f)
                    var current = pos.value
                    var total = 0f
                    var dragged = false
                    var cancelled = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val dx = change.positionChange().x
                        total += dx
                        if (!dragged && abs(total) > viewConfiguration.touchSlop) dragged = true
                        if (dragged) {
                            change.consume()
                            current = (current + (if (rtl) -dx else dx) / travel).coerceIn(0f, 1f)
                            live.floatValue = current
                        } else if (change.isConsumed) {
                            cancelled = true
                            break
                        }
                    }
                    val target = when {
                        cancelled -> latestChecked.value
                        dragged -> current >= 0.5f
                        else -> !latestChecked.value
                    }
                    val from = if (dragged) current else pos.value
                    scope.launch {
                        pos.snapTo(from)
                        live.floatValue = -1f
                        launch { grow.animateTo(0f, Motion.apple(0.32f, 0.6f)) }
                        if (target != latestChecked.value) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestChange.value(target)
                        }
                        pos.animateTo(if (target) 1f else 0f, Motion.knob())
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 2.dp.toPx()
            val h = size.height - inset * 2
            val w = 27.dp.toPx() + 8.dp.toPx() * grow.value
            val p = if (live.floatValue >= 0f) live.floatValue else pos.value
            val frac = if (rtl) 1f - p else p
            val x = inset + (size.width - inset * 2 - w) * frac
            val radius = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(Color.Black.copy(alpha = 0.14f), Offset(x, inset + 1.5.dp.toPx()), Size(w, h), radius)
            drawRoundRect(Color.White, Offset(x, inset), Size(w, h), radius)
        }
    }
}
