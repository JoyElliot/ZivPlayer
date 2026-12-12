// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZivSmoothRoundedShapeTest {
    private val density = Density(density = 2f)

    @Test
    fun zeroSizeReturnsEmptyRectangleOutline() {
        val outline = ZivShapes.Card.createOutline(Size.Zero, LayoutDirection.Ltr, density)
        assertEquals(Outline.Rectangle(Rect.Zero), outline)
    }

    @Test
    fun zeroRadiusReturnsExactRectangleOutline() {
        val shape = ZivSmoothRoundedShape(0.dp)
        val outline = shape.createOutline(Size(200f, 100f), LayoutDirection.Ltr, density)
        assertEquals(Outline.Rectangle(Rect(0f, 0f, 200f, 100f)), outline)
    }

    @Test
    fun asymmetricSidePanelMirrorsStartCornersInRtl() {
        val panel = ZivShapes.SidePanel as ZivSmoothRoundedShape
        val ltr = resolveSmoothCornerRadii(panel, LayoutDirection.Ltr, density)
        val rtl = resolveSmoothCornerRadii(panel, LayoutDirection.Rtl, density)

        assertArrayEquals(floatArrayOf(56f, 0f, 0f, 56f), ltr, 0.01f)
        assertArrayEquals(floatArrayOf(0f, 56f, 56f, 0f), rtl, 0.01f)
    }

    @Test
    fun smoothCornerMetricsExtendOnCardsAndConvergeToCircleAtHalfShortEdge() {
        val card = computeSmoothCornerMetrics(rawRadius = 24f, maxRadius = 100f)
        assertTrue("Squircle reach should extend slightly beyond circular radius", card.reach > 24f && card.reach < 30f)
        assertTrue("Control handle should stay inside reach", card.controlOffset > 0f && card.controlOffset < card.reach)

        val circle = computeSmoothCornerMetrics(rawRadius = 120f, maxRadius = 50f)
        assertEquals(50f, circle.reach, 0.01f)
        // Standard cubic Bezier circle approximation uses (1 - 0.5523) = 0.4477 offset from corner vertex.
        assertEquals(50f * 0.4477f, circle.controlOffset, 0.01f)
    }

    @Test
    fun negligibleOrNonPositiveRadiiCollapseToZero() {
        assertEquals(SmoothCornerMetrics(0f, 0f), computeSmoothCornerMetrics(0f, 50f))
        assertEquals(SmoothCornerMetrics(0f, 0f), computeSmoothCornerMetrics(0.4f, 50f))
        assertEquals(SmoothCornerMetrics(0f, 0f), computeSmoothCornerMetrics(24f, 0f))
    }
}
