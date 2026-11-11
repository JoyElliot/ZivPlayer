// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.ZivWindowCorners
import io.github.joyelliot.zivplayer.designsystem.rememberZivWindowCorners
import kotlin.math.roundToInt

/** Only the black container expands. The original thumbnail is a fixed, cached image layer. */
@Composable
internal fun HomeVideoOpeningStage(bitmap: Bitmap?, origin: VideoFrame, frame: () -> VideoFrame,
    progress: () -> Float, windowRotation: Float = 0f, corners: ZivWindowCorners = rememberZivWindowCorners()) {
    val density = LocalDensity.current
    val path = remember { Path() }
    val targetCorners = remember(corners, windowRotation) {
        val physical = listOf(corners.topLeft, corners.topRight, corners.bottomRight, corners.bottomLeft)
        val turns = ((windowRotation / 90f).roundToInt() % 4 + 4) % 4
        List(4) { physical[(it + turns) % 4] }
    }
    Box(Modifier.fillMaxSize().testTag("home_cover_opening"), contentAlignment = AbsoluteAlignment.TopLeft) {
        // Isolate the changing rectangle so its draw invalidation cannot re-record the home page.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            val rect = frame()
            val p = progress()
            val startRadius = 12.dp.toPx()
            fun radius(index: Int) = (startRadius + (targetCorners[index] - startRadius) * p)
                .coerceIn(0f, minOf(rect.width, rect.height) / 2).let { CornerRadius(it) }
            val left = rect.centerX - rect.width / 2
            val top = rect.centerY - rect.height / 2
            if (targetCorners.all { it == targetCorners[0] }) {
                drawRoundRect(Color.Black, topLeft = Offset(left, top),
                    size = Size(rect.width, rect.height), cornerRadius = radius(0))
            } else {
                path.reset()
                path.addRoundRect(RoundRect(left, top, left + rect.width, top + rect.height,
                    radius(0), radius(1), radius(2), radius(3)))
                drawPath(path, Color.Black)
            }
        }
        Box(Modifier
            .requiredSize(with(density) { origin.width.toDp() }, with(density) { origin.height.toDp() })
            .testTag("home_opening_thumbnail")
            .graphicsLayer {
                val rect = frame()
                translationX = rect.centerX - origin.width / 2
                translationY = rect.centerY - origin.height / 2
                alpha = homeCoverOpacity(progress())
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }) {
            PreviewImage(bitmap, audio = false, Modifier.fillMaxSize())
        }
    }
}
