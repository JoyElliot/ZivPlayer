// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val VideoRowExpansionEasing = CubicBezierEasing(0.22f, 0.0f, 0.0f, 1.0f)

/** A new gesture takes over the current frame, including an unfinished spring. */
@Stable
internal class PlayerPresentationState(private val scope: CoroutineScope, initiallyExpanded: Boolean) {
    var progress by mutableFloatStateOf(if (initiallyExpanded) 1f else 0f)
        private set
    var dragging by mutableStateOf(false)
        private set
    var dragSource by mutableStateOf("")
        private set
    // Composition observes phase changes; continuous values belong in layer/layout callbacks.
    val hasVisibleFrame by derivedStateOf { progress > 0f }
    val atMini by derivedStateOf { progress == 0f }
    val atExpanded by derivedStateOf { progress == 1f }
    val showsControls by derivedStateOf { progress > 0.999f }
    val homeExposed by derivedStateOf { progress <= 0.5f }
    private var animation: Job? = null
    private var velocity = 0f
    // This is a motion policy, not observable UI state. The stage updates it at angle endpoints.
    var turnsDuringExpansion = false

    fun startFromOrigin() {
        animation?.cancel()
        dragging = false
        velocity = 0f
        progress = 0f
    }

    fun animateTo(expanded: Boolean, initialVelocity: Float = velocity, rotating: Boolean = turnsDuringExpansion,
        fromVideoRow: Boolean = false) {
        animation?.cancel()
        dragging = false
        animation = scope.launch {
            val motion = if (fromVideoRow) tween<Float>(durationMillis = 300, easing = VideoRowExpansionEasing)
                else spring(dampingRatio = 1f, stiffness = if (rotating) 260f else 420f, visibilityThreshold = 0.001f)
            AnimationState(progress, initialVelocity.coerceIn(-4f, 4f)).animateTo(if (expanded) 1f else 0f, motion) {
                progress = value.coerceIn(0f, 1f)
                this@PlayerPresentationState.velocity = this.velocity
            }
            velocity = 0f
        }
    }

    fun beginDrag(source: String) { animation?.cancel(); dragSource = source; dragging = true; velocity = 0f }
    fun dragBy(upwardPixels: Float, travel: Float) {
        progress = (progress + upwardPixels / travel.coerceAtLeast(1f)).coerceIn(0f, 1f)
    }
    fun settle(upwardVelocity: Float, travel: Float): Boolean = settleExpanded(progress, upwardVelocity).also {
        animateTo(it, upwardVelocity / travel.coerceAtLeast(1f))
    }
}
