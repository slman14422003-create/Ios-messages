package com.iosuite.core

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

fun Modifier.elasticPress(
    enabled: Boolean = true,
    swell: Float = 0.07f,
    stretch: Float = 0.06f,
    reach: Dp = 4.dp,
): Modifier = composed {
    val press = remember { Animatable(0f) }
    val dx = remember { mutableFloatStateOf(0f) }
    val dy = remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val jobs = remember { arrayOfNulls<Job>(1) }
    val reachPx = with(LocalDensity.current) { reach.toPx() }
    this
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val halfW = size.width.coerceAtLeast(1) / 2f
                val halfH = size.height.coerceAtLeast(1) / 2f
                fun track(p: Offset) {
                    dx.floatValue = ((p.x - halfW) / halfW).coerceIn(-1.4f, 1.4f)
                    dy.floatValue = ((p.y - halfH) / halfH).coerceIn(-1.4f, 1.4f)
                }
                jobs[0]?.cancel()
                track(down.position)
                jobs[0] = scope.launch { press.animateTo(1f, Motion.apple(0.22f, 0.6f)) }
                var held = true
                while (held) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (change == null) {
                        held = false
                    } else {
                        track(change.position)
                        held = change.pressed && !change.isConsumed
                    }
                }
                val fromX = dx.floatValue
                val fromY = dy.floatValue
                jobs[0]?.cancel()
                jobs[0] = scope.launch {
                    launch { press.animateTo(0f, Motion.apple(0.42f, 0.5f)) }
                    launch { animate(fromX, 0f, animationSpec = Motion.smooth<Float>(0.3f)) { v, _ -> dx.floatValue = v } }
                    launch { animate(fromY, 0f, animationSpec = Motion.smooth<Float>(0.3f)) { v, _ -> dy.floatValue = v } }
                }
            }
        }
        .graphicsLayer {
            val p = press.value
            val x = dx.floatValue
            val y = dy.floatValue
            val sx = stretch * p * abs(x)
            val sy = stretch * p * abs(y)
            val g = 1f + swell * p
            scaleX = g + sx - 0.4f * sy
            scaleY = g + sy - 0.4f * sx
            translationX = x * reachPx * p
            translationY = y * reachPx * p
        }
}
