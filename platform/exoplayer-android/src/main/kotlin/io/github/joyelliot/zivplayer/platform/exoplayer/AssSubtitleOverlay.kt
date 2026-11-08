// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package io.github.joyelliot.zivplayer.platform.exoplayer

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import android.widget.FrameLayout
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.widget.AssSubtitleTextureView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal object AssSubtitleOutput {
    data class State(val owner: Any? = null, val handler: AssHandler? = null)
    val state = MutableStateFlow(State())
    fun clear(owner: Any) { if (state.value.owner === owner) state.value = State() }
}

/** A subtitle-only texture measured in the exact displayed video rectangle, including FIT/FILL. */
fun createAssSubtitleOverlay(context: Context): FrameLayout = object : FrameLayout(context) {
    private var scope: CoroutineScope? = null
    private var handler: AssHandler? = null
    private var renderRequest: ((Long) -> Unit)? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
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
                                ass.onSurfaceSizeChanged(width, height)
                                delegate.onSurfaceTextureAvailable(surface, width, height)
                                overlay.requestRender(ass.videoTime)
                            }
                            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                                ass.onSurfaceSizeChanged(width, height)
                                delegate.onSurfaceTextureSizeChanged(surface, width, height)
                                overlay.requestRender(ass.videoTime)
                            }
                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = delegate.onSurfaceTextureDestroyed(surface)
                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = delegate.onSurfaceTextureUpdated(surface)
                        }
                        renderRequest = overlay::requestRender
                        ass.videoTimeCallback = renderRequest
                        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    }
                }
            } }
        }
    }

    private fun unbind() {
        // An old Activity must not detach the replacement Activity's callback.
        handler?.takeIf { it.videoTimeCallback === renderRequest }?.videoTimeCallback = null
        renderRequest = null
        handler = null
        removeAllViews()
    }

    override fun onDetachedFromWindow() {
        scope?.cancel(); scope = null
        unbind()
        super.onDetachedFromWindow()
    }
}
