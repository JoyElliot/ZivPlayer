// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package io.github.joyelliot.zivplayer.platform.exoplayer

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Looper
import android.view.TextureView
import android.widget.FrameLayout
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.widget.AssSubtitleTextureView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal object AssSubtitleOutput {
    data class State(val owner: Any? = null, val handler: AssHandler? = null)
    val state = MutableStateFlow(State())
    private val clearListeners = LinkedHashSet<(AssHandler) -> Boolean>()

    fun registerClearListener(listener: (AssHandler) -> Boolean) {
        clearListeners.add(listener)
    }

    fun unregisterClearListener(listener: (AssHandler) -> Boolean) {
        clearListeners.remove(listener)
    }

    /** Clears active ASS output and synchronously detaches bound overlays on the main thread before native release. */
    fun clear(owner: Any): Boolean {
        val current = state.value
        if (current.owner !== owner) return false
        state.value = State()
        val handler = current.handler ?: return false
        var detachedAny = false
        if (Looper.myLooper() === Looper.getMainLooper()) {
            for (listener in clearListeners.toList()) {
                if (listener(handler)) detachedAny = true
            }
        }
        return detachedAny
    }
}

private object AssOverlaySurfaces {
    private val handlers = mutableMapOf<AssHandler, SubtitleRenderTargets>()
    fun isActive(handler: AssHandler, owner: Any) = handlers[handler]?.isActive(owner) == true
    fun bind(handler: AssHandler, owner: Any, draw: (Long) -> Unit, activate: () -> Unit) {
        handlers.getOrPut(handler) { SubtitleRenderTargets { AssClockSync.setVideoTimeCallback(handler, it) } }
            .bind(owner, draw, activate)
    }
    fun unbind(handler: AssHandler, owner: Any) {
        handlers[handler]?.let { targets ->
            targets.unbind(owner)
            if (targets.isEmpty) handlers.remove(handler)
        }
    }
}

/** A subtitle-only texture measured in the exact displayed video rectangle, including FIT/FILL. */
fun createAssSubtitleOverlay(context: Context): FrameLayout = object : FrameLayout(context) {
    private var scope: CoroutineScope? = null
    private var handler: AssHandler? = null
    private val renderOwner = Any()
    private val clearListener: (AssHandler) -> Boolean = { clearing ->
        if (handler === clearing) {
            unbind()
            true
        } else {
            false
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        AssSubtitleOutput.registerClearListener(clearListener)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { active ->
            active.launch { AssSubtitleOutput.state.collect { state ->
                if (handler !== state.handler) {
                    unbind()
                    handler = state.handler
                    state.handler?.let { ass ->
                        val overlay = AssSubtitleTextureView(context, ass)
                        val delegate = checkNotNull(overlay.surfaceTextureListener)
                        overlay.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                delegate.onSurfaceTextureAvailable(surface, width, height)
                                // An attached background Activity may have no live texture. It
                                // must not replace the foreground Activity's render callback.
                                AssOverlaySurfaces.bind(ass, renderOwner, overlay::requestRender) {
                                    ass.onSurfaceSizeChanged(overlay.width, overlay.height)
                                    delegate.onSurfaceTextureSizeChanged(surface, overlay.width, overlay.height)
                                    overlay.requestRender(AssClockSync.getVideoTime(ass))
                                }
                            }
                            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                                if (!AssOverlaySurfaces.isActive(ass, renderOwner)) return
                                ass.onSurfaceSizeChanged(width, height)
                                delegate.onSurfaceTextureSizeChanged(surface, width, height)
                                overlay.requestRender(AssClockSync.getVideoTime(ass))
                            }
                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                AssOverlaySurfaces.unbind(ass, renderOwner)
                                return delegate.onSurfaceTextureDestroyed(surface)
                            }
                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = delegate.onSurfaceTextureUpdated(surface)
                        }
                        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    }
                }
            } }
        }
    }

    private fun unbind() {
        handler?.let { AssOverlaySurfaces.unbind(it, renderOwner) }
        handler = null
        removeAllViews()
    }

    override fun onDetachedFromWindow() {
        AssSubtitleOutput.unregisterClearListener(clearListener)
        scope?.cancel(); scope = null
        unbind()
        super.onDetachedFromWindow()
    }
}
