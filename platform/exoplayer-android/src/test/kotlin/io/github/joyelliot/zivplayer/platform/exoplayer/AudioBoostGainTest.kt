// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.platform.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioBoostGainTest {
    @Test
    fun gainMapsZeroToTwoHundredPercentSafely() {
        assertEquals(0, audioBoostGainMillibels(-50))
        assertEquals(0, audioBoostGainMillibels(0))
        assertEquals(450, audioBoostGainMillibels(50))
        assertEquals(900, audioBoostGainMillibels(100))
        assertEquals(1800, audioBoostGainMillibels(200))
        assertEquals(1800, audioBoostGainMillibels(350))
    }
}
