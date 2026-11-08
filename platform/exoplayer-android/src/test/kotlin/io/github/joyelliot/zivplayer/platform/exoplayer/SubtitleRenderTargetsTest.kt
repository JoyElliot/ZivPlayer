// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joyelliot.zivplayer.platform.exoplayer

import org.junit.Assert.*
import org.junit.Test

class SubtitleRenderTargetsTest {
    @Test fun replacementSurfaceAndReturnToPreviousSurfaceKeepReceivingTheClock() {
        var callback: ((Long) -> Unit)? = null
        val targets = SubtitleRenderTargets { callback = it }
        val first = Any()
        val second = Any()
        val frames = mutableListOf<String>()
        val activations = mutableListOf<String>()
        targets.bind(first, { frames += "first:$it" }, { activations += "first" })
        callback!!.invoke(10)
        targets.bind(second, { frames += "second:$it" }, { activations += "second" })
        // An unrelated/stale detach must not clear the new live surface's callback.
        targets.unbind(Any())
        callback!!.invoke(20)
        targets.unbind(second)
        callback!!.invoke(30)
        assertEquals(listOf("first:10", "second:20", "first:30"), frames)
        assertEquals(listOf("first", "second", "first"), activations)
        targets.unbind(first)
        assertNull(callback)
        assertTrue(targets.isEmpty)
    }

    @Test fun oldActivityDestructionDoesNotDetachTheReplacement() {
        var callback: ((Long) -> Unit)? = null
        val targets = SubtitleRenderTargets { callback = it }
        val old = Any()
        val replacement: (Long) -> Unit = {}
        targets.bind(old, {}, {})
        targets.bind(Any(), replacement, {})
        targets.unbind(old)
        assertSame(replacement, callback)
    }
}
