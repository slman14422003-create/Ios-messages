package com.iosuite.core

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

object Motion {
    const val PushMs = 380
    const val SettleMs = 520
    const val MenuMs = 240
    const val Parallax = 0.3333f
    const val PushDim = 0.2f
    const val MenuBlur = 40f
    const val MenuDim = 0.3f
    const val PushStiffness = 400f
    const val FlingVelocity = 1.1f
    val PushEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    val MenuEase = CubicBezierEasing(0.25f, 0.8f, 0.25f, 1f)

    fun pushF(distance: Float = 1f): FiniteAnimationSpec<Float> =
        spring(dampingRatio = 1f, stiffness = PushStiffness, visibilityThreshold = 0.0015f)

    fun pushOffset(): FiniteAnimationSpec<IntOffset> =
        spring(dampingRatio = 1f, stiffness = PushStiffness, visibilityThreshold = IntOffset(1, 1))

    fun <T> push(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = PushStiffness)

    // --- Apple springs --------------------------------------------------------------------------------------
    // SwiftUI / UIKit describe a spring by its response (the period of one oscillation, seconds) and its damping
    // fraction; Compose wants a stiffness. stiffness = (2 * pi / response)^2 with unit mass.
    //   smooth      response .5  damping 1.00  no overshoot, the default for layout and navigation
    //   snappy      response .4  damping .85   a little life, menus and sheets
    //   bouncy      response .5  damping .70   playful, only where the content is playful
    //   interactive response .15 damping .86   touch feedback: starts at once, never makes the finger wait
    fun stiffnessFor(response: Float): Float {
        val w = (2.0 * Math.PI / response).toFloat()
        return w * w
    }

    fun <T> apple(response: Float, damping: Float = 1f): FiniteAnimationSpec<T> =
        spring(dampingRatio = damping, stiffness = stiffnessFor(response))

    fun <T> smooth(response: Float = 0.5f): FiniteAnimationSpec<T> = apple(response, 1f)
    fun <T> snappy(response: Float = 0.4f): FiniteAnimationSpec<T> = apple(response, 0.85f)
    fun <T> bouncy(response: Float = 0.5f): FiniteAnimationSpec<T> = apple(response, 0.7f)
    fun <T> interactive(): FiniteAnimationSpec<T> = apple(0.15f, 0.86f)

    /** Press feedback: immediate, no wobble on the way in. */
    fun <T> press(): FiniteAnimationSpec<T> = interactive()

    fun <T> menuIn(): FiniteAnimationSpec<T> = apple(0.38f, 0.82f)
    fun <T> menuOut(): FiniteAnimationSpec<T> = tween(170, easing = EaseOutIos)

    fun <T> pop(): FiniteAnimationSpec<T> = apple(0.32f, 0.74f)

    fun <T> layout(): FiniteAnimationSpec<T> = smooth(0.38f)

    fun <T> bubble(): FiniteAnimationSpec<T> = apple(0.32f, 0.84f)

    fun <T> knob(): FiniteAnimationSpec<T> = apple(0.3f, 0.8f)

    fun <T> fade(ms: Int = 250): FiniteAnimationSpec<T> = tween(ms, easing = EaseInOutIos)
}

val EaseOutIos = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
val EaseInOutIos = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
