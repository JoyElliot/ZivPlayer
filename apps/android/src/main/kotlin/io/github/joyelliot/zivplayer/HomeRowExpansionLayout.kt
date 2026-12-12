// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.LocalZivHomeDockAnchor
import io.github.joyelliot.zivplayer.designsystem.ZivHomeDockAnchor
import io.github.joyelliot.zivplayer.designsystem.ZivWindowCorners
import io.github.joyelliot.zivplayer.designsystem.rememberZivWindowCorners
import io.github.joyelliot.zivplayer.designsystem.zivHomeExpansionColors
import kotlin.math.roundToInt

private const val ROW_CONTENT_FADE_END = 0.42f

/** Ease-out darkening curve that melts the anchored clicked row cleanly into pure black. */
internal fun homeRowExpansionDarken(progress: Float): Float {
    val t = (progress.coerceIn(0f, 1f) / ROW_CONTENT_FADE_END).coerceIn(0f, 1f)
    val remaining = 1f - t
    return 1f - remaining * remaining
}

private class HomeExpansionSnapshotState {
    var origin: HomePreviewOrigin? = null
    var width: Int = 0
    var height: Int = 0
}

/**
 * Pure GPU split-push row expansion: records the resting home frame once into a GraphicsLayer,
 * translates the top and bottom halves outward in lockstep with an expanding rounded black card,
 * and keeps the clicked row anchored in place (no downward content drift) while fading to black.
 * Never alters child layout constraints, eliminating per-frame SubcomposeLayout/StaticLayout work.
 */
