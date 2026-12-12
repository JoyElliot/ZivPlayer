// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class DoubleTapSeekFeedback(
    val isForward: Boolean,
    val totalSeconds: Int,
    val revision: Int,
)

/**
 * Minimal double-tap seek indicator: three tall, bold rounded arrows that enter in order
 * starting from the leading tip arrow, immediately pushing outward and rebounding on staggered
 * timings to create an elastic collision feel, stacked vertically above the duration label ("10s").
 * Silhouette-hugging Gaussian drop shadows + hairline contour keep white graphics crisp on bright video.
 */
@Composable
internal fun DoubleTapSeekOverlay(
    feedback: DoubleTapSeekFeedback?,
    modifier: Modifier = Modifier,
) {
    var retained by remember { mutableStateOf<DoubleTapSeekFeedback?>(null) }
    var lastAnimatedForward by remember { mutableStateOf<Boolean?>(null) }
    if (feedback != null) retained = feedback

    val overlayAlpha = remember { Animatable(0f) }
    val arrowOffsets = remember { List(3) { Animatable(0f) } }
    val arrowAlphas = remember { List(3) { Animatable(0f) } }
    val labelScale = remember { Animatable(1f) }

    LaunchedEffect(feedback != null) {
        if (feedback != null) {
            overlayAlpha.animateTo(1f, tween(durationMillis = 70, easing = FastOutSlowInEasing))
        } else {
            if (overlayAlpha.value > 0f) {
                overlayAlpha.animateTo(0f, tween(durationMillis = 140, easing = FastOutSlowInEasing))
            }
            arrowAlphas.forEach { it.snapTo(0f) }
            arrowOffsets.forEach { it.snapTo(0f) }
            labelScale.snapTo(1f)
            lastAnimatedForward = null
            retained = null
        }
    }

    val activeRevision = feedback?.revision
    LaunchedEffect(activeRevision) {
        val current = feedback
        if (current != null && activeRevision != null) {
            val isFreshEntry = lastAnimatedForward != current.isForward || arrowAlphas.all { it.value < 0.1f }
            lastAnimatedForward = current.isForward
            // Stagger by tip order (0 = lead arrow in pointed direction, 1 = middle, 2 = trailing).
            // On fresh entry arrows start from 0; on rapid continuation taps, animate smoothly from
            // current positions without snapping back to 0 so rapid multi-taps never twitch.
            for (order in 0..2) {
                val offsetAnim = arrowOffsets[order]
                val alphaAnim = arrowAlphas[order]
                if (isFreshEntry) {
                    alphaAnim.snapTo(0f)
                    offsetAnim.snapTo(0f)
                }
                launch {
                    if (order > 0) delay(order * if (isFreshEntry) 52L else 36L)
                    launch {
                        if (isFreshEntry) {
                            alphaAnim.animateTo(1f, tween(durationMillis = 85, easing = FastOutSlowInEasing))
                        } else if (alphaAnim.value < 1f) {
                            alphaAnim.animateTo(1f, tween(durationMillis = 60, easing = FastOutSlowInEasing))
                        }
                    }
                    val pushPeak = if (!isFreshEntry && offsetAnim.value > 0.65f) 1.15f else 1f
                    offsetAnim.animateTo(pushPeak, tween(durationMillis = 100, easing = FastOutSlowInEasing))
                    offsetAnim.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 430f))
                }
            }
            launch {
                labelScale.animateTo(1.10f, tween(durationMillis = 75, easing = FastOutSlowInEasing))
                labelScale.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 480f))
            }
        }
    }

    val shown = feedback ?: retained ?: return

    val seconds = shown.totalSeconds.coerceAtLeast(1)
    val accessibleDescription = if (seconds == 5) {
        stringResource(if (shown.isForward) R.string.player_forward_five else R.string.player_rewind_five)
    } else {
        stringResource(
            if (shown.isForward) R.string.player_forward_seconds else R.string.player_rewind_seconds,
            seconds,
        )
    }

    Box(
        modifier
            .fillMaxSize()
            .testTag("double_tap_seek_overlay")
            .semantics(mergeDescendants = true) { contentDescription = accessibleDescription },
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.38f)
                .align(if (shown.isForward) Alignment.CenterEnd else Alignment.CenterStart),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = overlayAlpha.value.coerceIn(0f, 1f)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                key(shown.isForward) {
                    DoubleTapSeekArrows(
                        isForward = shown.isForward,
                        offsetForOrder = { order -> arrowOffsets[order].value },
                        alphaForOrder = { order -> arrowAlphas[order].value },
                    )
                }
                Box(
                    modifier = Modifier.graphicsLayer {
                        val s = labelScale.value
                        scaleX = s
                        scaleY = s
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    // Tight hairline contour + soft Gaussian shadow ensures razor-sharp legibility on white video.
                    BasicText(
                        text = "${seconds}s",
                        modifier = Modifier.clearAndSetSemantics { },
                        style = TextStyle(
                            color = Color.Black.copy(alpha = 0.45f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            drawStyle = Stroke(width = 2.6f, join = StrokeJoin.Round),
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.65f),
                                offset = Offset(0f, 1.5f),
                                blurRadius = 8f,
                            ),
                        ),
                    )
                    BasicText(
                        text = "${seconds}s",
                        style = TextStyle(
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun DoubleTapSeekArrows(
    isForward: Boolean,
    offsetForOrder: (Int) -> Float,
    alphaForOrder: (Int) -> Float,
) {
    Spacer(
        Modifier
            .size(width = 104.dp, height = 42.dp)
            .drawWithCache {
                val triW = 15.dp.toPx()
                val triH = 25.dp.toPx()
                val halfW = triW / 2f
                val halfH = triH / 2f
                val spacing = 14.5.dp.toPx()
                val centerY = size.height / 2f
                val startX = size.width / 2f - spacing
                val pushTravelPx = 12.dp.toPx()
                val direction = if (isForward) 1f else -1f

                // Build one tall, rounded solid play triangle once per size/direction (0 per-frame allocations).
                val corner = 2.4.dp.toPx()
                val triangle = Path().apply {
                    if (isForward) {
                        moveTo(-halfW + corner, -halfH + corner * 0.5f)
                        lineTo(halfW - corner, -corner * 0.6f)
                        quadraticTo(halfW, 0f, halfW - corner, corner * 0.6f)
                        lineTo(-halfW + corner, halfH - corner * 0.5f)
                        quadraticTo(-halfW, halfH, -halfW, halfH - corner)
                        lineTo(-halfW, -halfH + corner)
                        quadraticTo(-halfW, -halfH, -halfW + corner, -halfH + corner * 0.5f)
                    } else {
                        moveTo(halfW - corner, -halfH + corner * 0.5f)
                        lineTo(-halfW + corner, -corner * 0.6f)
                        quadraticTo(-halfW, 0f, -halfW + corner, corner * 0.6f)
                        lineTo(halfW - corner, halfH - corner * 0.5f)
                        quadraticTo(halfW, halfH, halfW, halfH - corner)
                        lineTo(halfW, -halfH + corner)
                        quadraticTo(halfW, -halfH, halfW - corner, -halfH + corner * 0.5f)
                    }
                    close()
                }
                val nativeTriangle = triangle.asAndroidPath()
                val shadowRadius = 7.dp.toPx()
                val shadowDy = 1.5.dp.toPx()
                val contourShadowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = 2.2.dp.toPx()
                    strokeJoin = AndroidPaint.Join.ROUND
                    color = AndroidColor.BLACK
                }
                val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    style = AndroidPaint.Style.FILL
                    color = AndroidColor.WHITE
                }

                onDrawBehind {
                    for (index in 0..2) {
                        // Tip arrow enters and pushes first: index 2 when pointing right, index 0 when pointing left.
                        val order = if (isForward) (2 - index) else index
                        val arrowAlpha = alphaForOrder(order).coerceIn(0f, 1f)
                        if (arrowAlpha <= 0.005f) continue
                        val push = offsetForOrder(order)
                        val cx = startX + index * spacing + direction * pushTravelPx * push

                        val fillByte = (arrowAlpha * 255f).toInt().coerceIn(0, 255)
                        val shadowByte = (0.58f * arrowAlpha * 255f).toInt().coerceIn(0, 255)
                        val contourByte = (0.38f * arrowAlpha * 255f).toInt().coerceIn(0, 255)

                        contourShadowPaint.alpha = contourByte
                        contourShadowPaint.setShadowLayer(
                            shadowRadius,
                            0f,
                            shadowDy,
                            AndroidColor.argb(shadowByte, 0, 0, 0),
                        )
                        fillPaint.alpha = fillByte

                        translate(left = cx, top = centerY) {
                            drawIntoCanvas { canvas ->
                                val native = canvas.nativeCanvas
                                // Single silhouette Gaussian shadow + outer hairline contour, then crisp white fill.
                                native.drawPath(nativeTriangle, contourShadowPaint)
                                native.drawPath(nativeTriangle, fillPaint)
                            }
                        }
                    }
                }
            },
    )
}
