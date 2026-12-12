// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.platform.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.junit.Assert.assertEquals
import org.junit.Test

class ShuffledPlaylistTimelineTest {
    private class StubTimeline(private val count: Int) : Timeline() {
        override fun getWindowCount(): Int = count
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window
        override fun getPeriodCount(): Int = count
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period
        override fun getIndexOfPeriod(uid: Any): Int = 0
        override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
    }

    @Test
    fun followsAuthoritativeShuffleOrderAcrossRepeatModes() {
        val timeline = ShuffledPlaylistTimeline(StubTimeline(4), listOf(2, 0, 3, 1))

        assertEquals(2, timeline.getFirstWindowIndex(true))
        assertEquals(1, timeline.getLastWindowIndex(true))

        assertEquals(0, timeline.getNextWindowIndex(2, Player.REPEAT_MODE_OFF, true))
        assertEquals(3, timeline.getNextWindowIndex(0, Player.REPEAT_MODE_OFF, true))
        assertEquals(1, timeline.getNextWindowIndex(3, Player.REPEAT_MODE_OFF, true))
        assertEquals(C.INDEX_UNSET, timeline.getNextWindowIndex(1, Player.REPEAT_MODE_OFF, true))

        assertEquals(2, timeline.getNextWindowIndex(1, Player.REPEAT_MODE_ALL, true))
        assertEquals(1, timeline.getPreviousWindowIndex(2, Player.REPEAT_MODE_ALL, true))
        assertEquals(C.INDEX_UNSET, timeline.getPreviousWindowIndex(2, Player.REPEAT_MODE_OFF, true))
        assertEquals(3, timeline.getPreviousWindowIndex(1, Player.REPEAT_MODE_OFF, true))
        assertEquals(0, timeline.getNextWindowIndex(0, Player.REPEAT_MODE_ONE, true))

        // Sequential fallback when shuffle is disabled.
        assertEquals(0, timeline.getFirstWindowIndex(false))
        assertEquals(3, timeline.getLastWindowIndex(false))
        assertEquals(3, timeline.getNextWindowIndex(2, Player.REPEAT_MODE_OFF, false))
    }
}
