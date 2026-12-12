// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

enum class ZivPlaybackIcon { PLAY, PAUSE, BACK, MORE, PREVIOUS, NEXT, LIST, GRID, FULLSCREEN, FOLDER, CLOSE, CHECK, AUDIO, SUBTITLES, LOCK, UNLOCK, FIT, SPEED, REPEAT, SHUFFLE, INFO, VOLUME, BRIGHTNESS, SEARCH, SORT, SETTINGS, HISTORY, ADD, PIP, DELETE, SHARE, FAVORITE, HIDE, SELECT_ALL, TIMER, LOOP_AB, CAMERA, SKIP_INTRO, ROTATE_CW, FLIP_H, FLIP_V, CHEVRON_RIGHT }

/** Small source-owned icons keep playback controls independent of a second UI toolkit. */
@Composable
fun ZivPlaybackIconButton(
    icon: ZivPlaybackIcon,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false,
    color: Color = Color.White,
    buttonSize: Dp = if (prominent) 58.dp else 48.dp,
    glyphSize: Dp = if (prominent) 32.dp else 24.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f,
        ZivMotion.QuickSpring, label = "playback press")
    val highlightAlpha by animateFloatAsState(
        when {
            !enabled -> 0f
            pressed -> if (prominent) 0.24f else 0.16f
            focused -> 0.28f
            prominent -> 0.15f
            else -> 0f
        },
        ZivMotion.QuickSpring,
        label = "playback highlight",
    )
    Box(
        modifier.size(buttonSize).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .background(color.copy(alpha = highlightAlpha))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        ZivPlaybackGlyph(icon, Modifier.size(glyphSize), enabled, color)
    }
}

