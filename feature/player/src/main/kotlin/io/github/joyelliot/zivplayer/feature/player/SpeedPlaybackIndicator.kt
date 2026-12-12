// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.joyelliot.zivplayer.designsystem.ZivMotion
import io.github.joyelliot.zivplayer.designsystem.ZivShapes
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

internal val PlayerTopHudBackground = Color(0x661C222D)
internal val PlayerTopHudBorder = Color.White.copy(alpha = 0.16f)
internal val PlayerTopHudTopPadding = 20.dp

internal data class SpeedIndicatorDisplay(
    val rate: Float,
    val locked: Boolean,
    val holding: Boolean,
)

/**
 * Translucent top speed indicator with two overlapping play triangles breathing alternately,
 * the active speed multiplier on the right, and a subtle lock state indicator.
 * When hands-free locked, tapping or swiping down on the pill unlocks playback speed immediately.
 */
@Composable
internal fun PlayerSpeedOverlay(
    display: SpeedIndicatorDisplay?,
    isPlaying: Boolean,
    avoidTopBar: Boolean,
    interactive: Boolean,
    contentInsets: WindowInsets,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var retained by remember { mutableStateOf<SpeedIndicatorDisplay?>(null) }
    if (display != null) retained = display
    val topOffset = remember { Animatable(PlayerTopHudTopPadding, Dp.VectorConverter) }
    var wasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(display != null, display?.holding, avoidTopBar) {
        if (display != null) {
            val target = if (avoidTopBar && !display.holding) 66.dp else PlayerTopHudTopPadding
            if (!wasVisible) {
                topOffset.snapTo(target)
                wasVisible = true
            } else {
                topOffset.animateTo(target, spring(dampingRatio = 0.86f, stiffness = 560f))
            }
        } else {
            delay(130)
            wasVisible = false
        }
    }
    val view = LocalView.current
    val unlockSwipeThresholdPx = with(LocalDensity.current) { 28.dp.toPx() }
    val currentOnUnlock by rememberUpdatedState(onUnlock)

    AnimatedVisibility(
        visible = display != null,
        modifier = modifier
            .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top))
            .padding(top = topOffset.value),
        enter = fadeIn(tween(120)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.90f),
        exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.94f),
    ) {
        val shown = display ?: retained ?: return@AnimatedVisibility
        val rateText = formatPlaybackSpeed(shown.rate)
        val canInteract = interactive && shown.locked && !shown.holding
        val pillDescription = if (shown.locked) {
            stringResource(R.string.player_speed_locked_description, rateText)
        } else {
            stringResource(R.string.player_hold_speed, rateText)
        }
        val triggerUnlock: () -> Unit = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            currentOnUnlock()
        }
        val interactionModifier = if (canInteract) {
            Modifier.pointerInput(unlockSwipeThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    val tapSlop = viewConfiguration.touchSlop * 2f
                    var movedBeyondTap = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.position - down.position
                        if (delta.getDistance() > tapSlop) movedBeyondTap = true
                        if (delta.y >= unlockSwipeThresholdPx) {
                            change.consume()
                            triggerUnlock()
                            break
                        }
                        if (!change.pressed) {
                            if (!movedBeyondTap) {
                                change.consume()
                                triggerUnlock()
                            }
                            break
                        }
                    }
                }
            }
        } else {
            Modifier
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier
                    .testTag("player_speed_overlay")
                    .semantics(mergeDescendants = true) {
                        contentDescription = pillDescription
                        if (canInteract) {
                            role = Role.Button
                            onClick { triggerUnlock(); true }
                        }
                    }
                    .clip(ZivShapes.Capsule)
                    .background(PlayerTopHudBackground)
                    .border(
                        width = 0.75.dp,
                        color = if (shown.locked) Color.White.copy(alpha = 0.26f) else PlayerTopHudBorder,
                        shape = ZivShapes.Capsule,
                    )
                    .then(interactionModifier)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                OverlappingBreathingPlayIcons(animate = isPlaying)
                BasicText(
                    text = rateText,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.35f),
                            offset = Offset(0f, 1f),
                            blurRadius = 3f,
                        ),
                    ),
                )
                AnimatedVisibility(
                    visible = shown.locked,
                    enter = fadeIn(tween(120)) + expandHorizontally(tween(140)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.75f),
                    exit = fadeOut(tween(100)) + shrinkHorizontally(tween(110)),
                ) {
                    SpeedLockGlyph(
                        modifier = Modifier
                            .size(13.dp)
                            .testTag("player_speed_locked_icon"),
                        color = Color(0xFFFFD873),
                    )
                }
            }

            AnimatedVisibility(
                visible = shown.holding,
                enter = fadeIn(tween(110)),
                exit = fadeOut(tween(90)),
            ) {
                BasicText(
                    text = stringResource(
                        when {
                            shown.locked -> R.string.player_speed_hint_locked
                            canLockPlaybackSpeed(shown.rate) -> R.string.player_speed_hint_slide_lock
                            else -> R.string.player_speed_hint_release_restore
                        },
                    ),
                    modifier = Modifier.testTag("player_speed_hold_hint"),
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.65f),
                            offset = Offset(0f, 1f),
                            blurRadius = 5f,
                        ),
                    ),
                )
            }
        }
    }
}

