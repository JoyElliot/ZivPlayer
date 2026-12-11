// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import io.github.joyelliot.zivplayer.designsystem.LocalZivLibraryRowExpansion
import io.github.joyelliot.zivplayer.designsystem.ZivLibraryRowExpansion
import io.github.joyelliot.zivplayer.designsystem.ZivLibraryRowGutter
import io.github.joyelliot.zivplayer.designsystem.ZivWindowCorners
import io.github.joyelliot.zivplayer.designsystem.rememberZivWindowCorners
import kotlin.math.roundToInt

/** Give the home viewport exactly the extra space occupied by the expanding list item. */
@Composable
internal fun HomeRowExpansionLayout(origin: HomePreviewOrigin?, window: IntSize, progress: () -> Float,
    windowRotation: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val source = origin?.row
    val expansion = if (source == null) null else {
        val corners = rememberZivWindowCorners()
        val gutter = with(LocalDensity.current) { ZivLibraryRowGutter.roundToPx() }
        remember(origin, window, windowRotation, corners, progress, gutter) {
            val physical = listOf(corners.topLeft, corners.topRight, corners.bottomRight, corners.bottomLeft)
            val turns = Math.floorMod((windowRotation / 90f).roundToInt(), 4)
            fun corner(i: Int) = physical[(i + turns) % 4]
            val row = origin.frame
            ZivLibraryRowExpansion(source, origin.rowHeight, (window.height - row.height).roundToInt().coerceAtLeast(0),
                progress, ZivWindowCorners(corner(0), corner(1), corner(2), corner(3)),
                leftInset = (row.centerX - row.width / 2 - gutter).roundToInt().coerceAtLeast(0),
                rightInset = (window.width - row.centerX - row.width / 2 - gutter).roundToInt().coerceAtLeast(0),
                spaceBelow = (window.height - row.centerY - row.height / 2).roundToInt())
        }
    }
    CompositionLocalProvider(LocalZivLibraryRowExpansion provides expansion) {
        Layout(content = content, modifier = Modifier.clipToBounds()
            .then(if (expansion == null) Modifier else Modifier.testTag("home_cover_opening"))
            .then(modifier)) { measurables, constraints ->
            val home = measurables.single()
            if (origin == null || expansion == null) {
                val child = home.measure(constraints)
                layout(child.width, child.height) { child.place(0, 0) }
            } else {
                val row = origin.frame
                val p = progress()
                val frame = homeRowFrame(window.width.toFloat(), window.height.toFloat(), row, p)
                val up = ((row.centerY - row.height / 2) - (frame.centerY - frame.height / 2)).roundToInt()
                // The row closes its own side gutters. Also reclaim any safe inset outside its parent.
                val left = expansion.addedLeft()
                val child = home.measure(Constraints.fixed(window.width + left + expansion.addedRight(), window.height + expansion.addedHeight()))
                layout(window.width, window.height) { child.place(-left, -up) }
            }
        }
    }
}
