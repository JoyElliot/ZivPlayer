// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.os.Build
import android.view.WindowInsets.Type
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.github.joyelliot.zivplayer.designsystem.ZivInsetSources

/** Preserve the entry home layout even when system insets arrive ahead of the rotated window. */
internal class PlayerHomeInsetLatch {
    private var entry: PlayerSafeArea? = null
    fun resolve(source: PlayerSafeArea, ready: Boolean, hold: Boolean, turns: Int): PlayerSafeArea {
        val logical = source.turned(-turns)
        if (ready && (!hold || entry == null)) entry = logical
        return entry ?: logical
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun rememberPlayerHomeInsets(basis: PlayerRotationBasis?, canvas: PlayerCanvasGeometry, openingImeBottom: Int? = null): ZivInsetSources {
    val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    val navigation = WindowInsets.navigationBarsIgnoringVisibility
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val view = LocalView.current
    val barsLatch = remember(canvas.width, canvas.height, density) { PlayerHomeInsetLatch() }
    val navLatch = remember(canvas.width, canvas.height, density) { PlayerHomeInsetLatch() }
    val currentCanvas = rememberUpdatedState(canvas)
    val hold = rememberUpdatedState(basis != null)
    val keyboardAtClick = rememberUpdatedState(openingImeBottom)
    // The provider is static: replacing its value invalidates the entire retained home tree.
    // Derive structural pixel values so toggling hold/openingImeBottom never invalidates
    // ZivHomeScaffold layout when the resolved inset pixels are unchanged (e.g. IME=0 -> 0).
    return remember(view, bars, navigation, ime, barsLatch, navLatch, density) {
        fun stable(source: WindowInsets, types: Int, latch: PlayerHomeInsetLatch): WindowInsets {
            val resolvedArea = derivedStateOf {
                val activeCanvas = currentCanvas.value
                val observed = PlayerSafeArea(
                    source.getLeft(density, LayoutDirection.Ltr),
                    source.getTop(density),
                    source.getRight(density, LayoutDirection.Ltr),
                    source.getBottom(density),
                )
                val snapshot = view.rootWindowInsets
                val frame = if (Build.VERSION.SDK_INT >= 35) snapshot?.frame else null
                val ready = snapshot != null && (frame == null || frame.width == activeCanvas.windowWidth && frame.height == activeCanvas.windowHeight)
                val native = snapshot?.getInsetsIgnoringVisibility(types)
                latch.resolve(
                    native?.let { PlayerSafeArea(it.left, it.top, it.right, it.bottom) } ?: observed,
                    ready,
                    hold.value,
                    activeCanvas.turns,
                )
            }
            return object : WindowInsets {
                override fun getLeft(density: Density, layoutDirection: LayoutDirection) = resolvedArea.value.left
                override fun getTop(density: Density) = resolvedArea.value.top
                override fun getRight(density: Density, layoutDirection: LayoutDirection) = resolvedArea.value.right
                override fun getBottom(density: Density) = resolvedArea.value.bottom
            }
        }
        val stableBars = stable(bars, Type.systemBars() or Type.displayCutout(), barsLatch)
        val stableNavigation = stable(navigation, Type.navigationBars(), navLatch)
        val resolvedKeyboard = derivedStateOf {
            val held = hold.value
            val left = if (held) 0 else ime.getLeft(density, LayoutDirection.Ltr)
            val top = if (held) 0 else ime.getTop(density)
            val right = if (held) 0 else ime.getRight(density, LayoutDirection.Ltr)
            val bottom = keyboardAtClick.value ?: if (held) 0 else ime.getBottom(density)
            PlayerSafeArea(left, top, right, bottom)
        }
        val keyboard = object : WindowInsets {
            override fun getLeft(density: Density, layoutDirection: LayoutDirection) = resolvedKeyboard.value.left
            override fun getTop(density: Density) = resolvedKeyboard.value.top
            override fun getRight(density: Density, layoutDirection: LayoutDirection) = resolvedKeyboard.value.right
            override fun getBottom(density: Density) = resolvedKeyboard.value.bottom
        }
        ZivInsetSources(stableBars.union(keyboard), stableBars, stableNavigation, keyboard)
    }
}
