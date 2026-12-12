// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toIntSize
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalHomeBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalNavigationStyle = staticCompositionLocalOf { ZivNavigationStyle.LIQUID_GLASS }

enum class ZivNavigationStyle { LIQUID_GLASS, SIMPLE }

/** Stable dock insets avoid a jump when fullscreen system bars hide and reappear. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ZivHomeScaffold(style: ZivNavigationStyle = ZivNavigationStyle.LIQUID_GLASS,
    bottomBar: @Composable ColumnScope.() -> Unit, content: @Composable (Dp) -> Unit) {
    val background = MiuixTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop { drawRect(background); drawContent() }
    val dockSnapshotLayer = rememberGraphicsLayer()
    val glass = style == ZivNavigationStyle.LIQUID_GLASS
    var bottomHeight by remember { mutableIntStateOf(0) }
    val bottomPadding = with(LocalDensity.current) { bottomHeight.toDp() }
    val expansion = LocalZivLibraryRowExpansion.current
    val bars = ZivInsets.barsAndCutout
    val ime = ZivInsets.ime
    // Capture the frosted dock once on the resting frame (p = 0) when a video row starts expanding,
    // then detach layerBackdrop and replay the cached dock layer so expansion never reallocates a
    // full-height offscreen texture or re-runs blur/lens shaders on every frame.
    var capturedExpansion by remember { mutableStateOf<ZivLibraryRowExpansion?>(null) }
    LaunchedEffect(expansion) {
        if (expansion == null && capturedExpansion != null) {
            capturedExpansion = null
        }
    }
    val dockFrozen = glass && expansion != null && capturedExpansion === expansion
    val recordHomeBackdrop = glass && !dockFrozen
    Box(Modifier.fillMaxSize().background(background)
        .windowInsetsPadding(ZivInsets.barsAndCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .windowInsetsPadding(ZivInsets.ime)) {
        // Capture only page content. Glass and the persistent video layer never sample themselves.
        Box(Modifier.fillMaxSize().then(if (recordHomeBackdrop) Modifier.layerBackdrop(backdrop) else Modifier)) { content(bottomPadding) }
        CompositionLocalProvider(LocalHomeBackdrop provides if (glass) backdrop else null,
            LocalNavigationStyle provides style) {
            val uncover = if (expansion == null) Modifier else Modifier.graphicsLayer {
                // A partially covered row can be clicked just above the floating dock.
                val overlap = size.height + maxOf(bars.getBottom(this), ime.getBottom(this)) - expansion.spaceBelow
                translationY = overlap.coerceAtLeast(0f) * expansion.progress()
            }
            val freezeDock = if (!glass || expansion == null) Modifier else Modifier.drawWithContent {
                val targetSize = size.toIntSize()
                if (targetSize.width <= 0 || targetSize.height <= 0) {
                    drawContent()
                    return@drawWithContent
                }
                if (capturedExpansion === expansion) {
                    drawLayer(dockSnapshotLayer)
                } else {
                    dockSnapshotLayer.record(size = targetSize) {
                        this@drawWithContent.drawContent()
                    }
                    capturedExpansion = expansion
                    drawLayer(dockSnapshotLayer)
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .then(uncover)
                    .then(freezeDock)
                    .onSizeChanged { bottomHeight = it.height },
                content = bottomBar,
            )
        }
    }
}
