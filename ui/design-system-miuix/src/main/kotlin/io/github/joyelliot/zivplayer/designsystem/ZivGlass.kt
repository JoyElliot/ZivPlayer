// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalHomeBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalNavigationStyle = staticCompositionLocalOf { ZivNavigationStyle.LIQUID_GLASS }

enum class ZivNavigationStyle { LIQUID_GLASS, SIMPLE }

/** Stable dock insets avoid a jump when fullscreen system bars hide and reappear. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ZivHomeScaffold(style: ZivNavigationStyle = ZivNavigationStyle.LIQUID_GLASS,
    bottomBar: @Composable ColumnScope.() -> Unit, content: @Composable (Dp) -> Unit) {
    val background = MiuixTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop { drawRect(background); drawContent() }
    val glass = style == ZivNavigationStyle.LIQUID_GLASS
    var bottomHeight by remember { mutableIntStateOf(0) }
    val bottomPadding = with(LocalDensity.current) { bottomHeight.toDp() }
    val expansion = LocalZivLibraryRowExpansion.current
    val bars = ZivInsets.barsAndCutout
    val ime = ZivInsets.ime
    Box(Modifier.fillMaxSize().background(background)
        .windowInsetsPadding(ZivInsets.barsAndCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .windowInsetsPadding(ZivInsets.ime)) {
        // Capture only page content. Glass and the persistent video layer never sample themselves.
        Box(Modifier.fillMaxSize().then(if (glass) Modifier.layerBackdrop(backdrop) else Modifier)) { content(bottomPadding) }
        CompositionLocalProvider(LocalHomeBackdrop provides if (glass) backdrop else null,
            LocalNavigationStyle provides style) {
            val uncover = if (expansion == null) Modifier else Modifier.graphicsLayer {
                // A partially covered row can be clicked just above the floating dock.
                val overlap = size.height + maxOf(bars.getBottom(this), ime.getBottom(this)) - expansion.spaceBelow
                translationY = overlap.coerceAtLeast(0f) * expansion.progress()
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(uncover).onSizeChanged { bottomHeight = it.height }, content = bottomBar)
        }
    }
}
