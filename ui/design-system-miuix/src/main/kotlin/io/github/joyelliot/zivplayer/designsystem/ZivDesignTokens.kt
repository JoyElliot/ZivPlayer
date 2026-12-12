// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Continuous superellipse-inspired rounded rectangle shape (optical squircle curvature).
 * Smoothly blends into an exact circular arc when the corner radius reaches half the short edge.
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
        val tl = radii[0]
        val tr = radii[1]
        val br = radii[2]
        val bl = radii[3]
        if (tl <= 0.5f && tr <= 0.5f && br <= 0.5f && bl <= 0.5f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }
        return Outline.Generic(buildSmoothRoundedPath(w, h, tl, tr, br, bl))
    }
}

@Immutable
internal data class SmoothCornerMetrics(val reach: Float, val controlOffset: Float)

internal fun computeSmoothCornerMetrics(rawRadius: Float, maxRadius: Float): SmoothCornerMetrics {
    if (maxRadius <= 0f) return SmoothCornerMetrics(0f, 0f)
    val r = rawRadius.coerceIn(0f, maxRadius)
    if (r <= 0.5f) return SmoothCornerMetrics(0f, 0f)
    val ratio = (r / maxRadius).coerceIn(0f, 1f)
    // Extended curve reach creates smooth curvature ramp on cards, converging cleanly to circle at ratio == 1.
    val reach = min(r * (1.22f - 0.22f * ratio), maxRadius)
    val apexRatio = 0.34f + (0.4477f - 0.34f) * (ratio * ratio)
    return SmoothCornerMetrics(reach = reach, controlOffset = reach * apexRatio)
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

internal fun buildSmoothRoundedPath(
    w: Float,
    h: Float,
    topLeft: Float,
    topRight: Float,
    bottomRight: Float,
    bottomLeft: Float,
): Path {
    val maxR = min(w, h) / 2f
    val (tlR, tlA) = computeSmoothCornerMetrics(topLeft, maxR)
    val (trR, trA) = computeSmoothCornerMetrics(topRight, maxR)
    val (brR, brA) = computeSmoothCornerMetrics(bottomRight, maxR)
    val (blR, blA) = computeSmoothCornerMetrics(bottomLeft, maxR)

    return Path().apply {
        moveTo(tlR, 0f)
        lineTo(w - trR, 0f)
        if (trR > 0f) cubicTo(w - trA, 0f, w, trA, w, trR)
        lineTo(w, h - brR)
        if (brR > 0f) cubicTo(w, h - brA, w - brA, h, w - brR, h)
        lineTo(blR, h)
        if (blR > 0f) cubicTo(blA, h, 0f, h - blA, 0f, h - blR)
        lineTo(0f, tlR)
        if (tlR > 0f) cubicTo(0f, tlA, tlA, 0f, tlR, 0f)
        close()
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

/** Tactile spring press scale shared by cards, buttons and chips. */
fun Modifier.zivPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = ZivMotion.QuickSpring,
        label = "ziv_press_scale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
