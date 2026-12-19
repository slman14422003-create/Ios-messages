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

    fun <T> push(): FiniteAnimationSpec<T> = tween(PushMs, easing = PushEase)

    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.72f, stiffness = 900f)

    fun <T> menuIn(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.82f, stiffness = 700f)
    fun <T> menuOut(): FiniteAnimationSpec<T> = tween(170, easing = EaseOutIos)

    fun <T> pop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.72f, stiffness = 820f)

    fun <T> layout(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 700f)

    fun <T> bubble(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.85f, stiffness = 620f)

    fun <T> knob(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 700f)

    fun <T> fade(ms: Int = 250): FiniteAnimationSpec<T> = tween(ms, easing = EaseInOutIos)
}

val EaseOutIos = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
val EaseInOutIos = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
