package com.iosuite.core

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.math.abs

/**
 * UIScrollView's normal deceleration: the velocity shrinks by 0.998 every millisecond, i.e. e^(-2.0 t) per second.
 * Compose's exponentialDecay uses e^(-4.2 * m * t), so m = 2.0 / 4.2 = 0.476. The glide is longer and more even than
 * the Android spline and, because it is a pure exponential, a new touch always continues from the true velocity.
 */
object IosScroll {
    const val FRICTION = 0.476f

    @Composable
    fun fling(): FlingBehavior = remember { IosFlingBehavior(exponentialDecay(FRICTION, absVelocityThreshold = 40f)) }
}

class IosFlingBehavior(private val decay: DecayAnimationSpec<Float>) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) <= 1f) return initialVelocity
        var last = 0f
        var left = initialVelocity
        AnimationState(initialValue = 0f, initialVelocity = initialVelocity).animateDecay(decay) {
            val delta = value - last
            val consumed = scrollBy(delta)
            last = value
            left = velocity
            // The list hit its end (or was stopped): the rest of the velocity is not ours to spend.
            if (abs(delta - consumed) > 0.5f) cancelAnimation()
        }
        return left
    }
}
