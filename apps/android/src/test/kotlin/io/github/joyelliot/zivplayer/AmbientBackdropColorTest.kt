// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientBackdropColorTest {
    private fun luminance(argb: Int): Float {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    @Test
    fun emptyOrTransparentSamplesReturnDefaultMidnightPalette() {
        assertEquals(DefaultAmbientPalette, deriveAmbientPalette(IntArray(0)))
        assertEquals(DefaultAmbientPalette, deriveAmbientPalette(intArrayOf(0x00FFFFFF, 0x20FF0000)))
    }

    @Test
    fun vividCoverRetainsDominantHueWhileStayingDarkEnoughForWhiteControls() {
        val brightRedCover = IntArray(64) { 0xFFFF2A2A.toInt() }
        val palette = deriveAmbientPalette(brightRedCover)
        val glowR = (palette.glowArgb ushr 16) and 0xFF
        val glowG = (palette.glowArgb ushr 8) and 0xFF
        val glowB = palette.glowArgb and 0xFF

        assertTrue("Red channel should dominate glow ($glowR vs $glowG/$glowB)", glowR > glowG && glowR > glowB)
        assertTrue("Glow luminance must remain safely dark for white HUD text", luminance(palette.glowArgb) < 0.35f)
        assertTrue("Deep edge must be darker than glow", luminance(palette.deepArgb) < luminance(palette.glowArgb))
    }

    @Test
    fun pureWhiteCoverIsClampedToSafeDarkSlate() {
        val whiteCover = IntArray(64) { 0xFFFFFFFF.toInt() }
        val palette = deriveAmbientPalette(whiteCover)

        assertTrue("White cover glow luminance must stay safely clamped", luminance(palette.glowArgb) < 0.35f)
        assertTrue("Deep backdrop must stay dark", luminance(palette.deepArgb) < 0.16f)
    }
}
