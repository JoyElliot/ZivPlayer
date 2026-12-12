// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Hardware-accelerated rounded rectangle shape shared by cards, thumbnails, dialogs and sheets.
 * Uses native [Outline.Rounded] (analytic GPU RRect) so HWUI/Skia never falls back to CPU
 * Bezier path tessellation or stencil clip passes during scrolling and row expansion.
 */
@Immutable
data class ZivSmoothRoundedShape(
    val topStart: Dp,
    val topEnd: Dp = topStart,
    val bottomEnd: Dp = topStart,
    val bottomStart: Dp = topStart,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Rectangle(Rect.Zero)
        val radii = resolveSmoothCornerRadii(this, layoutDirection, density)
        val maxR = min(w, h) / 2f
        val tl = min(radii[0], maxR)
        val tr = min(radii[1], maxR)
        val br = min(radii[2], maxR)
        val bl = min(radii[3], maxR)
        if (tl <= 0.5f && tr <= 0.5f && br <= 0.5f && bl <= 0.5f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = w,
                bottom = h,
                topLeftCornerRadius = CornerRadius(tl, tl),
                topRightCornerRadius = CornerRadius(tr, tr),
                bottomRightCornerRadius = CornerRadius(br, br),
                bottomLeftCornerRadius = CornerRadius(bl, bl),
            ),
        )
    }
}

internal fun resolveSmoothCornerRadii(
    shape: ZivSmoothRoundedShape,
    layoutDirection: LayoutDirection,
    density: Density,
): FloatArray {
    val ltr = layoutDirection == LayoutDirection.Ltr
    return with(density) {
        floatArrayOf(
            (if (ltr) shape.topStart else shape.topEnd).toPx().coerceAtLeast(0f),
            (if (ltr) shape.topEnd else shape.topStart).toPx().coerceAtLeast(0f),
            (if (ltr) shape.bottomEnd else shape.bottomStart).toPx().coerceAtLeast(0f),
            (if (ltr) shape.bottomStart else shape.bottomEnd).toPx().coerceAtLeast(0f),
        )
    }
}

/** Unified concentric shape tokens shared across library, player and settings surfaces. */
object ZivShapes {
    val Capsule: Shape = CircleShape
    val Small: Shape = ZivSmoothRoundedShape(14.dp)
    val Medium: Shape = ZivSmoothRoundedShape(18.dp)
    val Card: Shape = ZivSmoothRoundedShape(24.dp)
    val Sheet: Shape = ZivSmoothRoundedShape(28.dp)
    val SidePanel: Shape = ZivSmoothRoundedShape(topStart = 28.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 28.dp)
}

/** Unified physical spring curves for fluid, interruptible motion. */
object ZivMotion {
    val QuickSpring: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 620f)
    val StandardSpring: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 420f)
    val GentleSpring: SpringSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 320f, visibilityThreshold = 0.001f)
}

/**
 * Tactile spring press scale shared by cards, buttons and chips.
 * Implemented as a [ModifierNodeElement] so idle rows incur zero recomposition,
 * zero [Animatable] allocation and zero offscreen graphics layer overhead.
 */
fun Modifier.zivPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier = this then ZivPressScaleElement(interactionSource, pressedScale, enabled)

private data class ZivPressScaleElement(
    val interactionSource: InteractionSource,
    val pressedScale: Float,
    val enabled: Boolean,
) : ModifierNodeElement<ZivPressScaleNode>() {
    override fun create(): ZivPressScaleNode = ZivPressScaleNode(interactionSource, pressedScale, enabled)

    override fun update(node: ZivPressScaleNode) {
        node.updateParams(interactionSource, pressedScale, enabled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "zivPressScale"
        properties["pressedScale"] = pressedScale
        properties["enabled"] = enabled
    }
}

private class ZivPressScaleNode(
    private var interactionSource: InteractionSource,
    private var pressedScale: Float,
    private var enabled: Boolean,
) : Modifier.Node(), LayoutModifierNode {
    private var collectJob: Job? = null
    private var animateJob: Job? = null
    private var scaleAnim: Animatable<Float, *>? = null
    private var currentScale by mutableFloatStateOf(1f)
    private var pressedCount = 0

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animateJob?.cancel()
        animateJob = null
        pressedCount = 0
        currentScale = 1f
    }

    fun updateParams(newSource: InteractionSource, newPressedScale: Float, newEnabled: Boolean) {
        val sourceChanged = interactionSource !== newSource
        interactionSource = newSource
        pressedScale = newPressedScale
        val wasEnabled = enabled
        enabled = newEnabled
        if (sourceChanged && isAttached) {
            pressedCount = 0
            startCollecting()
        }
        if (wasEnabled != newEnabled && isAttached) {
            animateToTarget(if (enabled && pressedCount > 0) pressedScale else 1f)
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressedCount++
                        if (enabled) animateToTarget(pressedScale)
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        pressedCount = (pressedCount - 1).coerceAtLeast(0)
                        if (pressedCount == 0) animateToTarget(1f)
                    }
                }
            }
        }
    }

    private fun animateToTarget(target: Float) {
        if (target == 1f && scaleAnim == null && currentScale == 1f) return
        val anim = scaleAnim ?: Animatable(currentScale).also { scaleAnim = it }
        animateJob?.cancel()
        animateJob = coroutineScope.launch {
            anim.animateTo(target, ZivMotion.QuickSpring) {
                currentScale = value
            }
            currentScale = target
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val scale = currentScale
            if (scale == 1f) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }
}
