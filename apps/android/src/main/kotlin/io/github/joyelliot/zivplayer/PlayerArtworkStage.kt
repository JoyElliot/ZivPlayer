// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
internal data class AmbientPalette(val glowArgb: Int, val deepArgb: Int)

internal val DefaultAmbientPalette = AmbientPalette(
    glowArgb = 0xFF243B61.toInt(),
    deepArgb = 0xFF0E1522.toInt(),
)

/** Extracts a calm, low-luminance ambient gradient palette from sampled ARGB pixels so white controls stay legible. */
internal fun deriveAmbientPalette(argbSamples: IntArray): AmbientPalette {
    if (argbSamples.isEmpty()) return DefaultAmbientPalette
    var rWeighted = 0.0
    var gWeighted = 0.0
    var bWeighted = 0.0
    var totalWeight = 0.0
    var rFallback = 0.0
    var gFallback = 0.0
    var bFallback = 0.0
    var count = 0

    for (pixel in argbSamples) {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha < 128) continue
        val r = ((pixel ushr 16) and 0xFF) / 255.0
        val g = ((pixel ushr 8) and 0xFF) / 255.0
        val b = (pixel and 0xFF) / 255.0
        rFallback += r
        gFallback += g
        bFallback += b
        count++

        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val chroma = cMax - cMin
        val sat = if (cMax > 0.001) chroma / cMax else 0.0
        val midTone = 1.0 - kotlin.math.abs(cMax - 0.58)
        val weight = (sat * sat * 3.0 + 0.12) * midTone.coerceAtLeast(0.15)
        rWeighted += r * weight
        gWeighted += g * weight
        bWeighted += b * weight
        totalWeight += weight
    }
    if (count == 0) return DefaultAmbientPalette

    val baseR = if (totalWeight > 0.0) (rWeighted / totalWeight).toFloat() else (rFallback / count).toFloat()
    val baseG = if (totalWeight > 0.0) (gWeighted / totalWeight).toFloat() else (gFallback / count).toFloat()
    val baseB = if (totalWeight > 0.0) (bWeighted / totalWeight).toFloat() else (bFallback / count).toFloat()

    fun tune(rIn: Float, gIn: Float, bIn: Float, targetPeak: Float, satBoost: Float): Int {
        val avg = (rIn + gIn + bIn) / 3f
        val sr = (avg + (rIn - avg) * satBoost).coerceIn(0f, 1f)
        val sg = (avg + (gIn - avg) * satBoost).coerceIn(0f, 1f)
        val sb = (avg + (bIn - avg) * satBoost).coerceIn(0f, 1f)
        val lum = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
        val scale = if (lum > 0.001f) (targetPeak / lum).coerceAtMost(1.8f) else 0f
        val r = (sr * scale).coerceIn(0.04f, 0.52f)
        val g = (sg * scale).coerceIn(0.04f, 0.52f)
        val b = (sb * scale).coerceIn(0.06f, 0.58f)
        return (0xFF shl 24) or
            ((r * 255f).roundToInt() shl 16) or
            ((g * 255f).roundToInt() shl 8) or
            (b * 255f).roundToInt()
    }

    return AmbientPalette(
        glowArgb = tune(baseR, baseG, baseB, targetPeak = 0.26f, satBoost = 1.25f),
        deepArgb = tune(baseR, baseG, baseB, targetPeak = 0.10f, satBoost = 1.05f),
    )
}

private fun sampleBitmapPixels(bitmap: Bitmap): IntArray {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return IntArray(0)
    val cols = min(12, w)
    val rows = min(12, h)
    val result = IntArray(cols * rows)
    var index = 0
    for (row in 0 until rows) {
        val y = ((row + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
        for (col in 0 until cols) {
            val x = ((col + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
            result[index++] = bitmap.getPixel(x, y)
        }
    }
    return result
}

@Composable
internal fun AudioAmbientBackdrop(
    bitmap: Bitmap?,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val palette by produceState(DefaultAmbientPalette, bitmap) {
        value = if (bitmap == null) {
            DefaultAmbientPalette
        } else {
            withContext(Dispatchers.Default) {
                runCatching { deriveAmbientPalette(sampleBitmapPixels(bitmap)) }.getOrDefault(DefaultAmbientPalette)
            }
        }
    }
    val glow by animateColorAsState(Color(palette.glowArgb), tween(480), label = "audio_ambient_glow")
    val deep by animateColorAsState(Color(palette.deepArgb), tween(480), label = "audio_ambient_deep")
    Canvas(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = progress().coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        drawRect(
            Brush.verticalGradient(
                listOf(deep, Color(0xFF0A0D14), Color(0xFF06080D)),
            ),
        )
        val radius = max(size.width, size.height) * 0.78f
        drawRect(
            Brush.radialGradient(
                colors = listOf(glow.copy(alpha = 0.76f), glow.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 0.36f),
                radius = radius.coerceAtLeast(1f),
            ),
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(glow.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(size.width * 0.22f, size.height * 0.84f),
                radius = (radius * 0.72f).coerceAtLeast(1f),
            ),
        )
    }
}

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
        val radius = (14.dp.toPx() * (1 - progress()) + if (audio) 28.dp.toPx() * progress() else 0f)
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
    drawRect(
        Brush.linearGradient(
            listOf(Color(0xFF283A56), Color(0xFF172030)),
            start = Offset.Zero,
            end = Offset(bounds.width, bounds.height),
        ),
        size = bounds,
    )
    val unit = minOf(bounds.width, bounds.height) * 0.22f
    val center = Offset(bounds.width / 2, bounds.height / 2)
    val tint = Color.White.copy(alpha = 0.92f)
    if (audio) {
        drawLine(tint, center + Offset(unit * 0.45f, -unit), center + Offset(unit * 0.45f, unit * 0.85f), unit * 0.24f, cap = StrokeCap.Round)
        drawLine(tint, center + Offset(unit * 0.45f, -unit), center + Offset(unit * 1.05f, -unit * 0.45f), unit * 0.24f, cap = StrokeCap.Round)
        drawCircle(tint, unit * 0.48f, center + Offset(-unit * 0.05f, unit * 0.85f))
    } else {
        val play = Path().apply {
            moveTo(center.x - unit * 0.48f, center.y - unit * 0.86f)
            lineTo(center.x + unit * 0.90f, center.y)
            lineTo(center.x - unit * 0.48f, center.y + unit * 0.86f)
            close()
        }
        drawPath(play, tint, style = Fill)
        drawPath(play, tint, style = Stroke(width = unit * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
