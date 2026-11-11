// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.core.model.*
import io.github.joyelliot.zivplayer.core.player.runtime.*
import io.github.joyelliot.zivplayer.platform.exoplayer.ExoPlayerBackend
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackResourcePaths
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlaybackRetirementDeviceTest {
    @get:Rule val foreground = DeviceForegroundRule()

    @Test fun retirementKeepsSurfaceOwnershipAndSerializesRebuildPlayAndClose() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = instrumentation.targetContext.cacheDir.resolve("retirement-fixture.mp4")
        instrumentation.context.assets.open("continuous-av.mp4").use { input -> file.outputStream().use(input::copyTo) }
        val frames = Channel<Pair<Surface, QueueItemId>>(Channel.UNLIMITED)
        val backend = ExoPlayerBackend(instrumentation.targetContext) { surface, item -> frames.trySend(surface to item) }
        val textures = List(2) { SurfaceTexture(false).apply { setDefaultBufferSize(640, 360) } }
        val surfaces = textures.map(::Surface)
        fun request(id: Long) = BackendLoadRequest(LoadGeneration(id),
            QueueItem(QueueItemId("retirement:$id"), MediaItem(MediaId("retirement:$id"), MediaSource(file.toURI().toString()))), Milliseconds.ZERO)
        suspend fun ready(id: Long) = withTimeout(15_000) {
            backend.events.first { it is BackendEvent.Prepared && it.generation == LoadGeneration(id) }
        }
        suspend fun frame(id: Long): Surface = withTimeout(15_000) {
            var next = frames.receive()
            while (next.second != QueueItemId("retirement:$id")) next = frames.receive()
            next.first
        }
        try {
            backend.setMuted(true)
            val oldLease = backend.attachSurface(surfaces[0])
            backend.load(request(1)); ready(1); backend.play()
            assertSame(surfaces[0], frame(1))
            withContext(Dispatchers.Main.immediate) {
                val replacement = async(start = CoroutineStart.UNDISPATCHED) { backend.load(request(2)) }
                backend.detachSurfaceNow(oldLease)
                backend.attachSurfaceNow(surfaces[1])
                backend.detachSurfaceNow(oldLease)
                replacement.await()
            }
            ready(2); backend.play()
            assertSame("A stale lease must not clear the new consumer", surfaces[1], frame(2))
            withContext(Dispatchers.Main.immediate) {
                val rebuild = async(start = CoroutineStart.UNDISPATCHED) {
                    backend.configure(PlaybackOptions(audioDelayMs = 10), PlaybackResourcePaths())
                }
                val play = async { backend.play() }
                rebuild.await(); play.await()
            }
            assertSame(surfaces[1], frame(2))
            withContext(Dispatchers.Main.immediate) {
                val cancelledLoad = launch(start = CoroutineStart.UNDISPATCHED) { backend.load(request(3)) }
                cancelledLoad.cancel()
                val firstClose = async { backend.close() }
                val secondClose = async { backend.close() }
                withTimeout(10_000) { firstClose.await(); secondClose.await(); cancelledLoad.join() }
                assertTrue(cancelledLoad.isCancelled)
            }
            assertTrue("Backend owns copied handles, not the caller's Surface", surfaces.all { it.isValid })
        } finally {
            backend.close()
            surfaces.forEach(Surface::release)
            textures.forEach(SurfaceTexture::release)
            frames.close()
        }
    }
}
