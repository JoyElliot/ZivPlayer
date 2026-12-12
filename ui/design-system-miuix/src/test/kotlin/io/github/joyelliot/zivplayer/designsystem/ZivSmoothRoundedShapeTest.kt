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
    fun positiveRadiiReturnHardwareRoundedOutlineClampedToHalfShortEdge() {
        val cardOutline = ZivShapes.Card.createOutline(Size(400f, 200f), LayoutDirection.Ltr, density)
        assertTrue("Expected native Outline.Rounded for GPU fast-path clipping", cardOutline is Outline.Rounded)
        val cardRect = (cardOutline as Outline.Rounded).roundRect
        assertEquals(48f, cardRect.topLeftCornerRadius.x, 0.01f)
        assertEquals(48f, cardRect.bottomRightCornerRadius.y, 0.01f)

        val pillOutline = ZivSmoothRoundedShape(120.dp).createOutline(Size(200f, 100f), LayoutDirection.Ltr, density)
        assertTrue(pillOutline is Outline.Rounded)
        val pillRect = (pillOutline as Outline.Rounded).roundRect
        assertEquals(50f, pillRect.topLeftCornerRadius.x, 0.01f)
        assertEquals(50f, pillRect.bottomLeftCornerRadius.y, 0.01f)
    }

    @Test
    fun negligibleRadiiCollapseToRectangleOutline() {
        val shape = ZivSmoothRoundedShape(0.2.dp)
        val outline = shape.createOutline(Size(200f, 100f), LayoutDirection.Ltr, density)
        assertEquals(Outline.Rectangle(Rect(0f, 0f, 200f, 100f)), outline)
    }
}
