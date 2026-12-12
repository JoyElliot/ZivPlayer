// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*
import kotlin.math.min

/** Provides the enclosing [AnimatedVisibilityScope] so [PlayerSidePanel] slides symmetrically on enter and exit. */
val LocalPlayerPanelVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** In-window panel: layout, pointer coordinates and insets inherit the player's rotation. */
@Composable
internal fun PlayerSidePanel(
    title: String,
    closeDescription: String,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
    insets: WindowInsets = WindowInsets.safeDrawing,
    content: @Composable ColumnScope.(bottomPadding: Dp) -> Unit,
) {
    BackHandler { (onBack ?: onDismiss)() }
    val visibilityScope = LocalPlayerPanelVisibilityScope.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val standaloneProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = ZivMotion.StandardSpring,
        label = "player_panel_standalone",
    )
    ZivTheme(ZivAppearance.DARK, applySystemBars = false) {
        BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = title }) {
            val scrimAlpha = if (visibilityScope != null) 0.34f else 0.34f * standaloneProgress
            Box(
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
            )
            val width = (maxWidth * if (maxWidth > 600.dp) 0.46f else 0.90f).coerceAtMost(420.dp)
            val density = LocalDensity.current
            val maxSlidePx = with(density) { 40.dp.roundToPx() }
            val bottomPadding = with(density) { insets.getBottom(this).toDp() } + 16.dp
            val layoutDirection = LocalLayoutDirection.current
            val panelMotion = if (visibilityScope != null) {
                with(visibilityScope) {
                    Modifier.animateEnterExit(
                        enter = slideInHorizontally(spring(dampingRatio = 0.88f, stiffness = 440f)) { minOf(it / 8, maxSlidePx) },
                        exit = slideOutHorizontally(tween(140)) { minOf(it / 8, maxSlidePx) },
                    )
                }
            } else {
                Modifier.graphicsLayer {
                    translationX = (1f - standaloneProgress) * 56.dp.toPx()
                    alpha = standaloneProgress
                }
            }
            Column(
                Modifier
                    .testTag("player_side_panel_surface")
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .fillMaxHeight()
                    .then(panelMotion)
                    .clip(ZivShapes.SidePanel)
                    .background(Color(0xEB151A24))
                    .drawWithContent {
                        drawContent()
                        val strokeWidth = 0.75.dp.toPx()
                        if (size.width <= strokeWidth || size.height <= strokeWidth) return@drawWithContent
                        val halfStroke = strokeWidth / 2f
                        val r = min(28.dp.toPx(), min(size.width, size.height) / 2f)
                        val innerR = (r - halfStroke).coerceAtLeast(0f)
                        val path = Path().apply {
                            if (layoutDirection == LayoutDirection.Ltr) {
                                if (innerR > 0f) {
                                    arcTo(
                                        rect = Rect(
                                            left = halfStroke,
                                            top = halfStroke,
                                            right = halfStroke + 2f * innerR,
                                            bottom = halfStroke + 2f * innerR,
                                        ),
                                        startAngleDegrees = 270f,
                                        sweepAngleDegrees = -90f,
                                        forceMoveTo = false,
                                    )
                                } else {
                                    moveTo(halfStroke, halfStroke)
                                }
                                lineTo(halfStroke, (size.height - r).coerceAtLeast(halfStroke))
                                if (innerR > 0f) {
                                    arcTo(
                                        rect = Rect(
                                            left = halfStroke,
                                            top = size.height - halfStroke - 2f * innerR,
                                            right = halfStroke + 2f * innerR,
                                            bottom = size.height - halfStroke,
                                        ),
                                        startAngleDegrees = 180f,
                                        sweepAngleDegrees = -90f,
                                        forceMoveTo = false,
                                    )
                                }
                            } else {
                                val rightEdge = size.width - halfStroke
                                if (innerR > 0f) {
                                    arcTo(
                                        rect = Rect(
                                            left = rightEdge - 2f * innerR,
                                            top = halfStroke,
                                            right = rightEdge,
                                            bottom = halfStroke + 2f * innerR,
                                        ),
                                        startAngleDegrees = 270f,
                                        sweepAngleDegrees = 90f,
                                        forceMoveTo = false,
                                    )
                                } else {
                                    moveTo(rightEdge, halfStroke)
                                }
                                lineTo(rightEdge, (size.height - r).coerceAtLeast(halfStroke))
                                if (innerR > 0f) {
                                    arcTo(
                                        rect = Rect(
                                            left = rightEdge - 2f * innerR,
                                            top = size.height - halfStroke - 2f * innerR,
                                            right = rightEdge,
                                            bottom = size.height - halfStroke,
                                        ),
                                        startAngleDegrees = 0f,
                                        sweepAngleDegrees = 90f,
                                        forceMoveTo = false,
                                    )
                                }
                            }
                        }
                        drawPath(
                            path = path,
                            color = Color.White.copy(alpha = 0.12f),
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                        )
                    }
                    .pointerInput(Unit) { detectTapGestures { } }
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(top = 6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) ZivPlaybackIconButton(ZivPlaybackIcon.BACK, stringResource(R.string.player_back), onBack)
                    ZivPlaybackText(title, Modifier.weight(1f).padding(start = if (onBack == null) 8.dp else 0.dp), title = true, compact = true)
                    ZivPlaybackIconButton(ZivPlaybackIcon.CLOSE, closeDescription, onDismiss)
                }
                Box(Modifier.fillMaxWidth().height(0.6.dp).background(Color.White.copy(alpha = 0.08f)))
                content(bottomPadding)
            }
        }
    }
}
