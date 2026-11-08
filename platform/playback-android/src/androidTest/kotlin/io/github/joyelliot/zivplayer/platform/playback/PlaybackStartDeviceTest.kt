// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package io.github.joyelliot.zivplayer.platform.playback

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.core.media.*
import io.github.joyelliot.zivplayer.core.model.*
import io.github.joyelliot.zivplayer.core.player.*
import io.github.joyelliot.zivplayer.core.player.runtime.*
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackSurfaceLease
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackSurfacePort
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class PlaybackTestActivity : Activity()

/** Real SimpleBasePlayer on Android; decoder preparation and Play completion are controlled. */
class PlaybackStartDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun geometryIsPublishedWhileAutoplayAwaitsActualBackendCompletion() = withPlayer { player, backend ->
        val sequence = install(player, backend)
        val reply = main { player.startPlaybackRequest("fixture", "request-$sequence", sequence) }
        await { player.playWhenReady }
        val generation = backend.loads.last().generation
        val tracks = TrackSnapshot.of(listOf(TrackDescriptor(TrackId("video:0"), TrackKind.VIDEO,
            width = 1920, height = 1080)), emptyMap())
        runBlocking { backend.events.emit(BackendEvent.TracksChanged(generation, tracks)) }
        await { player.currentTracks.groups.any { it.getTrackFormat(0).width == 1920 } }
        assertFalse(reply.isDone)
        assertEquals(Player.STATE_BUFFERING, main { player.playbackState })
        backend.playGate = CompletableDeferred()
        prepared(backend, generation, tracks)
        await { backend.playCount == 1 }
        assertFalse("Autoplay must acknowledge backend completion, not optimistic READY", reply.isDone)
        assertFalse("Waiting for backend Play must not report actual playback", main { player.isPlaying })
        backend.playGate!!.complete(Unit)
        reply.get(5, TimeUnit.SECONDS)
        await { player.isPlaying }
    }

    @Test fun pauseStopAndReplacementCancelPreparingAutoplay() = withPlayer { player, backend ->
        for (action in listOf("pause", "stop", "replace")) {
            val sequence = install(player, backend)
            val old = backend.loads.last().generation
            val reply = main { player.startPlaybackRequest("fixture", "request-$sequence", sequence) }
            await { player.playWhenReady }
            when (action) {
                "pause" -> main { PlaybackRequestSequencer.invalidate(); player.pause() }
                "stop" -> main { PlaybackRequestSequencer.invalidate(); player.stop() }
                else -> install(player, backend) // Same media ID, new token and queue occurrence.
            }
            reply.get(5, TimeUnit.SECONDS)
            prepared(backend, old)
            if (action == "replace") prepared(backend, backend.loads.last().generation)
            await { player.playbackState != Player.STATE_BUFFERING }
            assertEquals("Old $action request must never start", 0, backend.playCount)
            assertFalse(main { player.playWhenReady })
        }
    }

    @Test fun preparationDeadlineDoesNotLeaveALateAutoplay() = withPlayer { player, backend ->
        val sequence = install(player, backend)
        val reply = main { player.startPlaybackRequest("fixture", "request-$sequence", sequence) }
        await { player.playWhenReady }
        val failure = runCatching { reply.get(25, TimeUnit.SECONDS) }.exceptionOrNull()
        assertTrue(failure is java.util.concurrent.ExecutionException && failure.cause is TimeoutCancellationException)
        await { !player.playWhenReady }
        prepared(backend, backend.loads.last().generation)
        await { player.playbackState == Player.STATE_READY }
        assertEquals(0, backend.playCount)
        // The timed-out wait must also leave the operation mutex usable.
        main { player.play() }
        await { backend.playCount == 1 && player.isPlaying }
    }

    private fun install(player: RuntimeSessionPlayer, backend: Backend): Long {
        val count = backend.loads.size
        val sequence = main {
            val sequence = PlaybackRequestSequencer.next()
            player.setMediaItem(MediaItem.Builder().setMediaId("fixture").setUri("file:///test-fixture.mkv")
                .setMediaMetadata(MediaMetadata.Builder().setTitle("Fixture").setExtras(Bundle().apply {
                    putString(PlaybackRequestMetadata.TOKEN_EXTRA, "request-$sequence")
                    putLong(PlaybackRequestMetadata.SEQUENCE_EXTRA, sequence)
                }).build()).build())
            sequence
        }
        await { backend.loads.size > count && player.playbackState == Player.STATE_BUFFERING }
        return sequence
    }

    private fun prepared(backend: Backend, generation: LoadGeneration, tracks: TrackSnapshot = TrackSnapshot.EMPTY) {
        runBlocking { backend.events.emit(BackendEvent.Prepared(generation, Milliseconds(30_000), tracks,
            PlayerCapabilities.of(PlayerCapability.entries.toSet()))) }
    }

    private fun withPlayer(test: (RuntimeSessionPlayer, Backend) -> Unit) {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, PlaybackTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val backend = Backend()
        val player = main {
            RuntimeSessionPlayer(Looper.getMainLooper(), context,
                progressRecorder = PlaybackProgressRecorder(History(), samplePeriodMs = null),
                ensurePlaybackForeground = {}, cancelPendingForeground = {}, onPlaybackPublished = {}) {
                PlaybackEngine(DefaultPlayerSession(backend, loadReadinessTimeoutMillis = 60_000), Surfaces)
            }
        }
        try { test(player, backend) } finally {
            backend.playGate?.complete(Unit)
            main { player.shutdownAsync().also { player.release() } }.get(5, TimeUnit.SECONDS)
            main { activity.finish() }
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (main(condition)) return
            SystemClock.sleep(10)
        }
        error("Timed out waiting for player state")
    }

    private fun <T> main(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return checkNotNull(result).getOrThrow()
    }

    private class Backend : PlayerBackend {
        override val events = MutableSharedFlow<BackendEvent>(extraBufferCapacity = 32)
        val loads = java.util.concurrent.CopyOnWriteArrayList<BackendLoadRequest>()
        @Volatile var playCount = 0
        var playGate: CompletableDeferred<Unit>? = null
        override suspend fun load(request: BackendLoadRequest) { loads += request }
        override suspend fun play() { playCount++; playGate?.await() }
        override suspend fun pause() = Unit
        override suspend fun stop() = Unit
        override suspend fun seekTo(request: BackendSeekRequest) = Unit
        override suspend fun setVolume(volume: VolumePercent) = Unit
        override suspend fun setPlaybackRate(playbackRate: PlaybackRatePermille) = Unit
        override suspend fun setMuted(muted: Boolean) = Unit
        override suspend fun selectTrack(kind: TrackKind, trackId: TrackId?) = Unit
        override suspend fun addSubtitle(source: SubtitleSource) = Unit
        override suspend fun close() = Unit
    }

    private object Surfaces : PlaybackSurfacePort {
        override fun attachSurfaceNow(surface: Surface): PlaybackSurfaceLease = error("No test surface")
        override fun detachSurfaceNow(lease: PlaybackSurfaceLease) = Unit
        override suspend fun attachSurface(surface: Surface): PlaybackSurfaceLease = error("No test surface")
        override suspend fun detachSurface(lease: PlaybackSurfaceLease) = Unit
        override suspend fun resizeSurface(lease: PlaybackSurfaceLease, width: Int, height: Int) = Unit
    }

    private class History : RecentMediaRepository {
        override fun observeRecentlyOpened(limit: Int): Flow<List<RecentMedia>> = emptyFlow()
        override suspend fun findById(id: MediaId): RecentMedia? = null
        override suspend fun findBySourceUri(sourceUri: DurableMediaUri): RecentMedia? = null
        override suspend fun remember(registration: MediaRegistration): MediaRecord = error("No test history")
        override suspend fun saveCheckpoint(checkpoint: PlaybackCheckpoint) = false
        override suspend fun remove(id: MediaId) = false
    }
}
