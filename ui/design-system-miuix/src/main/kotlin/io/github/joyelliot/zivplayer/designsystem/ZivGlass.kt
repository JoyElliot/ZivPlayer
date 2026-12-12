// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalHomeBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalNavigationStyle = staticCompositionLocalOf { ZivNavigationStyle.LIQUID_GLASS }

/** Tracks the floating bottom dock coordinates without triggering recomposition. */
@Stable
class ZivHomeDockAnchor {
    var coordinates: LayoutCoordinates? = null
}

val LocalZivHomeDockAnchor = staticCompositionLocalOf<ZivHomeDockAnchor?> { null }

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
    val dockAnchor = LocalZivHomeDockAnchor.current
    Box(Modifier.fillMaxSize().background(background)
        .windowInsetsPadding(ZivInsets.barsAndCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .windowInsetsPadding(ZivInsets.ime)) {
        // Capture only page content. Glass and the persistent video layer never sample themselves.
        Box(Modifier.fillMaxSize().then(if (glass) Modifier.layerBackdrop(backdrop) else Modifier)) { content(bottomPadding) }
        CompositionLocalProvider(LocalHomeBackdrop provides if (glass) backdrop else null,
            LocalNavigationStyle provides style) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .then(if (dockAnchor == null) Modifier else Modifier.onGloballyPositioned { dockAnchor.coordinates = it })
                    .onSizeChanged { bottomHeight = it.height },
                content = bottomBar,
            )
        }
    }
}
