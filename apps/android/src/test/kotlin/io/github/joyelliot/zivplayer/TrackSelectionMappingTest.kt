// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import io.github.joyelliot.zivplayer.feature.player.PlayerTrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSelectionMappingTest {
    @Test
    fun expandsMultiTrackGroupsAndDecodesSelectionIds() {
        val entries = listOf(
            TrackEntryDescriptor("audio-multi", 0, 2, PlayerTrackKind.AUDIO, "Japanese", "ja", "mp4a", "a0", false),
            TrackEntryDescriptor("audio-multi", 1, 2, PlayerTrackKind.AUDIO, "English", "en", "mp4a", "a1", true),
            TrackEntryDescriptor("sub-single", 0, 1, PlayerTrackKind.SUBTITLE, "CHS", "zh", "text/x-ssa", "s0", true),
        )

        val items = buildPlayerTrackUiItemsFromDescriptors(entries)
        assertEquals(3, items.size)

        assertEquals("audio-multi#0", items[0].id)
        assertEquals(PlayerTrackKind.AUDIO, items[0].kind)
        assertEquals("Japanese · ja · mp4a", items[0].label)
        assertFalse(items[0].selected)

        assertEquals("audio-multi#1", items[1].id)
        assertEquals(PlayerTrackKind.AUDIO, items[1].kind)
        assertTrue(items[1].selected)

        assertEquals("sub-single", items[2].id)
        assertEquals(PlayerTrackKind.SUBTITLE, items[2].kind)
        assertTrue(items[2].selected)

        assertEquals("audio-multi" to 1, decodeTrackSelectionId("audio-multi#1"))
        assertEquals("group#with#hash" to 2, decodeTrackSelectionId("group#with#hash#2"))
        assertNull(decodeTrackSelectionId("sub-single"))
        assertNull(decodeTrackSelectionId("audio-multi#"))
        assertNull(decodeTrackSelectionId("audio-multi#-1"))
        assertNull(decodeTrackSelectionId("audio-multi#abc"))
    }
}