@Composable
internal fun HomeRowExpansionLayout(
    origin: HomePreviewOrigin?,
    window: IntSize,
    progress: () -> Float,
    windowRotation: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val activeOrigin = origin?.takeIf { it.row != null }
    val corners = rememberZivWindowCorners()
    val endCorners = remember(corners, windowRotation) {
        val physical = listOf(corners.topLeft, corners.topRight, corners.bottomRight, corners.bottomLeft)
        val turns = Math.floorMod((windowRotation / 90f).roundToInt(), 4)
        fun corner(i: Int) = physical[(i + turns) % 4]
        ZivWindowCorners(corner(0), corner(1), corner(2), corner(3))
    }
    val dockAnchor = remember { ZivHomeDockAnchor() }
    val homeLayer = rememberGraphicsLayer()
    val snapshot = remember { HomeExpansionSnapshotState() }
    val cardPath = remember { Path() }
    val innerRowPath = remember { Path() }
    val colors = zivHomeExpansionColors()
    val backgroundColor = colors.background
    val cardSurfaceColor = colors.rowSurface

    CompositionLocalProvider(LocalZivHomeDockAnchor provides dockAnchor) {
        Box(
            modifier = Modifier
                .clipToBounds()
                .then(if (activeOrigin == null) Modifier else Modifier.testTag("home_cover_opening"))
                .then(modifier)
                .drawWithContent {
                    val currentOrigin = activeOrigin
                    if (currentOrigin == null) {
                        snapshot.origin = null
                        drawContent()
                        return@drawWithContent
                    }
                    val w = size.width.takeIf { it > 0f } ?: window.width.toFloat()
                    val h = size.height.takeIf { it > 0f } ?: window.height.toFloat()
                    val widthPx = w.roundToInt()
                    val heightPx = h.roundToInt()
                    if (widthPx <= 0 || heightPx <= 0) {
                        drawContent()
                        return@drawWithContent
                    }
                    if (snapshot.origin !== currentOrigin || snapshot.width != widthPx || snapshot.height != heightPx) {
                        homeLayer.record(size = IntSize(widthPx, heightPx)) {
                            this@drawWithContent.drawContent()
                        }
                        snapshot.origin = currentOrigin
                        snapshot.width = widthPx
                        snapshot.height = heightPx
                    }

                    val p = progress().coerceIn(0f, 1f)
                    if (p <= 0.0001f) {
                        drawLayer(homeLayer)
                        return@drawWithContent
                    }
                    if (p >= 0.9999f) {
                        val maxRadius = minOf(w, h) * 0.5f
                        cardPath.rewind()
                        cardPath.addRoundRect(
                            RoundRect(
                                left = 0f,
                                top = 0f,
                                right = w,
                                bottom = h,
                                topLeftCornerRadius = CornerRadius(endCorners.topLeft.coerceIn(0f, maxRadius)),
                                topRightCornerRadius = CornerRadius(endCorners.topRight.coerceIn(0f, maxRadius)),
                                bottomRightCornerRadius = CornerRadius(endCorners.bottomRight.coerceIn(0f, maxRadius)),
                                bottomLeftCornerRadius = CornerRadius(endCorners.bottomLeft.coerceIn(0f, maxRadius)),
                            ),
                        )
                        drawRect(backgroundColor)
                        clipPath(cardPath) {
                            drawRect(Color.Black)
                        }
                        return@drawWithContent
                    }

                    val raw = currentOrigin.frame
                    val rowLeft = (raw.centerX - raw.width * 0.5f).coerceIn(0f, w)
                    val rowRight = (raw.centerX + raw.width * 0.5f).coerceIn(rowLeft, w)
                    val rowTop = (raw.centerY - raw.height * 0.5f).coerceIn(0f, h)
                    val rawRowBottom = (raw.centerY + raw.height * 0.5f).coerceIn(rowTop, h)
                    val rowBottom = if (currentOrigin.dockTop > rowTop + 16f && currentOrigin.dockTop < rawRowBottom) {
                        currentOrigin.dockTop
                    } else {
                        rawRowBottom
                    }
                    val effectiveOrigin = VideoFrame(
                        centerX = (rowLeft + rowRight) * 0.5f,
                        centerY = (rowTop + rowBottom) * 0.5f,
                        width = rowRight - rowLeft,
                        height = rowBottom - rowTop,
                    )
                    val card = homeRowFrame(w, h, effectiveOrigin, p)
                    val cardLeft = (card.centerX - card.width * 0.5f).coerceIn(0f, w)
                    val cardRight = (card.centerX + card.width * 0.5f).coerceIn(cardLeft, w)
                    val cardTop = (card.centerY - card.height * 0.5f).coerceIn(0f, h)
                    val cardBottom = (card.centerY + card.height * 0.5f).coerceIn(cardTop, h)
                    val pushUp = (rowTop - cardTop).coerceAtLeast(0f)
                    val pushDown = (cardBottom - rowBottom).coerceAtLeast(0f)

                    drawRect(backgroundColor)

                    if (cardTop > 0.5f && rowTop > 0.5f) {
                        clipRect(left = 0f, top = 0f, right = w, bottom = cardTop) {
                            translate(left = 0f, top = -pushUp) {
                                drawLayer(homeLayer)
                            }
                        }
                    }

                    if (cardBottom < h - 0.5f && rowBottom < h - 0.5f) {
                        clipRect(left = 0f, top = cardBottom, right = w, bottom = h) {
                            translate(left = 0f, top = pushDown) {
                                drawLayer(homeLayer)
                            }
                        }
                    }

                    val cardW = cardRight - cardLeft
                    val cardH = cardBottom - cardTop
                    if (cardW > 0.5f && cardH > 0.5f) {
                        val startRadius = 20.dp.toPx()
                        val maxCardRadius = minOf(cardW, cardH) * 0.5f
                        fun cornerRadius(end: Float) =
                            CornerRadius((startRadius + (end - startRadius) * p).coerceIn(0f, maxCardRadius))
                        cardPath.rewind()
                        cardPath.addRoundRect(
                            RoundRect(
                                left = cardLeft,
                                top = cardTop,
                                right = cardRight,
                                bottom = cardBottom,
                                topLeftCornerRadius = cornerRadius(endCorners.topLeft),
                                topRightCornerRadius = cornerRadius(endCorners.topRight),
                                bottomRightCornerRadius = cornerRadius(endCorners.bottomRight),
                                bottomLeftCornerRadius = cornerRadius(endCorners.bottomLeft),
                            ),
                        )
                        val darken = homeRowExpansionDarken(p)
                        clipPath(cardPath) {
                            if (darken >= 0.999f) {
                                drawRect(
                                    color = Color.Black,
                                    topLeft = Offset(cardLeft, cardTop),
                                    size = Size(cardW, cardH),
                                )
                            } else {
                                drawRect(
                                    color = cardSurfaceColor,
                                    topLeft = Offset(cardLeft, cardTop),
                                    size = Size(cardW, cardH),
                                )
                                val rowW = rowRight - rowLeft
                                val rowH = rowBottom - rowTop
                                if (rowW > 1f && rowH > 1f) {
                                    // Trim 1px once moving so original light-background AA fringe never leaks into the card.
                                    val trim = (p * 10f).coerceIn(0f, 1f)
                                    val innerLeft = rowLeft + trim
                                    val innerTop = rowTop + trim
                                    val innerRight = (rowRight - trim).coerceAtLeast(innerLeft)
                                    val innerBottom = (rowBottom - trim).coerceAtLeast(innerTop)
                                    val innerMaxR = minOf(innerRight - innerLeft, innerBottom - innerTop) * 0.5f
                                    val innerR = CornerRadius((startRadius - trim).coerceIn(0f, innerMaxR))
                                    innerRowPath.rewind()
                                    innerRowPath.addRoundRect(
                                        RoundRect(
                                            left = innerLeft,
                                            top = innerTop,
                                            right = innerRight,
                                            bottom = innerBottom,
                                            cornerRadius = innerR,
                                        ),
                                    )
                                    clipPath(innerRowPath) {
                                        drawLayer(homeLayer)
                                    }
                                }
                                if (darken > 0.001f) {
                                    drawRect(
                                        color = Color.Black,
                                        topLeft = Offset(cardLeft, cardTop),
                                        size = Size(cardW, cardH),
                                        alpha = darken,
                                    )
                                }
                            }
                        }
                    }
                },
        ) {
            content()
        }
    }
}