@Composable
private fun OverlappingBreathingPlayIcons(
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val phaseState = if (animate) {
        val transition = rememberInfiniteTransition(label = "speed_breathing_plays")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 920, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "speed_breathing_phase",
        )
    } else {
        null
    }

    Spacer(
        modifier
            .size(width = 19.dp, height = 15.dp)
            .drawWithCache {
                val triW = 10.5.dp.toPx()
                val triH = 13.dp.toPx()
                val halfW = triW * 0.5f
                val halfH = triH * 0.5f
                val corner = 1.9.dp.toPx()
                val edgeLen = hypot(triW, halfH)
                val ux = triW / edgeLen
                val uy = halfH / edgeLen
                val centerY = size.height * 0.5f
                // Overlap the two triangles by ~3.7dp so the left tip tucks cleanly into the right icon.
                val leftCx = 6.1.dp.toPx()
                val rightCx = 12.9.dp.toPx()

                val triangle = Path().apply {
                    moveTo(-halfW + corner * ux, -halfH + corner * uy)
                    lineTo(halfW - corner * ux, -corner * uy)
                    quadraticTo(halfW, 0f, halfW - corner * ux, corner * uy)
                    lineTo(-halfW + corner * ux, halfH - corner * uy)
                    quadraticTo(-halfW, halfH, -halfW, halfH - corner)
                    lineTo(-halfW, -halfH + corner)
                    quadraticTo(-halfW, -halfH, -halfW + corner * ux, -halfH + corner * uy)
                    close()
                }

                onDrawBehind {
                    val alphaLeft: Float
                    val alphaRight: Float
                    val scaleLeft: Float
                    val scaleRight: Float
                    val phase = phaseState?.value
                    if (phase != null) {
                        val theta = (phase * 2.0 * PI).toFloat()
                        val waveLeft = 0.5f + 0.5f * sin(theta)
                        val waveRight = 0.5f + 0.5f * sin(theta - 2.05f)
                        alphaLeft = 0.22f + 0.76f * waveLeft
                        alphaRight = 0.22f + 0.76f * waveRight
                        scaleLeft = 0.92f + 0.10f * waveLeft
                        scaleRight = 0.92f + 0.10f * waveRight
                    } else {
                        alphaLeft = 0.50f
                        alphaRight = 0.85f
                        scaleLeft = 1f
                        scaleRight = 1f
                    }

                    translate(left = leftCx, top = centerY) {
                        scale(scale = scaleLeft, pivot = Offset.Zero) {
                            drawPath(triangle, color = Color.White.copy(alpha = alphaLeft))
                        }
                    }
                    translate(left = rightCx, top = centerY) {
                        scale(scale = scaleRight, pivot = Offset.Zero) {
                            drawPath(triangle, color = Color.White.copy(alpha = alphaRight))
                        }
                    }
                }
            },
    )
}

@Composable
private fun SpeedLockGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = (w * 0.13f).coerceAtLeast(1.4f)
        val shackleW = w * 0.46f
        val shackleLeft = (w - shackleW) * 0.5f
        val bodyTop = h * 0.44f
        val shacklePath = Path().apply {
            moveTo(shackleLeft, bodyTop)
            lineTo(shackleLeft, h * 0.29f)
            arcTo(
                rect = Rect(shackleLeft, h * 0.08f, shackleLeft + shackleW, h * 0.50f),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false,
            )
            lineTo(shackleLeft + shackleW, bodyTop)
        }
        drawPath(
            path = shacklePath,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, bodyTop),
            size = Size(w * 0.72f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
        )
    }
}