@Composable
fun ZivPlaybackGlyph(icon: ZivPlaybackIcon, modifier: Modifier = Modifier.size(24.dp), enabled: Boolean = true, color: Color = Color.White) {
    if (icon == ZivPlaybackIcon.PLAY || icon == ZivPlaybackIcon.PAUSE) {
        AnimatedPlayPauseGlyph(icon == ZivPlaybackIcon.PAUSE, modifier, enabled, color)
        return
    }
    Canvas(modifier) {
        val ink = color.copy(alpha = if (enabled) color.alpha else color.alpha * 0.35f)
        val unit = size.minDimension / 24f
        val strokeWidth = 1.85f * unit
        val halfStroke = strokeWidth / 2f / unit
        val roundStroke = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(
            ink, Offset(x1 * unit, y1 * unit), Offset(x2 * unit, y2 * unit), strokeWidth, StrokeCap.Round,
        )
        fun roundedTrianglePath(
            a: Offset,
            b: Offset,
            c: Offset,
            corner: Float = 1.6f * unit,
        ): Path {
            val pts = arrayOf(a * unit, b * unit, c * unit)
            fun segment(from: Offset, to: Offset, dist: Float): Offset {
                val dx = to.x - from.x
                val dy = to.y - from.y
                val len = hypot(dx, dy).coerceAtLeast(0.001f)
                val step = dist.coerceAtMost(len * 0.4f)
                return Offset(from.x + dx * (step / len), from.y + dy * (step / len))
            }
            return Path().apply {
                for (i in pts.indices) {
                    val prev = pts[(i + 2) % 3]
                    val curr = pts[i]
                    val next = pts[(i + 1) % 3]
                    val startPt = segment(curr, prev, corner)
                    val endPt = segment(curr, next, corner)
                    if (i == 0) moveTo(startPt.x, startPt.y) else lineTo(startPt.x, startPt.y)
                    quadraticTo(curr.x, curr.y, endPt.x, endPt.y)
                }
                close()
            }
        }
        fun horizontalTriangle(tipX: Float, baseX: Float, halfH: Float, corner: Float = 1.6f * unit): Path =
            roundedTrianglePath(
                Offset(baseX, 12f - halfH),
                Offset(tipX, 12f),
                Offset(baseX, 12f + halfH),
                corner,
            )
        fun verticalTriangle(tipY: Float, baseY: Float, halfW: Float, corner: Float = 1.2f * unit): Path =
            roundedTrianglePath(
                Offset(12f - halfW, baseY),
                Offset(12f, tipY),
                Offset(12f + halfW, baseY),
                corner,
            )
        when (icon) {
            ZivPlaybackIcon.SEARCH -> {
                drawCircle(ink, 7f * unit, Offset(10f * unit, 10f * unit), style = roundStroke)
                line(15.2f, 15.2f, 20.5f, 20.5f)
            }
            ZivPlaybackIcon.SORT -> { line(4f, 6f, 20f, 6f); line(4f, 12f, 15f, 12f); line(4f, 18f, 10f, 18f) }
            ZivPlaybackIcon.ADD -> { line(12f, 4.5f, 12f, 19.5f); line(4.5f, 12f, 19.5f, 12f) }
            ZivPlaybackIcon.SETTINGS -> {
                listOf(6f, 12f, 18f).forEach { line(3.5f, it, 20.5f, it) }
                listOf(Offset(8f, 6f), Offset(16f, 12f), Offset(10f, 18f)).forEach {
                    drawCircle(ink, 2.5f * unit, it * unit)
                }
            }
            ZivPlaybackIcon.HISTORY -> {
                drawArc(ink, -90f, 300f, false, Offset(3f * unit, 3f * unit), Size(18f * unit, 18f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(12f * unit, 7f * unit)
                    lineTo(12f * unit, 12f * unit)
                    lineTo(16f * unit, 14f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.PIP -> {
                drawRoundRect(ink, Offset(2.5f * unit, 4.5f * unit), Size(19f * unit, 15f * unit), CornerRadius(3.5f * unit), style = roundStroke)
                drawRoundRect(ink, Offset(12f * unit, 11f * unit), Size(7f * unit, 5.8f * unit), CornerRadius(1.8f * unit))
            }
            ZivPlaybackIcon.PLAY -> drawPath(horizontalTriangle(18.5f, 8.5f, 6.2f), ink, style = Fill)
            ZivPlaybackIcon.PAUSE -> {
                drawRoundRect(ink, Offset(6f * unit, 5f * unit), Size(4f * unit, 14f * unit), CornerRadius(1.8f * unit))
                drawRoundRect(ink, Offset(14f * unit, 5f * unit), Size(4f * unit, 14f * unit), CornerRadius(1.8f * unit))
            }
            ZivPlaybackIcon.BACK -> {
                drawPath(Path().apply {
                    moveTo(10.5f * unit, 5.5f * unit)
                    lineTo(4f * unit, 12f * unit)
                    lineTo(10.5f * unit, 18.5f * unit)
                }, ink, style = roundStroke)
                line(4.8f, 12f, 20f, 12f)
            }
            ZivPlaybackIcon.MORE -> listOf(5.5f, 12f, 18.5f).forEach { drawCircle(ink, 1.7f * unit, Offset(12f * unit, it * unit)) }
            ZivPlaybackIcon.PREVIOUS -> {
                drawPath(horizontalTriangle(8.2f, 17.5f, 6.2f), ink, style = Fill)
                line(5.5f, 6f, 5.5f, 18f)
            }
            ZivPlaybackIcon.NEXT -> {
                drawPath(horizontalTriangle(15.8f, 6.5f, 6.2f), ink, style = Fill)
                line(18.5f, 6f, 18.5f, 18f)
            }
            ZivPlaybackIcon.LIST -> listOf(6f, 12f, 18f).forEach { line(8f, it, 20.5f, it); drawCircle(ink, 1.2f * unit, Offset(3.5f * unit, it * unit)) }
            ZivPlaybackIcon.FULLSCREEN -> {
                val c = 1.2f
                listOf(
                    Path().apply {
                        moveTo(4f * unit, 9f * unit); lineTo(4f * unit, (4.5f + c) * unit)
                        quadraticTo(4f * unit, 4.5f * unit, (4f + c) * unit, 4.5f * unit); lineTo(8.5f * unit, 4.5f * unit)
                    },
                    Path().apply {
                        moveTo(15.5f * unit, 4.5f * unit); lineTo((20f - c) * unit, 4.5f * unit)
                        quadraticTo(20f * unit, 4.5f * unit, 20f * unit, (4.5f + c) * unit); lineTo(20f * unit, 9f * unit)
                    },
                    Path().apply {
                        moveTo(4f * unit, 15f * unit); lineTo(4f * unit, (19.5f - c) * unit)
                        quadraticTo(4f * unit, 19.5f * unit, (4f + c) * unit, 19.5f * unit); lineTo(8.5f * unit, 19.5f * unit)
                    },
                    Path().apply {
                        moveTo(15.5f * unit, 19.5f * unit); lineTo((20f - c) * unit, 19.5f * unit)
                        quadraticTo(20f * unit, 19.5f * unit, 20f * unit, (19.5f - c) * unit); lineTo(20f * unit, 15f * unit)
                    },
                ).forEach { drawPath(it, ink, style = roundStroke) }
            }
            ZivPlaybackIcon.FOLDER -> drawPath(Path().apply {
                val r = 2.2f
                moveTo(3.5f * unit, (6.5f + r) * unit)
                quadraticTo(3.5f * unit, 6.5f * unit, (3.5f + r) * unit, 6.5f * unit)
                lineTo(8.8f * unit, 6.5f * unit)
                quadraticTo(9.8f * unit, 6.5f * unit, 10.45f * unit, 7.24f * unit)
                lineTo(11.35f * unit, 8.26f * unit)
                quadraticTo(12f * unit, 9f * unit, 13f * unit, 9f * unit)
                lineTo((20.5f - r) * unit, 9f * unit)
                quadraticTo(20.5f * unit, 9f * unit, 20.5f * unit, (9f + r) * unit)
                lineTo(20.5f * unit, (18.5f - r) * unit)
                quadraticTo(20.5f * unit, 18.5f * unit, (20.5f - r) * unit, 18.5f * unit)
                lineTo((3.5f + r) * unit, 18.5f * unit)
                quadraticTo(3.5f * unit, 18.5f * unit, 3.5f * unit, (18.5f - r) * unit)
                close()
            }, ink, style = roundStroke)
            ZivPlaybackIcon.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            ZivPlaybackIcon.CHECK -> drawPath(Path().apply {
                moveTo(4.8f * unit, 12.4f * unit)
                lineTo(9.4f * unit, 17f * unit)
                lineTo(19.2f * unit, 6.8f * unit)
            }, ink, style = roundStroke)
            ZivPlaybackIcon.AUDIO -> {
                drawCircle(ink, 2.6f * unit, Offset(7.5f * unit, 17.2f * unit), style = roundStroke)
                drawCircle(ink, 2.6f * unit, Offset(16.5f * unit, 15.6f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(10.1f * unit, 17.2f * unit)
                    lineTo(10.1f * unit, 8.2f * unit)
                    quadraticTo(10.1f * unit, 6.8f * unit, 11.5f * unit, 6.49f * unit)
                    lineTo(17.7f * unit, 5.11f * unit)
                    quadraticTo(19.1f * unit, 4.8f * unit, 19.1f * unit, 6.2f * unit)
                    lineTo(19.1f * unit, 15.6f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.SUBTITLES -> {
                drawRoundRect(ink, Offset(3f * unit, 5f * unit), Size(18f * unit, 14f * unit), CornerRadius(3.5f * unit), style = roundStroke)
                line(6.5f, 11f, 10.5f, 11f); line(13.5f, 11f, 17.5f, 11f)
                line(6.5f, 15f, 14f, 15f); line(16.8f, 15f, 17.5f, 15f)
            }
            ZivPlaybackIcon.LOCK, ZivPlaybackIcon.UNLOCK -> {
                drawRoundRect(ink, Offset(5f * unit, 11f * unit), Size(14f * unit, 9.5f * unit), CornerRadius(3.2f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(8f * unit, 11f * unit)
                    if (icon == ZivPlaybackIcon.LOCK) {
                        lineTo(8f * unit, 7f * unit)
                        cubicTo(8f * unit, 1.5f * unit, 16f * unit, 1.5f * unit, 16f * unit, 7f * unit)
                        lineTo(16f * unit, 11f * unit)
                    } else {
                        lineTo(8f * unit, 5.8f * unit)
                        cubicTo(8f * unit, 1.2f * unit, 15.8f * unit, 1.2f * unit, 16f * unit, 6.5f * unit)
                    }
                }, ink, style = roundStroke)
                drawCircle(ink, 1.5f * unit, Offset(12f * unit, 15.8f * unit))
            }
            ZivPlaybackIcon.FIT -> {
                drawRoundRect(ink, Offset(2.5f * unit, 5f * unit), Size(19f * unit, 14f * unit), CornerRadius(3.5f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(5.5f * unit, 10.5f * unit)
                    lineTo(5.5f * unit, 8f * unit)
                    lineTo(8.5f * unit, 8f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(18.5f * unit, 13.5f * unit)
                    lineTo(18.5f * unit, 16f * unit)
                    lineTo(15.5f * unit, 16f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.SPEED -> {
                drawArc(ink, 145f, 250f, false, Offset(3f * unit, 3f * unit), Size(18f * unit, 18f * unit), style = roundStroke)
                line(12f, 12.5f, 16.5f, 7.5f)
                drawCircle(ink, 1.7f * unit, Offset(12f * unit, 12.5f * unit))
            }
            ZivPlaybackIcon.REPEAT -> {
                val r = 2.2f
                drawPath(Path().apply {
                    moveTo(4.5f * unit, 10.5f * unit)
                    lineTo(4.5f * unit, (6.5f + r) * unit)
                    quadraticTo(4.5f * unit, 6.5f * unit, (4.5f + r) * unit, 6.5f * unit)
                    lineTo(19f * unit, 6.5f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(16.2f * unit, 3.8f * unit)
                    lineTo(19f * unit, 6.5f * unit)
                    lineTo(16.2f * unit, 9.2f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(19.5f * unit, 13.5f * unit)
                    lineTo(19.5f * unit, (17.5f - r) * unit)
                    quadraticTo(19.5f * unit, 17.5f * unit, (19.5f - r) * unit, 17.5f * unit)
                    lineTo(5f * unit, 17.5f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(7.8f * unit, 14.8f * unit)
                    lineTo(5f * unit, 17.5f * unit)
                    lineTo(7.8f * unit, 20.2f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.SHUFFLE -> {
                drawPath(Path().apply {
                    moveTo(3.5f * unit, 7f * unit)
                    lineTo(6.8f * unit, 7f * unit)
                    quadraticTo(8.3f * unit, 7f * unit, 9.2f * unit, 8.2f * unit)
                    lineTo(14.8f * unit, 15.8f * unit)
                    quadraticTo(15.7f * unit, 17f * unit, 17.2f * unit, 17f * unit)
                    lineTo(19.5f * unit, 17f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(16.8f * unit, 14.3f * unit)
                    lineTo(19.5f * unit, 17f * unit)
                    lineTo(16.8f * unit, 19.7f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(3.5f * unit, 17f * unit)
                    lineTo(6.8f * unit, 17f * unit)
                    quadraticTo(8.3f * unit, 17f * unit, 9.2f * unit, 15.8f * unit)
                    lineTo(10.3f * unit, 14.3f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(13.7f * unit, 9.7f * unit)
                    lineTo(14.8f * unit, 8.2f * unit)
                    quadraticTo(15.7f * unit, 7f * unit, 17.2f * unit, 7f * unit)
                    lineTo(19.5f * unit, 7f * unit)
                }, ink, style = roundStroke)
                drawPath(Path().apply {
                    moveTo(16.8f * unit, 4.3f * unit)
                    lineTo(19.5f * unit, 7f * unit)
                    lineTo(16.8f * unit, 9.7f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.INFO -> {
                drawCircle(ink, 9f * unit, Offset(12f * unit, 12f * unit), style = roundStroke)
                drawCircle(ink, 1.25f * unit, Offset(12f * unit, 8f * unit))
                line(12f, 11f, 12f, 16.5f)
            }
            ZivPlaybackIcon.VOLUME -> {
                val speaker = Path().apply {
                    val r = 1.2f
                    moveTo(4f * unit, (9.5f + r) * unit)
                    quadraticTo(4f * unit, 9.5f * unit, (4f + r) * unit, 9.5f * unit)
                    lineTo(7.5f * unit, 9.5f * unit)
                    lineTo(12f * unit, 5.8f * unit)
                    lineTo(12f * unit, 18.2f * unit)
                    lineTo(7.5f * unit, 14.5f * unit)
                    lineTo((4f + r) * unit, 14.5f * unit)
                    quadraticTo(4f * unit, 14.5f * unit, 4f * unit, (14.5f - r) * unit)
                    close()
                }
                drawPath(speaker, ink, style = roundStroke)
                drawArc(
                    ink, -45f, 90f, false,
                    Offset((12f - 4.2f) * unit, (12f - 4.2f) * unit),
                    Size(8.4f * unit, 8.4f * unit),
                    style = roundStroke,
                )
                drawArc(
                    ink, -45f, 90f, false,
                    Offset((12f - 7.2f) * unit, (12f - 7.2f) * unit),
                    Size(14.4f * unit, 14.4f * unit),
                    style = roundStroke,
                )
            }
            ZivPlaybackIcon.BRIGHTNESS -> {
                drawCircle(ink, 4.2f * unit, Offset(12f * unit, 12f * unit), style = roundStroke)
                line(12f, 2.8f, 12f, 5f); line(12f, 19f, 12f, 21.2f)
                line(2.8f, 12f, 5f, 12f); line(19f, 12f, 21.2f, 12f)
                line(5.5f, 5.5f, 7.1f, 7.1f); line(16.9f, 16.9f, 18.5f, 18.5f)
                line(18.5f, 5.5f, 16.9f, 7.1f); line(7.1f, 16.9f, 5.5f, 18.5f)
            }
            ZivPlaybackIcon.DELETE -> {
                line(4.5f, 7f, 19.5f, 7f)
                drawPath(Path().apply {
                    moveTo(9f * unit, 7f * unit)
                    lineTo(9f * unit, 5.4f * unit)
                    quadraticTo(9f * unit, 4.4f * unit, 10f * unit, 4.4f * unit)
                    lineTo(14f * unit, 4.4f * unit)
                    quadraticTo(15f * unit, 4.4f * unit, 15f * unit, 5.4f * unit)
                    lineTo(15f * unit, 7f * unit)
                }, ink, style = roundStroke)
                drawRoundRect(ink, Offset(6f * unit, 7f * unit), Size(12f * unit, 13f * unit), CornerRadius(2.8f * unit), style = roundStroke)
                line(10f, 11f, 10f, 16f); line(14f, 11f, 14f, 16f)
            }
            ZivPlaybackIcon.GRID -> {
                val r = CornerRadius(2.2f * unit)
                val s = Size(6.4f * unit, 6.4f * unit)
                drawRoundRect(ink, Offset(4f * unit, 4f * unit), s, r, style = roundStroke)
                drawRoundRect(ink, Offset(13.6f * unit, 4f * unit), s, r, style = roundStroke)
                drawRoundRect(ink, Offset(4f * unit, 13.6f * unit), s, r, style = roundStroke)
                drawRoundRect(ink, Offset(13.6f * unit, 13.6f * unit), s, r, style = roundStroke)
            }
            ZivPlaybackIcon.SHARE -> {
                drawCircle(ink, 2.4f * unit, Offset(17.5f * unit, 5.5f * unit), style = roundStroke)
                drawCircle(ink, 2.4f * unit, Offset(6.5f * unit, 12f * unit), style = roundStroke)
                drawCircle(ink, 2.4f * unit, Offset(17.5f * unit, 18.5f * unit), style = roundStroke)
                line(8.7f, 10.7f, 15.3f, 6.8f)
                line(8.7f, 13.3f, 15.3f, 17.2f)
            }
            ZivPlaybackIcon.FAVORITE -> {
                val star = Path().apply {
                    moveTo(12f * unit, 3.8f * unit)
                    lineTo(14.5f * unit, 9f * unit)
                    lineTo(20.2f * unit, 9.8f * unit)
                    lineTo(16.1f * unit, 13.8f * unit)
                    lineTo(17.1f * unit, 19.5f * unit)
                    lineTo(12f * unit, 16.8f * unit)
                    lineTo(6.9f * unit, 19.5f * unit)
                    lineTo(7.9f * unit, 13.8f * unit)
                    lineTo(3.8f * unit, 9.8f * unit)
                    lineTo(9.5f * unit, 9f * unit)
                    close()
                }
                drawPath(star, ink, style = roundStroke)
            }
            ZivPlaybackIcon.HIDE -> {
                val arc = Path().apply {
                    moveTo(3.5f * unit, 12f * unit)
                    cubicTo(6.5f * unit, 6.5f * unit, 17.5f * unit, 6.5f * unit, 20.5f * unit, 12f * unit)
                    cubicTo(17.5f * unit, 17.5f * unit, 6.5f * unit, 17.5f * unit, 3.5f * unit, 12f * unit)
                    close()
                }
                drawPath(arc, ink, style = roundStroke)
                drawCircle(ink, 2.6f * unit, Offset(12f * unit, 12f * unit), style = roundStroke)
                line(4.5f, 19.5f, 19.5f, 4.5f)
            }
            ZivPlaybackIcon.SELECT_ALL -> {
                drawRoundRect(ink, Offset(4f * unit, 4f * unit), Size(16f * unit, 16f * unit), CornerRadius(3.5f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(8.2f * unit, 12.2f * unit)
                    lineTo(10.8f * unit, 14.8f * unit)
                    lineTo(16f * unit, 9.2f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.TIMER -> {
                drawCircle(ink, 7.6f * unit, Offset(12f * unit, 13f * unit), style = roundStroke)
                line(9.5f, 3.2f, 14.5f, 3.2f)
                line(12f, 3.2f, 12f, 5.4f)
                drawPath(Path().apply {
                    moveTo(12f * unit, 8.8f * unit)
                    lineTo(12f * unit, 13f * unit)
                    lineTo(15.2f * unit, 14.8f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.LOOP_AB -> {
                line(4.5f, 5.5f, 4.5f, 18.5f)
                line(19.5f, 5.5f, 19.5f, 18.5f)
                line(7.5f, 9.5f, 16.5f, 9.5f)
                drawPath(Path().apply {
                    moveTo(14f * unit, 7f * unit)
                    lineTo(16.5f * unit, 9.5f * unit)
                    lineTo(14f * unit, 12f * unit)
                }, ink, style = roundStroke)
                line(16.5f, 14.5f, 7.5f, 14.5f)
                drawPath(Path().apply {
                    moveTo(10f * unit, 12f * unit)
                    lineTo(7.5f * unit, 14.5f * unit)
                    lineTo(10f * unit, 17f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.CAMERA -> {
                drawRoundRect(ink, Offset(3.5f * unit, 6.8f * unit), Size(17f * unit, 12.4f * unit), CornerRadius(3.2f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(8.2f * unit, 6.8f * unit)
                    lineTo(9.5f * unit, 4.6f * unit)
                    lineTo(14.5f * unit, 4.6f * unit)
                    lineTo(15.8f * unit, 6.8f * unit)
                }, ink, style = roundStroke)
                drawCircle(ink, 3.2f * unit, Offset(12f * unit, 13f * unit), style = roundStroke)
            }
            ZivPlaybackIcon.SKIP_INTRO -> {
                drawPath(horizontalTriangle(11.5f, 4.5f, 5.8f, 1.4f * unit), ink, style = Fill)
                drawPath(horizontalTriangle(19.5f, 12.5f, 5.8f, 1.4f * unit), ink, style = Fill)
            }
            ZivPlaybackIcon.ROTATE_CW -> {
                drawArc(ink, -55f, 290f, false, Offset(4.5f * unit, 4.5f * unit), Size(15f * unit, 15f * unit), style = roundStroke)
                drawPath(Path().apply {
                    moveTo(15.8f * unit, 3.3f * unit)
                    lineTo(16.3f * unit, 5.86f * unit)
                    lineTo(13.7f * unit, 6.2f * unit)
                }, ink, style = roundStroke)
            }
            ZivPlaybackIcon.FLIP_H -> {
                line(12f, 4.2f, 12f, 19.8f)
                drawPath(horizontalTriangle(3.8f, 9.2f, 5.2f, 1.2f * unit), ink, style = Fill)
                drawPath(
                    horizontalTriangle(20.2f - halfStroke, 14.8f + halfStroke, 5.2f - halfStroke, 0.55f * unit),
                    ink,
                    style = roundStroke,
                )
            }
            ZivPlaybackIcon.FLIP_V -> {
                line(4.2f, 12f, 19.8f, 12f)
                drawPath(verticalTriangle(3.8f, 9.2f, 5.2f, 1.2f * unit), ink, style = Fill)
                drawPath(
                    verticalTriangle(20.2f - halfStroke, 14.8f + halfStroke, 5.2f - halfStroke, 0.55f * unit),
                    ink,
                    style = roundStroke,
                )
            }
            ZivPlaybackIcon.CHEVRON_RIGHT -> drawPath(Path().apply {
                moveTo(9f * unit, 6.5f * unit)
                lineTo(15f * unit, 12f * unit)
                lineTo(9f * unit, 17.5f * unit)
            }, ink, style = roundStroke)
        }
    }
}

@Composable
fun ZivPlaybackText(text: String, modifier: Modifier = Modifier, secondary: Boolean = false, title: Boolean = false,
    compact: Boolean = false, maxLines: Int = 2, textAlign: TextAlign? = null) {
    BasicText(text, modifier, style = TextStyle(
        color = if (secondary) Color(0xFFB6B9C2) else Color.White,
        fontSize = if (title) { if (compact) 16.sp else 18.sp } else { if (compact) 12.sp else 14.sp },
        fontWeight = if (title) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = textAlign ?: TextAlign.Unspecified,
        fontFeatureSettings = "tnum",
    ), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Two polygons morph through a half turn; reversing playback state reverses the same spring. */
@Composable
private fun AnimatedPlayPauseGlyph(pausedIcon: Boolean, modifier: Modifier, enabled: Boolean, color: Color) {
    val progress by animateFloatAsState(if (pausedIcon) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = 500f), label = "play pause morph")
    Canvas(modifier) {
        val t = progress.coerceIn(0f, 1f)
        val unit = size.minDimension / 24f
        val ink = color.copy(alpha = color.alpha * if (enabled) 1f else 0.35f)
        fun polygon(from: List<Offset>, to: List<Offset>) = Path().apply {
            from.indices.forEach { index ->
                val point = (from[index] + (to[index] - from[index]) * t) * unit
                if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
            }
            close()
        }
        rotate(180f * t) {
            val leftHalf = polygon(
                listOf(Offset(7.5f, 5f), Offset(12f, 7.6f), Offset(12f, 16.4f), Offset(7.5f, 19f)),
                listOf(Offset(6.5f, 5.5f), Offset(10f, 5.5f), Offset(10f, 18.5f), Offset(6.5f, 18.5f)),
            )
            val rightHalf = polygon(
                listOf(Offset(12f, 7.6f), Offset(19f, 12f), Offset(19f, 12f), Offset(12f, 16.4f)),
                listOf(Offset(14f, 5.5f), Offset(17.5f, 5.5f), Offset(17.5f, 18.5f), Offset(14f, 18.5f)),
            )
            val softEdge = Stroke(1.8f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(leftHalf, ink, style = Fill)
            drawPath(leftHalf, ink, style = softEdge)
            drawPath(rightHalf, ink, style = Fill)
            drawPath(rightHalf, ink, style = softEdge)
        }
    }
}

@Composable
fun ZivPlaybackTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .zivPressScale(interaction, pressedScale = 0.94f, enabled = enabled)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.12f else 0.05f))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        ZivPlaybackText(text, secondary = !enabled)
    }
}
