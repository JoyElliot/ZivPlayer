// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import io.github.joyelliot.zivplayer.designsystem.ZivWindowCorners
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HomeVideoOpeningStageTest {
    @get:Rule(order = 0) val foreground = DeviceForegroundRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    @Test fun onlyTheBlackFrameGrowsAndTheThumbnailFadesAtItsOriginalSize() {
        val progress = mutableFloatStateOf(0f)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val origin = VideoFrame(100f, 250f, 72f, 48f)
        val bitmap = Bitmap.createBitmap(72, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        var width = 0f
        var height = 0f
        var homeDraws = 0
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    width = constraints.maxWidth.toFloat()
                    height = constraints.maxHeight.toFloat()
                    Canvas(Modifier.fillMaxSize()) { homeDraws++; drawRect(Color.White) }
                    HomeVideoOpeningStage(bitmap, origin,
                        { homeCoverFrame(width, height, origin, progress.floatValue) }, { progress.floatValue },
                        corners = ZivWindowCorners(0f, 0f, 0f, 0f))
                }
            }
        }
        val thumbnail = compose.onNodeWithTag("home_opening_thumbnail", true)
        val opening = compose.onNodeWithTag("home_cover_opening")
        for (p in listOf(0f, 0.2f, 0.45f, 0.8f)) {
            var drawsBefore = 0
            compose.runOnIdle { drawsBefore = homeDraws }
            compose.runOnIdle { progress.floatValue = p }
            compose.runOnIdle { assertEquals("Frame animation must not redraw the home content", drawsBefore, homeDraws) }
            val bounds = thumbnail.fetchSemanticsNode().boundsInRoot
            assertEquals("Thumbnail width must not grow", origin.width, bounds.width, 1f)
            assertEquals("Thumbnail height must not grow", origin.height, bounds.height, 1f)
            val frame = homeCoverFrame(width, height, origin, p)
            val pixels = opening.captureToImage().toPixelMap()
            val center = pixels[frame.centerX.toInt(), frame.centerY.toInt()]
            if (p == 0f) assertTrue(center.red > 0.95f)
            if (p >= 0.45f) assertTrue("The image has faded but the expanding frame remains opaque", center.red < 0.02f)
            if (p > 0f) {
                val inside = pixels[(frame.centerX + frame.width / 2 - 20).toInt(), frame.centerY.toInt()]
                assertTrue("The frame outside the thumbnail is solid black", inside.red < 0.02f)
            }
            assertTrue("The home outside the growing frame stays visible", pixels[0, 0].red > 0.95f)
        }
        compose.runOnIdle { progress.floatValue = 1f }
        val full = opening.captureToImage().toPixelMap()
        assertTrue(full[0, 0].red < 0.02f)
        assertTrue(full[full.width - 1, full.height - 1].red < 0.02f)
        compose.runOnIdle { direction.value = LayoutDirection.Rtl; progress.floatValue = 0f }
        val rtl = opening.captureToImage().toPixelMap()[origin.centerX.toInt(), origin.centerY.toInt()]
        assertTrue("RTL must draw the red image at the actual clicked coordinates", rtl.red > 0.95f && rtl.green < 0.02f)
    }

    @Test fun fullscreenFrameFollowsEachPhysicalScreenCorner() {
        compose.setContent {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize()) { drawRect(Color.White) }
                val width = constraints.maxWidth.toFloat()
                val height = constraints.maxHeight.toFloat()
                HomeVideoOpeningStage(null, VideoFrame(100f, 200f, 48f, 48f),
                    { VideoFrame(width / 2, height / 2, width, height) }, { 1f },
                    corners = ZivWindowCorners(100f, 0f, 60f, 0f))
            }
        }
        val image = compose.onNodeWithTag("home_cover_opening").captureToImage().toPixelMap()
        assertTrue("Rounded top-left follows the display", image[5, 5].red > 0.95f)
        assertTrue("Square top-right stays square", image[image.width - 6, 5].red < 0.02f)
        assertTrue("Rounded bottom-right follows the display", image[image.width - 6, image.height - 6].red > 0.95f)
        assertTrue("Square bottom-left stays square", image[5, image.height - 6].red < 0.02f)
        assertTrue(image[110, 5].red < 0.02f)
    }
}
