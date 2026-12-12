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
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*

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
    content: @Composable ColumnScope.() -> Unit,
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
            val width = (maxWidth * if (maxWidth > 600.dp) 0.46f else 0.92f).coerceAtMost(420.dp)
            val maxSlidePx = with(LocalDensity.current) { 40.dp.roundToPx() }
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
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .fillMaxHeight()
                    .then(panelMotion)
                    .clip(ZivShapes.SidePanel)
                    .background(Color(0xEB151A24))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), ZivShapes.SidePanel)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) ZivPlaybackIconButton(ZivPlaybackIcon.BACK, stringResource(R.string.player_back), onBack)
                    ZivPlaybackText(title, Modifier.weight(1f).padding(start = if (onBack == null) 8.dp else 0.dp), title = true, compact = true)
                    ZivPlaybackIconButton(ZivPlaybackIcon.CLOSE, closeDescription, onDismiss)
                }
                content()
            }
        }
    }
}
