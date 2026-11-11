// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A lightweight image shares presentation geometry; it never owns a decoder or video Surface. */
@Composable
internal fun PlayerArtworkStage(bitmap: Bitmap?, audio: Boolean, frame: () -> VideoFrame,
    progress: () -> Float, tag: String, opacity: () -> Float = { 1f }) {
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    Canvas(Modifier.fillMaxSize().testTag(tag).graphicsLayer {
        alpha = opacity()
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }) {
        val rect = frame()
        val width = rect.width.coerceAtLeast(1f)
        val height = rect.height.coerceAtLeast(1f)
        val radius = (12.dp.toPx() * (1 - progress()) + if (audio) 24.dp.toPx() * progress() else 0f)
        withTransform({
            translate(rect.centerX, rect.centerY)
            rotate(rect.rotation, Offset.Zero)
            translate(-width / 2, -height / 2)
        }) {
            val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, width, height, CornerRadius(radius))) }
            clipPath(clip) {
                drawRect(Color(0xFF23324A), size = Size(width, height))
                if (image != null) {
                    // Crop independently at each geometry: a square tile must not become a stretched frame.
                    val scale = maxOf(width / image.width, height / image.height)
                    val sourceWidth = (width / scale).roundToInt().coerceIn(1, image.width)
                    val sourceHeight = (height / scale).roundToInt().coerceIn(1, image.height)
                    drawImage(image, srcOffset = IntOffset((image.width - sourceWidth) / 2, (image.height - sourceHeight) / 2),
                        srcSize = IntSize(sourceWidth, sourceHeight), dstSize = IntSize(width.roundToInt(), height.roundToInt()))
                } else {
                    drawArtworkPlaceholder(audio, Size(width, height))
                }
            }
        }
    }
}

internal fun DrawScope.drawArtworkPlaceholder(audio: Boolean, bounds: Size) {
    drawRect(Color(0xFF23324A), size = bounds)
    val unit = minOf(bounds.width, bounds.height) * 0.22f
    val center = Offset(bounds.width / 2, bounds.height / 2)
    if (audio) {
        drawLine(Color.White, center + Offset(unit / 2, -unit), center + Offset(unit / 2, unit), unit / 5)
        drawLine(Color.White, center + Offset(unit / 2, -unit), center + Offset(unit, -unit / 2), unit / 5)
        drawCircle(Color.White, unit / 2, center + Offset(0f, unit))
    } else {
        drawPath(Path().apply {
            moveTo(center.x - unit / 2, center.y - unit)
            lineTo(center.x + unit, center.y)
            lineTo(center.x - unit / 2, center.y + unit)
            close()
        }, Color.White)
    }
}
