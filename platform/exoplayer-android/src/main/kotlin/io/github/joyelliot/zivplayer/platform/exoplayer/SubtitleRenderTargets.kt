// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joyelliot.zivplayer.platform.exoplayer

/** Only a live subtitle surface may own the shared clock callback. All edits run on the UI thread. */
internal class SubtitleRenderTargets(private val publish: (((Long) -> Unit)?) -> Unit) {
    private data class Target(val draw: (Long) -> Unit, val activate: () -> Unit)
    private val targets = linkedMapOf<Any, Target>()
    private var active: Target? = null
    val isEmpty get() = targets.isEmpty()
    fun isActive(owner: Any) = targets[owner]?.let { it === active } == true

    fun bind(owner: Any, draw: (Long) -> Unit, activate: () -> Unit) {
        targets.remove(owner)
        targets[owner] = Target(draw, activate)
        update()
    }

    fun unbind(owner: Any) {
        targets.remove(owner)
        update()
    }

    private fun update() {
        val next = targets.values.lastOrNull()
        if (next === active) return
        active = next
        publish(next?.draw)
        next?.activate?.invoke()
    }
}
