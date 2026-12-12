// SPDX-License-Identifier: GPL-3.0-or-later

@file:androidx.annotation.OptIn(
    markerClass = [androidx.media3.common.util.UnstableApi::class],
)

package io.github.joyelliot.zivplayer.platform.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.view.Surface
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem as Media3MediaItem
import androidx.media3.common.MediaMetadata as Media3MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.joyelliot.zivplayer.core.model.MediaId
import io.github.joyelliot.zivplayer.core.model.MediaItem
import io.github.joyelliot.zivplayer.core.model.MediaMetadata
import io.github.joyelliot.zivplayer.core.model.MediaSource
import io.github.joyelliot.zivplayer.core.model.Milliseconds
import io.github.joyelliot.zivplayer.core.model.PlaybackRatePermille
import io.github.joyelliot.zivplayer.core.model.QueueItem
import io.github.joyelliot.zivplayer.core.model.QueueItemId
import io.github.joyelliot.zivplayer.core.model.SubtitleSource
import io.github.joyelliot.zivplayer.core.model.VolumePercent
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import io.github.joyelliot.zivplayer.core.model.TrackKind
import io.github.joyelliot.zivplayer.core.media.MediaPlaybackPreferences
import io.github.joyelliot.zivplayer.core.media.SavedSubtitle
import io.github.joyelliot.zivplayer.core.media.matchTrack
import io.github.joyelliot.zivplayer.core.media.savedSelection
import io.github.joyelliot.zivplayer.core.player.CommandResult
import io.github.joyelliot.zivplayer.core.player.ErrorRecovery
import io.github.joyelliot.zivplayer.core.player.PlaybackSnapshot
import io.github.joyelliot.zivplayer.core.player.PlayerCapability
import io.github.joyelliot.zivplayer.core.player.PlayerCommand
import io.github.joyelliot.zivplayer.core.player.PlayerError
import io.github.joyelliot.zivplayer.core.player.PlayerSession
import io.github.joyelliot.zivplayer.core.player.PlayerStatus
import io.github.joyelliot.zivplayer.core.player.RepeatMode
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackSurfaceLease
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackSurfacePort
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackConfigurationPort
import io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackResourcePaths
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import kotlin.math.roundToInt

private const val MILLIS_TO_MICROS = 1_000L

internal data class PlaybackEngine(
    val session: PlayerSession,
    val surfacePort: PlaybackSurfacePort,
    val configurationPort: PlaybackConfigurationPort? = null,
    val captionPort: io.github.joyelliot.zivplayer.platform.exoplayer.PlaybackCaptionPort? = null,
)

internal class QueueItemIdGenerator(
    private val instanceId: String = UUID.randomUUID().toString(),
) {
    private val sequence = AtomicLong(0L)

    fun next(): QueueItemId = QueueItemId("queue:$instanceId:${sequence.getAndIncrement()}")
}

internal class SetMediaRequestFence(
    private val nextSequence: () -> Long = PlaybackRequestSequencer::next,
    private val currentSequence: () -> Long = PlaybackRequestSequencer::current,
    private val invalidateSequence: () -> Unit = { PlaybackRequestSequencer.invalidate() },
) {
    private val generation = AtomicLong(0L)
    private val pendingGeneration = AtomicLong(NO_PENDING_GENERATION)
    private val pendingSequence = AtomicLong(NO_PENDING_SEQUENCE)

    fun begin(requestSequence: Long?): Ticket {
        val sequence = requestSequence ?: nextSequence()
        if (sequence != currentSequence()) return Ticket(sequence, STALE_GENERATION)
        val ticket = Ticket(sequence, generation.incrementAndGet())
        pendingSequence.set(ticket.sequence)
        pendingGeneration.set(ticket.generation)
        return ticket
    }

    fun invalidate() {
        invalidateSequence()
        generation.incrementAndGet()
        pendingGeneration.set(NO_PENDING_GENERATION)
        pendingSequence.set(NO_PENDING_SEQUENCE)
    }

    fun isCurrent(ticket: Ticket): Boolean =
        ticket.generation == generation.get() && ticket.sequence == currentSequence()

    fun hasPendingRequest(): Boolean =
        pendingGeneration.get() == generation.get() && pendingSequence.get() == currentSequence()

    fun finish(ticket: Ticket) {
        if (pendingGeneration.compareAndSet(ticket.generation, NO_PENDING_GENERATION)) {
            pendingSequence.compareAndSet(ticket.sequence, NO_PENDING_SEQUENCE)
        }
    }

    data class Ticket(
        val sequence: Long,
        val generation: Long,
    )

    private companion object {
        const val STALE_GENERATION = Long.MIN_VALUE
        const val NO_PENDING_GENERATION = Long.MIN_VALUE
        const val NO_PENDING_SEQUENCE = Long.MIN_VALUE
    }
}

internal class RuntimeSessionPlayer(
    applicationLooper: Looper,
    private val context: Context,
    private val queueItemIdGenerator: QueueItemIdGenerator = QueueItemIdGenerator(),
    private val setMediaRequestFence: SetMediaRequestFence = SetMediaRequestFence(),
    private val progressRecorder: PlaybackProgressRecorder,
    private val ensurePlaybackForeground: () -> Unit,
    private val cancelPendingForeground: () -> Unit,
    private val onPlaybackPublished: () -> Unit,
    private val preferencesProvider: PlaybackHistoryProvider? = null,
    private val onConfigurationStatus: (String?) -> Unit = {},
    private val engineFactory: () -> PlaybackEngine,
) : SimpleBasePlayer(applicationLooper) {
    private val applicationHandler = Handler(applicationLooper)
    private val scope = CoroutineScope(
        SupervisorJob() + applicationHandler.asCoroutineDispatcher("ZivMedia3Player"),
    )
    private val shutdownStarted = AtomicBoolean(false)
    private var surfaceShutdownRequested = false
    private val shutdownCompletion = CompletableDeferred<Unit>()
    private val operationGate = Mutex()
    // Media3 can issue another edit against its optimistic playlist before the
    // previous future completes. Resolve indices only after that edit has settled.
    private val queueOperationGate = Mutex()
    private var pendingQueueOperations = 0
    private var queueReplacementGeneration = 0L
    private var playIntentGeneration = 0L
    private data class RequestPlayIntent(val sequence: Long, val generation: Long, val item: QueueItemId)
    private var requestPlayIntent: RequestPlayIntent? = null
    @Volatile private var pendingAutomaticCompletion: Pair<QueueItemId, Long>? = null
    private val audioFocusPolicy = PlaybackAudioFocusPolicy()
    private val audioFocus = AndroidPlaybackAudioFocus(context, applicationLooper, ::onAudioFocusChanged)
    private var playWhenReadyChangeReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    private var lastServiceOwnedSequence = PlaybackRequestSequencer.current()

    private var engine = engineFactory()
    private var engineEpoch = 0L

    @Volatile
    private var snapshot: PlaybackSnapshot = engine.session.snapshot.value

    private var videoOutput: Any? = null
    private var videoSurfaceRequestToken = 0L
    private var surfaceLease: PlaybackSurfaceLease? = null
    private var retainedMediaItems: Map<QueueItemId, Media3MediaItem> = emptyMap()
    private val activeMediaItem: Media3MediaItem? get() = retainedMediaItems[engine.session.snapshot.value.queue.currentItem?.id]
    private var lastMarkedOccurrence: Pair<Long, QueueItemId>? = null
    private val subtitleUris = mutableSetOf<String>()
    private var subtitleRequestGeneration = 0L
    private var snapshotCollector: Job
    private var eventCollector: Job
    private var captionCollector: Job? = null
    private var configurationJob: Job? = null
    private val configurationReady = CompletableDeferred<Unit>()
    private var preferences = PlayerPreferences()
    internal var configurationMessage: String? = null
        private set
    private var pendingDefaultRate: QueueItemId? = null
    private var pendingTrackRestore: PendingTrackRestore? = null
    private var currentSiblingFonts: List<Pair<String, String>> = emptyList()
    private var restoringTracks = false
    private var pendingImportedChoice: PendingImportedChoice? = null
    private var trackIntentGeneration = 0L
    private data class TemporaryRateLease(val owner: Any, val token: Long, val epoch: Long,
        val item: QueueItemId, val original: PlaybackRatePermille)
    private var temporaryRateLease: TemporaryRateLease? = null
    private val retiredTemporaryTokens = java.util.WeakHashMap<Any, Long>()

    internal fun setTemporaryPlaybackSpeed(owner: Any, token: Long, mediaId: String?, sequence: Long,
        index: Int, rate: Float?): ListenableFuture<*> = launchFuture {
        if (token <= 0) return@launchFuture
        val lease = temporaryRateLease
        if (rate == null) {
            retireTemporaryToken(owner, token)
            if (lease?.owner == owner && lease.token == token) restoreTemporaryRate()
            return@launchFuture
        }
        require(rate.isFinite() && rate in 0.25f..4f) { "Invalid temporary speed." }
        if (token <= (retiredTemporaryTokens[owner] ?: 0L)) return@launchFuture
        val current = engine.session.snapshot.value
        val item = current.queue.currentItem ?: return@launchFuture
        if (!current.playWhenReady || current.status != PlayerStatus.PLAYING ||
            item.media.id.value != mediaId || current.queue.currentIndex != index ||
            activeMediaItem?.mediaMetadata?.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) != sequence) return@launchFuture
        if (lease != null && (lease.owner != owner || lease.token != token)) return@launchFuture
        if (lease == null) temporaryRateLease = TemporaryRateLease(owner, token, engineEpoch, item.id, current.playbackRate)
        dispatchOrThrow(PlayerCommand.SetPlaybackRate(PlaybackRatePermille((rate * PERMILLE_DIVISOR).roundToInt())))
    }

    internal fun endControllerTemporarySpeed(owner: Any): ListenableFuture<*> = launchFuture {
        retireTemporaryToken(owner, Long.MAX_VALUE)
        if (temporaryRateLease?.owner == owner) restoreTemporaryRate()
    }

    private fun retireTemporaryToken(owner: Any, token: Long) {
        retiredTemporaryTokens[owner] = maxOf(retiredTemporaryTokens[owner] ?: 0L, token)
    }

    private suspend fun restoreTemporaryRate() {
        val lease = temporaryRateLease ?: return
        retireTemporaryToken(lease.owner, lease.token)
        temporaryRateLease = null
        val current = engine.session.snapshot.value
        if (lease.epoch == engineEpoch && lease.item == current.queue.currentItem?.id && current.error == null &&
            current.status != PlayerStatus.CLOSED) dispatchOrThrow(PlayerCommand.SetPlaybackRate(lease.original))
    }

    init {
        progressRecorder.bind(engineEpoch, snapshot)
        snapshotCollector = startSnapshotCollector(engine, engineEpoch)
        eventCollector = startEventCollector(engine, engineEpoch)
        captionCollector = startCaptionCollector(engine)
        configurationJob = scope.launch {
            val repository = preferencesProvider?.playerPreferencesRepository
            if (repository == null) { configurationReady.complete(Unit); return@launch }
            try {
                repository.preferences.collect { value ->
                    operationGate.withLock {
                        preferences = value
                        if (!value.rememberTrackSelection) clearPendingTrackRestore()
                        applyPlaybackConfiguration()
                    }
                    configurationReady.complete(Unit)
                }
            } catch (failure: CancellationException) { throw failure
            } catch (failure: Exception) {
                configurationMessage = context.getString(R.string.playback_settings_read_failed, failure.message.orEmpty())
                onConfigurationStatus(configurationMessage)
            } finally { configurationReady.complete(Unit) }
        }
    }

    override fun getState(): State {
        val snapshot = snapshot
        val projection = snapshot.toMedia3Projection()
        val volume = snapshot.volume.value / PERCENT_DIVISOR
        val awaitingRequestPlay = requestPlayIntent?.let {
            it.sequence == PlaybackRequestSequencer.current() && it.generation == playIntentGeneration &&
                it.item == snapshot.queue.currentItem?.id && snapshot.error == null
        } == true
        val builder = State.Builder()
            .setAvailableCommands(snapshot.availableMedia3Commands())
            .setPlayWhenReady(
                snapshot.playWhenReady || awaitingRequestPlay,
                playWhenReadyChangeReason,
            )
            .setPlaybackState(if (awaitingRequestPlay && !snapshot.playWhenReady) Player.STATE_BUFFERING else projection.playbackState)
            .setIsLoading(projection.isLoading)
            .setRepeatMode(snapshot.repeatMode.toMedia3RepeatMode())
            .setShuffleModeEnabled(snapshot.shuffleEnabled)
            .setPlaybackParameters(
                PlaybackParameters(snapshot.playbackRate.value / PERMILLE_DIVISOR),
            )
            .setVolume(if (snapshot.muted) 0f else volume)
            .setUnmuteVolume(volume)
            .setAudioAttributes(PLAYBACK_AUDIO_ATTRIBUTES)
            .setTrackSelectionParameters(snapshot.queue.currentItem?.id?.value?.let {
                snapshot.tracks.toMedia3SelectionParameters(it)
            } ?: TrackSelectionParameters.DEFAULT)

        val captions = engine.captionPort?.captions?.value
        builder.setCurrentCues(captions?.takeIf {
            it.itemId == snapshot.queue.currentItem?.id && snapshot.status !in setOf(
                PlayerStatus.IDLE, PlayerStatus.ERROR, PlayerStatus.ENDED, PlayerStatus.CLOSED)
        }?.cues ?: androidx.media3.common.text.CueGroup.EMPTY_TIME_ZERO)

        if (projection.exposesError) {
            builder.setPlayerError(snapshot.error?.toPlaybackException())
        }

        if (snapshot.queue.items.isNotEmpty()) {
            val currentIndex = checkNotNull(snapshot.queue.currentIndex)
            val playlistData = snapshot.toMedia3Playlist(retainedMediaItems)
            if (snapshot.shuffleEnabled && snapshot.shuffleOrder.size == playlistData.size && playlistData.size > 1) {
                val baseTimeline = State.Builder().setPlaylist(playlistData).build().timeline
                val currentData = playlistData[currentIndex]
                builder.setPlaylist(
                    ShuffledPlaylistTimeline(baseTimeline, snapshot.shuffleOrder),
                    currentData.tracks,
                    currentData.mediaMetadata,
                )
            } else {
                builder.setPlaylist(playlistData)
            }
            builder
                .setCurrentMediaItemIndex(currentIndex)
                .setContentPositionMs(snapshot.timeline.position.value)
                .setContentBufferedPositionMs {
                    snapshot.timeline.bufferedPosition?.value ?: snapshot.timeline.position.value
                }
                .setTotalBufferedDurationMs {
                    val buffered = snapshot.timeline.bufferedPosition ?: snapshot.timeline.position
                    (buffered.value - snapshot.timeline.position.value).coerceAtLeast(0L)
                }
        }
        return builder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val intent = ++playIntentGeneration
        // The request-owned Play sent after installation must not cancel a newer media
        // request that may already be resolving. Pause remains an explicit cancellation.
        if (!playWhenReady) {
            setMediaRequestFence.invalidate()
            lastServiceOwnedSequence = PlaybackRequestSequencer.current()
            clearPendingTrackRestore()
            releaseAudioFocus()
        }
        var playSequence = PlaybackRequestSequencer.current()
        val replacement = queueReplacementGeneration
        val followsInstallation = playWhenReady && (pendingQueueOperations > 0 || setMediaRequestFence.hasPendingRequest())
        var playItem = engine.session.snapshot.value.queue.currentItem?.id
        return launchFuture(beforeOperation = {
            if (playWhenReady) {
                queueOperationGate.withLock { /* Wait for preceding queue edits, outside operationGate. */ }
                if (followsInstallation && intent == playIntentGeneration && replacement == queueReplacementGeneration &&
                    PlaybackRequestSequencer.current() == lastServiceOwnedSequence) {
                    playSequence = PlaybackRequestSequencer.current()
                    playItem = engine.session.snapshot.value.queue.currentItem?.id
                }
                // Metadata can reach the controller while per-item installation is still in flight.
                // Wait outside the mutex, retaining the original item/sequence cancellation fence.
                withTimeout(20_000L) {
                    while (playSequence == PlaybackRequestSequencer.current() && setMediaRequestFence.hasPendingRequest()) delay(20L)
                }
                if (followsInstallation && playSequence == PlaybackRequestSequencer.current() && playSequence == lastServiceOwnedSequence) {
                    playItem = engine.session.snapshot.value.queue.currentItem?.id
                }
                playItem?.let { awaitMediaPreparation(it, playSequence) }
                pendingTrackRestore?.takeIf { it.itemId == playItem }?.let { awaitInitialTrackRestore(it) }
            }
        }) {
            if (playWhenReady && (intent != playIntentGeneration || playSequence != PlaybackRequestSequencer.current() ||
                    playSequence != lastServiceOwnedSequence ||
                    playItem != engine.session.snapshot.value.queue.currentItem?.id)) return@launchFuture
            playWhenReadyChangeReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
            if (playWhenReady) {
                startPreparedPlayback {
                    intent == playIntentGeneration && playSequence == PlaybackRequestSequencer.current() &&
                        playSequence == lastServiceOwnedSequence && playItem == engine.session.snapshot.value.queue.currentItem?.id
                }
            } else {
                restoreTemporaryRate()
                dispatchOrThrow(PlayerCommand.Pause)
            }
            if (!playWhenReady) {
                progressRecorder.flushPause(engineEpoch, engine.session.snapshot.value)
            }
        }
    }

    internal fun startPlaybackRequest(mediaId: String?, token: String?, sequence: Long): ListenableFuture<*> {
        if (mediaId.isNullOrBlank() || token.isNullOrBlank() || sequence <= 0) {
            return failedFuture("Invalid playback request.")
        }
        var intent: RequestPlayIntent? = null
        fun matchesRequest(): Boolean {
            val item = activeMediaItem ?: return false
            val extras = item.mediaMetadata.extras
            return item.mediaId == mediaId && extras?.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == token &&
                extras.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) == sequence
        }
        fun isCurrent(): Boolean = intent?.let {
            it.generation == playIntentGeneration && sequence == PlaybackRequestSequencer.current() &&
                sequence == lastServiceOwnedSequence && it.item == engine.session.snapshot.value.queue.currentItem?.id &&
                matchesRequest()
        } == true
        // A public Player.play() future blocks ALL SimpleBasePlayer invalidations while
        // waiting for prepare/track restoration, including early video geometry. This
        // command has its own acknowledgement, leaving those state updates observable.
        val future = launchFuture(waitTimeoutMs = 20_000L, beforeOperation = {
            withTimeout(20_000L) {
                while (sequence == PlaybackRequestSequencer.current()) {
                    queueOperationGate.withLock { }
                    if (!setMediaRequestFence.hasPendingRequest() && matchesRequest()) break
                    delay(20L)
                }
            }
            if (sequence == PlaybackRequestSequencer.current() && sequence == lastServiceOwnedSequence && matchesRequest()) {
                val item = checkNotNull(engine.session.snapshot.value.queue.currentItem).id
                intent = RequestPlayIntent(sequence, ++playIntentGeneration, item)
                requestPlayIntent = intent
                playWhenReadyChangeReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                invalidateState()
                awaitMediaPreparation(item, sequence)
                if (isCurrent()) pendingTrackRestore?.takeIf { it.itemId == item }?.let { awaitInitialTrackRestore(it) }
            }
        }) {
            if (isCurrent()) startPreparedPlayback(::isCurrent)
        }
        future.addListener({
            if (requestPlayIntent === intent) {
                requestPlayIntent = null
                invalidateState()
            }
        }, com.google.common.util.concurrent.MoreExecutors.directExecutor())
        return future
    }

    private suspend fun startPreparedPlayback(isCurrent: () -> Boolean) {
        try {
            if (pendingDefaultRate == engine.session.snapshot.value.queue.currentItem?.id) {
                dispatchOrThrow(PlayerCommand.SetPlaybackRate(preferences.defaultPlaybackRate))
                pendingDefaultRate = null
            }
            if (!isCurrent()) return
            check(audioFocusPolicy.requestPlay {
                ensurePlaybackForeground()
                audioFocus.request()
            }) { "Audio focus is unavailable. Playback remains paused." }
            dispatchOrThrow(PlayerCommand.Play)
        } catch (failure: Throwable) {
            releaseAudioFocus()
            throw failure
        }
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        ++playIntentGeneration
        setMediaRequestFence.invalidate()
        lastServiceOwnedSequence = PlaybackRequestSequencer.current()
        subtitleRequestGeneration++
        ++trackIntentGeneration
        clearPendingTrackRestore()
        pendingImportedChoice = null
        releaseAudioFocus()
        return launchFuture {
            restoreTemporaryRate()
            val beforeStop = engine.session.snapshot.value
            dispatchOrThrow(PlayerCommand.Stop)
            if (beforeStop.queue.currentItem != null && beforeStop.status != PlayerStatus.IDLE) {
                progressRecorder.flushStop(engineEpoch, engine.session.snapshot.value)
            }
        }
    }

    override fun handleRelease(): ListenableFuture<*> = shutdownAsync()

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> = dispatch(
        PlayerCommand.SetRepeatMode(repeatMode.toCoreRepeatMode()),
    )

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> = dispatch(
        PlayerCommand.SetShuffleMode(shuffleModeEnabled),
    )

    override fun handleSetTrackSelectionParameters(parameters: TrackSelectionParameters): ListenableFuture<*> {
        ++trackIntentGeneration
        clearPendingTrackRestore() // An explicit choice always wins over a delayed restore.
        pendingImportedChoice = null
        return launchFuture {
        clearPendingTrackRestore()
        pendingImportedChoice = null
        val current = engine.session.snapshot.value
        val queueItem = checkNotNull(current.queue.currentItem) { "No media is loaded." }
        val commands = current.tracks.selectionCommands(queueItem.id.value, parameters)
        commands.forEach { command ->
            dispatchOrThrow(command)
            persistChoice {
                preferencesProvider?.mediaPlaybackPreferencesRepository?.saveTrack(queueItem.media.id,
                    command.trackId?.let(current.tracks.available::savedSelection), command.kind)
            }
        }
        invalidateState()
        }
    }

    override fun handleSetPlaybackParameters(
        playbackParameters: PlaybackParameters,
    ): ListenableFuture<*> {
        if (playbackParameters.pitch != 1f) {
            return failedFuture("Pitch adjustment is not supported by the playback contract.")
        }
        val permille = (playbackParameters.speed * PERMILLE_DIVISOR).roundToInt()
        if (permille !in MIN_RATE_PERMILLE..MAX_RATE_PERMILLE) {
            return failedFuture("Playback speed must be between 0.25x and 4.0x.")
        }
        return launchFuture {
            pendingDefaultRate = null
            temporaryRateLease?.let { retireTemporaryToken(it.owner, it.token) }
            temporaryRateLease = null
            dispatchOrThrow(PlayerCommand.SetPlaybackRate(PlaybackRatePermille(permille)))
        }
    }

    override fun handleSetVolume(volume: Float, volumeOperationType: Int): ListenableFuture<*> {
        val percent = VolumePercent((volume * PERCENT_DIVISOR).roundToInt().coerceIn(0, 100))
        return when (volumeOperationType) {
            C.VOLUME_OPERATION_TYPE_MUTE -> dispatch(PlayerCommand.SetMuted(true))
            C.VOLUME_OPERATION_TYPE_UNMUTE -> dispatchAll(
                PlayerCommand.SetVolume(percent),
                PlayerCommand.SetMuted(false),
            )

            else -> if (snapshot.muted && percent != VolumePercent.MUTED) {
                dispatchAll(PlayerCommand.SetVolume(percent), PlayerCommand.SetMuted(false))
            } else {
                dispatch(PlayerCommand.SetVolume(percent))
            }
        }
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        if (videoOutput !is Surface) {
            return failedFuture("Only direct Surface output is supported.")
        }
        val token = VideoSurfaceRequests.current()
        return surfaceOperation {
            // MediaSession 在 void Player 调用返回后就确认输出切换，不等待 pending future。
            val nextLease = if (!requiresEngineReset() && engine.session.snapshot.value.status != PlayerStatus.CLOSED)
                engine.surfacePort.attachSurfaceNow(videoOutput) else {
                surfaceLease?.let(engine.surfacePort::detachSurfaceNow)
                null
            }
            videoSurfaceRequestToken = token
            this.videoOutput = videoOutput
            surfaceLease = nextLease
        }
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        return surfaceOperation(allowAfterShutdown = true) {
            if (videoOutput != null && videoOutput !== this.videoOutput) {
                return@surfaceOperation
            }
            surfaceLease?.let(engine.surfacePort::detachSurfaceNow)
            surfaceLease = null
            this.videoOutput = null
            videoSurfaceRequestToken = 0L
        }
    }

    private fun surfaceOperation(allowAfterShutdown: Boolean = false, block: () -> Unit): ListenableFuture<*> {
        if ((shutdownStarted.get() || surfaceShutdownRequested) && !allowAfterShutdown)
            return failedFuture("The playback service is shutting down.")
        return try {
            check(Looper.myLooper() === applicationLooper)
            // 不经过会被字幕导入/磁盘读取持有的 operationGate；后端同主线程串行维护租约。
            block()
            Futures.immediateVoidFuture()
        } catch (failure: Throwable) { failedFuture(failure) }
    }

    internal fun onVideoFrameRendered(surface: Surface, itemId: QueueItemId) {
        val queue = engine.session.snapshot.value.queue
        if (surface !== videoOutput || queue.currentItem?.id != itemId) return
        val item = retainedMediaItems[itemId] ?: return
        VideoSurfaceRequests.markRendered(RenderedVideoFrame(videoSurfaceRequestToken, item.mediaId,
            item.mediaMetadata.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) ?: 0L,
            queue.currentIndex ?: return))
    }

    override fun handleSetMediaItems(
        mediaItems: List<Media3MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        if (mediaItems.isEmpty()) {
            ++queueReplacementGeneration
            ++playIntentGeneration
            setMediaRequestFence.invalidate()
            lastServiceOwnedSequence = PlaybackRequestSequencer.current()
            return enqueueQueueOperation { clearMediaQueue(queueReplacementGeneration) }
        }
        if (mediaItems.size > MAX_QUEUE_ITEMS) {
            return failedFuture("Choose between 1 and $MAX_QUEUE_ITEMS media items.")
        }
        val normalizedIndex = if (startIndex == C.INDEX_UNSET) 0 else startIndex
        val normalizedPosition = if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs
        if (normalizedIndex !in mediaItems.indices || normalizedPosition < 0L) {
            return failedFuture("The requested media start position is invalid.")
        }
        var requestTicket = setMediaRequestFence.begin(
            mediaItems[normalizedIndex].mediaMetadata.extras
                ?.takeIf { it.containsKey(PlaybackRequestMetadata.SEQUENCE_EXTRA) }
                ?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA),
        )
        if (!setMediaRequestFence.isCurrent(requestTicket)) return Futures.immediateVoidFuture()
        val replacement = ++queueReplacementGeneration
        ++playIntentGeneration
        lastServiceOwnedSequence = requestTicket.sequence
        clearPendingTrackRestore()
        val mediaSequence = requestTicket.sequence

        fun retainInstallation(): Boolean {
            if (replacement != queueReplacementGeneration) return false
            if (setMediaRequestFence.isCurrent(requestTicket)) return true
            val sequence = PlaybackRequestSequencer.current()
            // Pause/Stop cancel playback, not an already accepted playlist replacement.
            // A newer SAF reservation remains external (not service-owned) and wins.
            if (sequence != lastServiceOwnedSequence) return false
            requestTicket = setMediaRequestFence.begin(sequence)
            return setMediaRequestFence.isCurrent(requestTicket)
        }

        return enqueueQueueOperation { launchFuture {
            try {
                if (!retainInstallation()) return@launchFuture
                restoreTemporaryRate()
                rebuildEngineIfRequired()
                if (!retainInstallation()) return@launchFuture
                val resolved = mediaItems.map { resolveMediaItem(it, mediaSequence) }
                if (!retainInstallation()) return@launchFuture
                retainedMediaItems = retainedMediaItems + resolved.associate { it.queueItem.id to it.mediaItem }
                try {
                    releaseAudioFocus()
                    dispatchOrThrow(
                        PlayerCommand.SetQueue(
                            items = resolved.map { it.queueItem },
                            startIndex = normalizedIndex,
                            startPosition = Milliseconds(normalizedPosition),
                            // Installing a replacement never inherits playback intent. The client
                            // issues Play only after the same request token is observed as current,
                            // so a superseded slow SAF request cannot start by itself.
                            playWhenReady = false,
                        ),
                    )
                    clearSubtitleSources()
                    if (retainInstallation()) prepareCurrentItem(requestTicket)
                    scheduleTrackRestore()
                    scheduleImportedChoice()
                    invalidateState()
                } finally {
                    val ids = engine.session.snapshot.value.queue.items.map { it.id }.toSet()
                    retainedMediaItems = retainedMediaItems.filterKeys { it in ids }
                }
            } finally {
                setMediaRequestFence.finish(requestTicket)
            }
        } }
    }

    internal fun scrubSeek(mediaId: String?, sequence: Long, index: Int, positionMs: Long,
        exact: Boolean): ListenableFuture<*> = enqueueQueueOperation { launchFuture {
        require(positionMs >= 0 && sequence > 0 && !mediaId.isNullOrBlank()) { "Invalid scrub target." }
        val current = engine.session.snapshot.value
        if (current.queue.currentItem?.media?.id?.value != mediaId || current.queue.currentIndex != index ||
            activeMediaItem?.mediaMetadata?.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) != sequence) return@launchFuture
        val target = current.timeline.duration?.value?.let { positionMs.coerceAtMost(it) } ?: positionMs
        dispatchOrThrow(PlayerCommand.SeekTo(Milliseconds(target),
            if (exact) io.github.joyelliot.zivplayer.core.player.SeekPrecision.EXACT
            else io.github.joyelliot.zivplayer.core.player.SeekPrecision.KEYFRAME))
    } }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        val intent = playIntentGeneration
        return enqueueQueueOperation {
        val snapshot = engine.session.snapshot.value
        val currentIndex = snapshot.queue.currentIndex ?: return@enqueueQueueOperation failedFuture("The queue is empty.")
        val normalizedPosition = if (positionMs == C.TIME_UNSET) 0L else positionMs.coerceAtLeast(0L)
        when {
            mediaItemIndex == currentIndex -> dispatch(
                PlayerCommand.SeekTo(Milliseconds(normalizedPosition)),
            )

            mediaItemIndex in snapshot.queue.items.indices -> transitionTo(mediaItemIndex, normalizedPosition,
                (snapshot.playWhenReady || seekCommand == Player.COMMAND_SEEK_TO_MEDIA_ITEM) && intent == playIntentGeneration)

            else -> failedFuture("The requested media item index is invalid.")
        }
        }
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<Media3MediaItem>): ListenableFuture<*> =
        editMediaQueue(index, index, mediaItems)

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<Media3MediaItem>): ListenableFuture<*> =
        editMediaQueue(fromIndex, toIndex, mediaItems)

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> =
        editMediaQueue(fromIndex, toIndex, emptyList())

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        val replacement = queueReplacementGeneration
        val intent = playIntentGeneration
        return enqueueQueueOperation {
            val items = engine.session.snapshot.value.queue.items.toMutableList()
            val from = fromIndex.coerceIn(0, items.size)
            val to = toIndex.coerceIn(from, items.size)
            val moving = items.subList(from, to).toList()
            items.subList(from, to).clear()
            items.addAll(newIndex.coerceIn(0, items.size), moving)
            applyEditedQueue(items, emptyMap(), from, replacement, intent)
        }
    }

    private fun editMediaQueue(fromIndex: Int, toIndex: Int, mediaItems: List<Media3MediaItem>): ListenableFuture<*> {
        val replacement = queueReplacementGeneration
        val intent = playIntentGeneration
        return enqueueQueueOperation {
            val current = engine.session.snapshot.value.queue
            val from = fromIndex.coerceIn(0, current.items.size)
            val to = toIndex.coerceIn(from, current.items.size)
            if (current.items.size - (to - from) + mediaItems.size > MAX_QUEUE_ITEMS) {
                return@enqueueQueueOperation failedFuture("A queue can contain at most $MAX_QUEUE_ITEMS media items.")
            }
            val sequence = PlaybackRequestSequencer.current()
            val added = mediaItems.map { resolveMediaItem(it, sequence) }
            val items = current.items.toMutableList().apply {
                subList(from, to).clear()
                addAll(from, added.map { it.queueItem })
            }
            applyEditedQueue(items, added.associate { it.queueItem.id to it.mediaItem }, from, replacement, intent)
        }
    }

    private fun applyEditedQueue(items: List<QueueItem>, added: Map<QueueItemId, Media3MediaItem>, successor: Int,
        replacement: Long, intent: Long): ListenableFuture<*> {
        val current = engine.session.snapshot.value
        if (items == current.queue.items) return Futures.immediateVoidFuture()
        if (items.isEmpty()) return clearMediaQueue(replacement)
        val selected = current.queue.currentItem
        if (selected == null || selected !in items || requiresEngineReset()) {
            val automatic = pendingAutomaticCompletion?.let { (from, sequence) ->
                from == selected?.id && sequence == PlaybackRequestSequencer.current() && sequence == lastServiceOwnedSequence
            } == true
            val index = items.indexOf(selected).takeIf { it >= 0 } ?: successor.coerceIn(items.indices)
            return transitionTo(index, if (selected in items) current.timeline.position.value else 0L,
                (current.playWhenReady || automatic) && intent == playIntentGeneration,
                replacementQueue = items, additionalMedia = added, queueGeneration = replacement)
        }
        return launchFuture {
            // Edits surrounding the current item must not cancel its track restoration or reload it.
            if (replacement != queueReplacementGeneration) return@launchFuture
            restoreTemporaryRate()
            dispatchOrThrow(PlayerCommand.EditQueue(items))
            retainedMediaItems = (retainedMediaItems + added).filterKeys { id -> items.any { it.id == id } }
            invalidateState()
        }
    }

    private fun clearMediaQueue(replacement: Long): ListenableFuture<*> {
        setMediaRequestFence.invalidate()
        lastServiceOwnedSequence = PlaybackRequestSequencer.current()
        ++trackIntentGeneration
        clearPendingTrackRestore()
        pendingImportedChoice = null
        releaseAudioFocus()
        return launchFuture {
            if (replacement != queueReplacementGeneration) return@launchFuture
            restoreTemporaryRate()
            val before = engine.session.snapshot.value
            if (before.queue.currentItem != null) progressRecorder.flushStop(engineEpoch, before)
            rebuildEngineIfRequired()
            dispatchOrThrow(PlayerCommand.ClearQueue)
            clearSubtitleSources()
            retainedMediaItems = emptyMap()
            pendingDefaultRate = null
            invalidateState()
        }
    }

    /** Called by the core's completion hook; all work continues on the service's application looper. */
    internal fun advanceAfterCompletion(from: QueueItemId, suggestedTargetIndex: Int? = null) {
        val sequence = PlaybackRequestSequencer.current()
        val completion = from to sequence
        pendingAutomaticCompletion = completion
        applicationHandler.post {
            val operation = enqueueQueueOperation {
            val current = engine.session.snapshot.value
            val currentIndex = current.queue.currentIndex
            val currentTarget = suggestedTargetIndex?.takeIf { it in current.queue.items.indices } ?: when {
                currentIndex == null -> null
                current.repeatMode == RepeatMode.ONE -> currentIndex
                currentIndex < current.queue.items.lastIndex -> currentIndex + 1
                current.repeatMode == RepeatMode.ALL -> 0
                else -> null
            }
            if (!shutdownStarted.get() && !setMediaRequestFence.hasPendingRequest() && sequence == lastServiceOwnedSequence && sequence == PlaybackRequestSequencer.current() &&
                current.status == PlayerStatus.ENDED && current.queue.currentItem?.id == from && currentTarget != null) {
                transitionTo(currentTarget, 0L, true, expectedSequence = sequence)
            } else Futures.immediateVoidFuture()
            }
            operation.addListener({
                if (pendingAutomaticCompletion == completion) pendingAutomaticCompletion = null
                runCatching { operation.get() }.onFailure {
                    Log.w("ZivMedia3Player", "The next media could not be opened.", it)
                }
            }, java.util.concurrent.Executor { applicationHandler.post(it) })
        }
    }

    private fun transitionTo(index: Int, positionMs: Long, play: Boolean, expectedSequence: Long? = null,
        replacementQueue: List<QueueItem>? = null, additionalMedia: Map<QueueItemId, Media3MediaItem> = emptyMap(),
        queueGeneration: Long? = null): ListenableFuture<*> {
        if (expectedSequence != null && PlaybackRequestSequencer.current() != expectedSequence) return Futures.immediateVoidFuture()
        val items = replacementQueue ?: engine.session.snapshot.value.queue.items
        val target = items.getOrNull(index) ?: return failedFuture("The requested media item no longer exists.")
        val ticket = setMediaRequestFence.begin(expectedSequence)
        if (!setMediaRequestFence.isCurrent(ticket)) return Futures.immediateVoidFuture()
        lastServiceOwnedSequence = ticket.sequence
        ++trackIntentGeneration
        clearPendingTrackRestore()
        val reply = SettableFuture.create<Void>()
        val media = retainedMediaItems + additionalMedia
        val job = scope.launch {
            try {
                configurationReady.await()
                operationGate.withLock {
                    // Pause cancels automatic playback, but an accepted incremental edit
                    // still removes/replaces its item. A newer complete queue supersedes it.
                    val installCurrent = queueGeneration?.let { it == queueReplacementGeneration }
                        ?: setMediaRequestFence.isCurrent(ticket)
                    if (!installCurrent || shutdownStarted.get()) return@withLock
                    restoreTemporaryRate()
                    releaseAudioFocus()
                    rebuildEngineIfRequired()
                    if (queueGeneration != null && queueGeneration != queueReplacementGeneration) return@withLock
                    retainedMediaItems = media
                    dispatchOrThrow(PlayerCommand.SetQueue(items, index, Milliseconds(positionMs), false))
                    retainedMediaItems = retainedMediaItems.filterKeys { id -> items.any { it.id == id } }
                    clearSubtitleSources()
                    prepareCurrentItem(ticket)
                    invalidateState()
                }
                awaitMediaPreparation(target.id, ticket.sequence)
                pendingTrackRestore?.takeIf { it.itemId == target.id }?.let { awaitInitialTrackRestore(it) }
                operationGate.withLock {
                    if (!setMediaRequestFence.isCurrent(ticket) || shutdownStarted.get() || engine.session.snapshot.value.queue.currentItem?.id != target.id) return@withLock
                    if (pendingDefaultRate == target.id) {
                        dispatchOrThrow(PlayerCommand.SetPlaybackRate(preferences.defaultPlaybackRate))
                        pendingDefaultRate = null
                    }
                    if (play) {
                        check(audioFocusPolicy.requestPlay { ensurePlaybackForeground(); audioFocus.request() }) { "Audio focus is unavailable. Playback remains paused." }
                        dispatchOrThrow(PlayerCommand.Play)
                    }
                    invalidateState()
                }
                reply.set(null)
            } catch (failure: Throwable) {
                releaseAudioFocus()
                Log.w("ZivMedia3Player", "Queue transition failed.", failure)
                reply.setException(failure)
            } finally {
                val ids = engine.session.snapshot.value.queue.items.map { it.id }.toSet()
                retainedMediaItems = retainedMediaItems.filterKeys { it in ids }
                setMediaRequestFence.finish(ticket)
            }
        }
        job.invokeOnCompletion { failure ->
            if (!reply.isDone) {
                setMediaRequestFence.finish(ticket)
                reply.setException(failure ?: CancellationException("The queue transition was cancelled."))
            }
        }
        return reply
    }

    private suspend fun awaitMediaPreparation(item: QueueItemId, sequence: Long) {
        withTimeout(20_000L) {
            while (sequence == PlaybackRequestSequencer.current() && !shutdownStarted.get()) {
                val current = engine.session.snapshot.value
                if (current.queue.currentItem?.id != item || current.status != PlayerStatus.LOADING) return@withTimeout
                delay(20L)
            }
        }
    }

    private suspend fun prepareCurrentItem(ticket: SetMediaRequestFence.Ticket) {
        val item = engine.session.snapshot.value.queue.currentItem ?: return
        pendingDefaultRate = item.id
        clearPendingTrackRestore()
        var saved = MediaPlaybackPreferences()
        if (preferences.rememberTrackSelection) persistChoice {
            preferencesProvider?.mediaPlaybackPreferencesRepository?.find(item.media.id)?.let {
                saved = it
            }
        }
        val discovered = try {
            preferencesProvider?.discoverSidecarSubtitles(
                mediaUri = item.media.source.locator.toUri(),
                mediaTitle = item.media.metadata.title,
                preferredLanguage = preferences.options.preferredSubtitleLanguage,
            ).orEmpty()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            Log.w("ZivMedia3Player", "Sidecar subtitle discovery failed.", failure)
            emptyList()
        }
        val discoveredFonts = try {
            preferencesProvider?.discoverSiblingFonts(item.media.source.locator.toUri())
                .orEmpty()
                .map { it.uri to it.fileName }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            Log.w("ZivMedia3Player", "Sibling font discovery failed.", failure)
            emptyList()
        }
        if (setMediaRequestFence.isCurrent(ticket) && currentSiblingFonts != discoveredFonts) {
            currentSiblingFonts = discoveredFonts
            applyPlaybackConfiguration()
        }
        val autoSidecars = selectAutoSidecars(saved, discovered)
        val hasSavedPreferences = saved.audio != null || saved.subtitle != null || saved.subtitlesDisabled || saved.externalSubtitles.isNotEmpty()
        if (setMediaRequestFence.isCurrent(ticket) && (hasSavedPreferences || autoSidecars.isNotEmpty())) {
            pendingTrackRestore = PendingTrackRestore(item.id, saved, autoSidecars, ticket, trackIntentGeneration)
        }
        scheduleTrackRestore()
    }

    internal fun flushProgressBeforeDestroy(timeoutMs: Long = 300L) {
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(timeoutMs) {
                progressRecorder.closeAndFlush(engineEpoch, engine.session.snapshot.value)
            }
        }
    }

    internal fun shutdownAsync(): ListenableFuture<*> {
        // 服务会紧接着 release MediaSession；不能把解绑排在正在等待 I/O 的命令后。
        surfaceShutdownRequested = true
        videoOutput = null
        videoSurfaceRequestToken = 0L
        val surfaceFailure = runCatching {
            surfaceLease?.let(engine.surfacePort::detachSurfaceNow)
            surfaceLease = null
        }.exceptionOrNull()
        setMediaRequestFence.invalidate()
        subtitleRequestGeneration++
        ++trackIntentGeneration
        clearPendingTrackRestore()
        pendingImportedChoice = null
        releaseAudioFocus()
        return launchFuture(allowAfterShutdown = true) {
            try { shutdown() } catch (failure: Throwable) {
                surfaceFailure?.let(failure::addSuppressed)
                throw failure
            }
            surfaceFailure?.let { throw it }
        }
    }

    private suspend fun shutdown() {
        if (!shutdownStarted.compareAndSet(false, true)) {
            shutdownCompletion.await()
            return
        }
        configurationJob?.cancel()
        temporaryRateLease = null
        retiredTemporaryTokens.clear()

        // 先同步解绑，再等待历史记录落盘；视图无需为数据库 I/O 延长消费端寿命。
        var shutdownFailure: Throwable? = runCatching {
            surfaceLease?.let(engine.surfacePort::detachSurfaceNow)
        }.exceptionOrNull()
        surfaceLease = null
        val engineToClose = engine
        try {
            runCatching {
                withContext(NonCancellable) {
                    progressRecorder.closeAndFlush(
                        epoch = engineEpoch,
                        snapshot = engineToClose.session.snapshot.value,
                    )
                }
            }.exceptionOrNull()?.let { failure ->
                shutdownFailure?.addSuppressed(failure) ?: run { shutdownFailure = failure }
            }
            withContext(Dispatchers.IO) {
                try {
                    engineToClose.session.close()
                } catch (failure: Throwable) {
                    shutdownFailure?.addSuppressed(failure) ?: run { shutdownFailure = failure }
                }
            }
        } catch (failure: Throwable) {
            shutdownFailure?.addSuppressed(failure) ?: run { shutdownFailure = failure }
        } finally {
            snapshotCollector.cancel()
            eventCollector.cancel()
            captionCollector?.cancel()
            clearSubtitleSources()
            retainedMediaItems = emptyMap()
            videoOutput = null
            shutdownFailure?.let(shutdownCompletion::completeExceptionally)
                ?: shutdownCompletion.complete(Unit)
        }
        shutdownFailure?.let { throw it }
    }

    private fun startSnapshotCollector(observedEngine: PlaybackEngine, observedEpoch: Long): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            observedEngine.session.snapshot.collect { next ->
                if (engine === observedEngine && engineEpoch == observedEpoch) {
                    snapshot = next
                    val interruptedLease = temporaryRateLease
                    if (interruptedLease != null && (!next.playWhenReady || next.status == PlayerStatus.ENDED || next.error != null)) {
                        launchFuture {
                            val current = engine.session.snapshot.value
                            if (temporaryRateLease === interruptedLease && (!current.playWhenReady || current.status == PlayerStatus.ENDED || current.error != null)) restoreTemporaryRate()
                        }
                    }
                    if (next.status in setOf(PlayerStatus.IDLE, PlayerStatus.ENDED, PlayerStatus.ERROR, PlayerStatus.CLOSED)) {
                        releaseAudioFocus()
                    } else {
                        audioFocus.setNoisyEnabled(next.playWhenReady)
                        if (next.status == PlayerStatus.PLAYING) {
                            onPlaybackPublished()
                            next.queue.currentItem?.let { item ->
                                val occurrence = observedEpoch to item.id
                                if (lastMarkedOccurrence != occurrence) {
                                    lastMarkedOccurrence = occurrence
                                    val openedAt = io.github.joyelliot.zivplayer.core.media.EpochMilliseconds(System.currentTimeMillis())
                                    scope.launch {
                                        runCatching { preferencesProvider?.recentMediaRepository?.markOpened(item.media.id, openedAt) }
                                            .onFailure { Log.w("ZivMedia3Player", "Recently played media could not be updated.", it) }
                                    }
                                }
                            }
                        }
                    }
                    progressRecorder.observeSnapshot(observedEpoch, next)
                    scheduleTrackRestore()
                    scheduleImportedChoice()
                    invalidateState()
                }
            }
        }

    private fun startEventCollector(observedEngine: PlaybackEngine, observedEpoch: Long): Job =
        scope.launch(
            context = Dispatchers.Unconfined,
            start = CoroutineStart.UNDISPATCHED,
        ) {
            observedEngine.session.events.collect { event ->
                // DefaultPlayerSession emits from one serialized actor. Inline forwarding keeps
                // StateChanged + ItemTransition ordered ahead of command completion; the epoch
                // fence makes late events from a detached engine harmless.
                progressRecorder.observeEvent(observedEpoch, event)
            }
        }

    private fun startCaptionCollector(observedEngine: PlaybackEngine): Job? = observedEngine.captionPort?.let { port ->
        scope.launch { port.captions.collect { if (engine === observedEngine) invalidateState() } }
    }

    private suspend fun rebuildEngineIfRequired() {
        val authoritativeSnapshot = engine.session.snapshot.value
        if (authoritativeSnapshot.error?.recovery != ErrorRecovery.RESET) {
            return
        }
        snapshot = authoritativeSnapshot
        releaseAudioFocus()

        val previousEngine = engine
        val previousEpoch = engineEpoch
        progressRecorder.flushAndDetach(previousEpoch, authoritativeSnapshot)
        snapshotCollector.cancelAndJoin()
        eventCollector.cancelAndJoin()
        captionCollector?.cancelAndJoin()
        withContext(Dispatchers.IO) {
            previousEngine.session.close()
        }
        clearSubtitleSources()
        retainedMediaItems = emptyMap()
        surfaceLease = null

        val replacement = engineFactory()
        engine = replacement
        applyPlaybackConfiguration()
        engineEpoch = previousEpoch + 1L
        snapshot = replacement.session.snapshot.value
        progressRecorder.bind(engineEpoch, snapshot)
        snapshotCollector = startSnapshotCollector(replacement, engineEpoch)
        eventCollector = startEventCollector(replacement, engineEpoch)
        captionCollector = startCaptionCollector(replacement)
        val surface = videoOutput as? Surface
        if (surface?.isValid == true) {
            surfaceLease = replacement.surfacePort.attachSurface(surface)
        }
        invalidateState()
    }

    private fun requiresEngineReset(): Boolean =
        engine.session.snapshot.value.error?.recovery == ErrorRecovery.RESET

    private suspend fun applyPlaybackConfiguration() {
        val port = engine.configurationPort ?: return
        try {
            val paths = preferencesProvider?.resolvePlaybackResources(preferences.options) ?: PlaybackResourceLocations()
            configurationMessage = port.configure(
                preferences.options,
                PlaybackResourcePaths(paths.fontsDirectory, paths.shaderFiles, currentSiblingFonts),
            )
        } catch (failure: CancellationException) { throw failure
        } catch (failure: Exception) {
            configurationMessage = context.getString(R.string.playback_settings_apply_failed, failure.message.orEmpty())
            Log.w("ZivMedia3Player", "Playback settings were not applied.", failure)
        }
        onConfigurationStatus(configurationMessage)
    }

    internal fun readDiagnostics(): ListenableFuture<PlaybackDiagnostics> {
        val reply = SettableFuture.create<PlaybackDiagnostics>()
        val operation = launchFuture {
            val port = engine.configurationPort
            reply.set(if (port == null) PlaybackDiagnostics() else withContext(Dispatchers.IO) { port.readDiagnostics() })
        }
        operation.addListener({ runCatching { operation.get() }.exceptionOrNull()?.let { reply.setException(it) } },
            com.google.common.util.concurrent.MoreExecutors.directExecutor())
        return reply
    }

    internal fun addSubtitle(
        uri: Uri,
        expectedMediaId: String,
        expectedRequestSequence: Long,
        title: String?,
    ): ListenableFuture<*> {
        if (uri.scheme != CONTENT_SCHEME) return failedFuture("Choose a subtitle through the document picker.")
        val request = ++subtitleRequestGeneration
        val intent = ++trackIntentGeneration
        clearPendingTrackRestore()
        pendingImportedChoice = null
        val epoch = engineEpoch
        val itemId = snapshot.queue.currentItem?.id
        fun isCurrent(): Boolean = intent == trackIntentGeneration && request == subtitleRequestGeneration && epoch == engineEpoch &&
            itemId != null && engine.session.snapshot.value.queue.currentItem?.id == itemId &&
            activeMediaItem?.mediaId == expectedMediaId &&
            activeMediaItem?.mediaMetadata?.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) == expectedRequestSequence &&
            !setMediaRequestFence.hasPendingRequest()
        return launchFuture {
            check(isCurrent()) { "The selected media changed while choosing a subtitle." }
            clearPendingTrackRestore()
            pendingImportedChoice = null
            check(subtitleUris.size < 16) { "At most 16 external subtitles may be attached." }
            val managed = preferencesProvider?.takeIf { it.mediaPlaybackPreferencesRepository != null }
                ?.importSubtitleResource(uri)
            check(isCurrent()) { "The selected media changed while importing a subtitle." }
            val displayName = managed?.title ?: title?.takeIf(String::isNotBlank) ?: withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment ?: "External subtitle"
            }
            check(isCurrent()) { "The selected media changed while opening a subtitle." }
            val locator = (managed?.uri ?: uri).toString()
            dispatchOrThrow(PlayerCommand.AddSubtitle(SubtitleSource(locator, displayName)))
            subtitleUris += locator
            if (managed != null) persistChoice {
                preferencesProvider.mediaPlaybackPreferencesRepository?.saveSubtitle(MediaId(expectedMediaId),
                    SavedSubtitle(managed.id, displayName))
                if (intent == trackIntentGeneration) pendingImportedChoice = PendingImportedChoice(checkNotNull(itemId), displayName, intent)
                scheduleImportedChoice()
            }
        }
    }

    private fun clearSubtitleSources() {
        subtitleRequestGeneration++
        clearPendingTrackRestore()
        pendingImportedChoice = null
        subtitleUris.clear()
    }

    private suspend fun persistChoice(block: suspend () -> Unit): Boolean {
        try { block(); return true } catch (failure: CancellationException) { throw failure
        } catch (failure: Exception) {
            configurationMessage = context.getString(R.string.playback_choices_persist_failed, failure.message.orEmpty())
            onConfigurationStatus(configurationMessage)
            Log.w("ZivMedia3Player", "Playback choices could not be persisted/restored.", failure)
            return false
        }
    }

    private fun clearPendingTrackRestore() {
        pendingTrackRestore?.completion?.complete(Unit)
        pendingTrackRestore = null
    }

    private fun PendingTrackRestore.isCurrent(): Boolean = pendingTrackRestore === this &&
        intent == trackIntentGeneration && setMediaRequestFence.isCurrent(ticket) &&
        engine.session.snapshot.value.queue.currentItem?.id == itemId

    private suspend fun awaitInitialTrackRestore(pending: PendingTrackRestore) {
        val observedEngine = engine
        // Keep autoplay false during initial preparation. Native track discovery can lag
        // FILE_LOADED, so wait for the restore independently of the command mutex.
        if (!awaitPreparationOrRestoreCancellation(pending.completion) {
                observedEngine.session.snapshot.first {
                    it.queue.currentItem?.id != pending.itemId || it.status != PlayerStatus.LOADING
                }
            }) return
        if (!pending.isCurrent()) return
        if (observedEngine.session.snapshot.value.status !in setOf(
                PlayerStatus.READY, PlayerStatus.PLAYING, PlayerStatus.PAUSED, PlayerStatus.BUFFERING)) {
            clearPendingTrackRestore()
            return
        }
        scheduleTrackRestore()
        if (withTimeoutOrNull(2_000L) { pending.completion.await(); true } != true) {
            if (pendingTrackRestore === pending) {
                clearPendingTrackRestore()
                configurationMessage = context.getString(R.string.playback_saved_tracks_missing)
                onConfigurationStatus(configurationMessage)
            }
        }
    }

    private fun scheduleImportedChoice() {
        val pending = pendingImportedChoice ?: return
        val current = engine.session.snapshot.value
        if (current.queue.currentItem?.id != pending.itemId || pending.intent != trackIntentGeneration) { pendingImportedChoice = null; return }
        val selected = current.tracks.selected[TrackKind.SUBTITLE] ?: return
        val choice = current.tracks.available.savedSelection(selected)
            ?.takeIf { it.external && it.label == pending.title } ?: return
        pendingImportedChoice = null
        scope.launch {
            operationGate.withLock {
                val latest = engine.session.snapshot.value
                if (pending.intent == trackIntentGeneration && latest.queue.currentItem?.id == pending.itemId &&
                    latest.tracks.selected[TrackKind.SUBTITLE] == selected) persistChoice {
                    preferencesProvider?.mediaPlaybackPreferencesRepository?.saveTrack(
                        checkNotNull(current.queue.currentItem).media.id, choice, TrackKind.SUBTITLE)
                }
            }
        }
    }

    private fun scheduleTrackRestore() {
        val pending = pendingTrackRestore ?: return
        if (restoringTracks || shutdownStarted.get()) return
        if (!pending.isCurrent()) { clearPendingTrackRestore(); return }
        val current = engine.session.snapshot.value
        if (current.queue.currentItem?.id != pending.itemId || current.status !in setOf(
                PlayerStatus.READY, PlayerStatus.PLAYING, PlayerStatus.PAUSED, PlayerStatus.BUFFERING)) return
        // FILE_LOADED can precede native track discovery. Keep the pending choice
        // until the session can select tracks, including the subtitle-off command.
        if (PlayerCapability.SELECT_TRACK !in current.capabilities.available) return
        restoringTracks = true
        scope.launch {
            val beforeTracks = engine.session.snapshot.value.tracks
            try {
                val restored = persistChoice {
                    while (pending.externalIndex < pending.saved.externalSubtitles.size) {
                        if (!pending.isCurrent()) return@persistChoice
                        val saved = pending.saved.externalSubtitles[pending.externalIndex]
                        val resource = preferencesProvider?.findSubtitleResource(saved.resourceId)
                        if (resource == null) { pending.externalIndex++; continue }
                        if (!pending.isCurrent()) return@persistChoice
                        operationGate.withLock {
                            if (pending.isCurrent()) {
                                val locator = resource.uri.toString()
                                dispatchOrThrow(PlayerCommand.AddSubtitle(SubtitleSource(locator, saved.title)))
                                subtitleUris += locator
                                pending.addedExternalCount++
                                pending.externalIndex++
                            }
                        }
                        if (!pending.isCurrent()) return@persistChoice
                    }
                    while (pending.autoSidecarIndex < pending.autoSidecars.size && pending.isCurrent()) {
                        val sidecar = pending.autoSidecars[pending.autoSidecarIndex]
                        operationGate.withLock {
                            if (pending.isCurrent() && pending.autoSidecarIndex < pending.autoSidecars.size) {
                                val locator = sidecar.uri
                                try {
                                    dispatchOrThrow(PlayerCommand.AddSubtitle(SubtitleSource(locator, sidecar.title)))
                                    subtitleUris += locator
                                    pending.addedExternalCount++
                                } catch (failure: CancellationException) {
                                    throw failure
                                } catch (failure: Exception) {
                                    Log.w("ZivMedia3Player", "Auto sidecar subtitle could not be attached.", failure)
                                } finally {
                                    pending.autoSidecarIndex++
                                }
                            }
                        }
                        if (!pending.isCurrent()) return@persistChoice
                    }
                    operationGate.withLock {
                        if (!pending.isCurrent()) return@withLock
                        val latest = engine.session.snapshot.value
                        if (PlayerCapability.SELECT_TRACK !in latest.capabilities.available) return@withLock
                        val tracks = latest.tracks.available
                        if (!preferences.rememberTrackSelection) {
                            pending.audioRestored = true
                            pending.subtitleRestored = true
                        }
                        if (!pending.audioRestored && pending.isCurrent()) {
                            val matchedAudio = pending.saved.audio?.matchTrack(tracks)
                            if (matchedAudio != null) {
                                dispatchOrThrow(PlayerCommand.SelectTrack(TrackKind.AUDIO, matchedAudio))
                                pending.audioRestored = true
                            } else if (tracks.any { it.kind == TrackKind.AUDIO }) {
                                // Audio tracks have been discovered and the saved fingerprint does not match any of them.
                                pending.audioRestored = true
                                pending.missingTrackDetected = true
                            }
                        }
                        if (!pending.subtitleRestored && pending.isCurrent()) {
                            if (pending.saved.subtitlesDisabled) {
                                dispatchOrThrow(PlayerCommand.SelectTrack(TrackKind.SUBTITLE, null))
                                pending.subtitleRestored = true
                            } else {
                                val matchedSubtitle = pending.saved.subtitle?.matchTrack(tracks)
                                if (matchedSubtitle != null) {
                                    dispatchOrThrow(PlayerCommand.SelectTrack(TrackKind.SUBTITLE, matchedSubtitle))
                                    pending.subtitleRestored = true
                                } else {
                                    val expectedExternalsPresent = pending.externalIndex >= pending.saved.externalSubtitles.size &&
                                        pending.autoSidecarAdded &&
                                        tracks.count { it.kind == TrackKind.SUBTITLE && it.isExternal } >= pending.addedExternalCount
                                    if (tracks.isNotEmpty() && expectedExternalsPresent) {
                                        pending.subtitleRestored = true
                                        pending.missingTrackDetected = true
                                    }
                                }
                            }
                        }
                        if (pending.autoSidecarAdded && pending.audioRestored && pending.subtitleRestored && pendingTrackRestore === pending) {
                            val missing = pending.missingTrackDetected
                            clearPendingTrackRestore()
                            if (missing) {
                                configurationMessage = context.getString(R.string.playback_saved_tracks_missing)
                                onConfigurationStatus(configurationMessage)
                            }
                        }
                    }
                }
                if (!restored && pendingTrackRestore === pending) clearPendingTrackRestore()
            } finally {
                restoringTracks = false
                if (pendingTrackRestore !== pending || beforeTracks != engine.session.snapshot.value.tracks) scheduleTrackRestore()
            }
        }
    }

    private class PendingTrackRestore(
        val itemId: QueueItemId,
        val saved: MediaPlaybackPreferences,
        val autoSidecars: List<DiscoveredSubtitle>,
        val ticket: SetMediaRequestFence.Ticket,
        val intent: Long,
    ) {
        val completion = CompletableDeferred<Unit>()
        var externalIndex = 0
        var addedExternalCount = 0
        var autoSidecarIndex = 0
        val autoSidecarAdded: Boolean get() = autoSidecarIndex >= autoSidecars.size
        var audioRestored = saved.audio == null
        var subtitleRestored = saved.subtitle == null && !saved.subtitlesDisabled
        var missingTrackDetected = false
    }

    private data class PendingImportedChoice(val itemId: QueueItemId, val title: String, val intent: Long)

    private fun releaseAudioFocus() {
        audioFocusPolicy.cancelPlaybackIntent()
        audioFocus.abandon()
        cancelPendingForeground()
    }

    private fun onAudioFocusChanged(token: Long, change: PlaybackFocusChange) {
        val future = launchFuture {
            if (!audioFocus.isCurrent(token)) return@launchFuture
            playWhenReadyChangeReason = if (change == PlaybackFocusChange.NOISY) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
            } else {
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
            }
            when (audioFocusPolicy.onChange(change)) {
                PlaybackFocusAction.NONE -> Unit
                PlaybackFocusAction.PAUSE, PlaybackFocusAction.PAUSE_AND_ABANDON -> {
                    if (change == PlaybackFocusChange.LOSS || change == PlaybackFocusChange.NOISY) releaseAudioFocus()
                    if (PlayerCapability.PAUSE in engine.session.snapshot.value.capabilities.available) {
                        dispatchOrThrow(PlayerCommand.Pause)
                        progressRecorder.flushPause(engineEpoch, engine.session.snapshot.value)
                    }
                }
                PlaybackFocusAction.RESUME -> {
                    if (PlayerCapability.PLAY in engine.session.snapshot.value.capabilities.available) {
                        ensurePlaybackForeground()
                        dispatchOrThrow(PlayerCommand.Play)
                    } else {
                        releaseAudioFocus()
                    }
                }
            }
        }
        future.addListener({
            runCatching { future.get() }.onFailure {
                releaseAudioFocus()
                Log.w("ZivMedia3Player", "Audio interruption could not be applied.", it)
            }
        }, java.util.concurrent.Executor { applicationHandler.post(it) })
    }

    private fun resolveMediaItem(mediaItem: Media3MediaItem, sequence: Long): ResolvedMediaItem {
        val configuration = checkNotNull(mediaItem.localConfiguration) {
            "The media item has no URI."
        }
        val uri = configuration.uri
        val locator = uri.toString()
            val queueItemId = queueItemIdGenerator.next()
            val mediaId = mediaItem.mediaId.ifBlank { "session:${queueItemId.value}" }
            val extras = android.os.Bundle(mediaItem.mediaMetadata.extras ?: android.os.Bundle.EMPTY).apply {
                putString(PlaybackRequestMetadata.QUEUE_ITEM_EXTRA, queueItemId.value)
                putLong(PlaybackRequestMetadata.SEQUENCE_EXTRA, sequence)
                if (!containsKey(PlaybackRequestMetadata.TOKEN_EXTRA)) putString(PlaybackRequestMetadata.TOKEN_EXTRA, "service:$sequence")
            }
            val normalizedItem = mediaItem.buildUpon().setMediaId(mediaId)
                .setMediaMetadata(mediaItem.mediaMetadata.buildUpon().setExtras(extras).build()).build()
            return ResolvedMediaItem(
                queueItem = QueueItem(
                    id = queueItemId,
                    media = MediaItem(
                        id = MediaId(mediaId),
                        source = MediaSource(locator, configuration.mimeType),
                        metadata = MediaMetadata(
                            title = mediaItem.mediaMetadata.title?.toString(),
                            artist = mediaItem.mediaMetadata.artist?.toString(),
                            album = mediaItem.mediaMetadata.albumTitle?.toString(),
                            artworkLocator = mediaItem.mediaMetadata.artworkUri?.toString(),
                        ),
                    ),
                ),
                mediaItem = normalizedItem,
            )
    }

    private fun dispatch(command: PlayerCommand): ListenableFuture<*> = dispatchAll(command)

    private fun dispatchAll(vararg commands: PlayerCommand): ListenableFuture<*> = launchFuture {
        commands.forEach { dispatchOrThrow(it) }
    }

    private suspend fun dispatchOrThrow(command: PlayerCommand) {
        when (val result = engine.session.dispatch(command)) {
            is CommandResult.Accepted -> Unit
            is CommandResult.Rejected -> throw result.error.toPlaybackException()
            is CommandResult.Failed -> throw result.error.toPlaybackException()
        }
    }

    private fun enqueueQueueOperation(block: () -> ListenableFuture<*>): ListenableFuture<*> {
        val replacement = queueReplacementGeneration
        val result = SettableFuture.create<Void>()
        pendingQueueOperations++
        val job = scope.launch {
            try {
                configurationReady.await()
                queueOperationGate.withLock {
                    if (!shutdownStarted.get() && replacement == queueReplacementGeneration) {
                        val operation = block()
                        suspendCancellableCoroutine<Unit> { continuation ->
                            operation.addListener({
                                continuation.resumeWith(runCatching { operation.get(); Unit })
                            }, com.google.common.util.concurrent.MoreExecutors.directExecutor())
                        }
                    }
                }
                result.set(null)
            } catch (failure: Throwable) {
                result.setException(failure)
            } finally {
                pendingQueueOperations--
            }
        }
        job.invokeOnCompletion { failure ->
            if (!result.isDone) result.setException(failure ?: CancellationException("The queue operation was cancelled."))
        }
        return result
    }

    private fun launchFuture(
        allowAfterShutdown: Boolean = false,
        waitTimeoutMs: Long? = null,
        beforeOperation: suspend () -> Unit = {},
        block: suspend () -> Unit,
    ): ListenableFuture<*> {
        if (shutdownStarted.get() && !allowAfterShutdown) {
            return failedFuture("The playback service is shutting down.")
        }
        val future = SettableFuture.create<Void>()
        val job = scope.launch {
            var locked = false
            try {
                suspend fun awaitOperation() {
                    if (!allowAfterShutdown) configurationReady.await()
                    beforeOperation()
                    operationGate.lock()
                    locked = true
                }
                // Bound all request preparation waits, including configuration and the
                // operation mutex. Backend commands retain their core-owned deadlines.
                if (waitTimeoutMs == null) awaitOperation() else withTimeout(waitTimeoutMs) { awaitOperation() }
                if (shutdownStarted.get() && !allowAfterShutdown) {
                    throw PlaybackException("The playback service is shutting down.", null,
                        PlaybackException.ERROR_CODE_UNSPECIFIED)
                }
                block()
                future.set(null)
            } catch (failure: Throwable) {
                future.setException(failure)
            } finally {
                if (locked) operationGate.unlock()
            }
        }
        job.invokeOnCompletion { failure ->
            if (!future.isDone) {
                future.setException(
                    failure ?: CancellationException("The playback operation was cancelled."),
                )
            }
        }
        return future
    }

    private fun failedFuture(message: String): ListenableFuture<*> =
        Futures.immediateFailedFuture<Void>(
            PlaybackException(message, null, PlaybackException.ERROR_CODE_UNSPECIFIED),
        )

    private fun failedFuture(failure: Throwable): ListenableFuture<*> =
        Futures.immediateFailedFuture<Void>(failure)

    private data class ResolvedMediaItem(
        val queueItem: QueueItem,
        val mediaItem: Media3MediaItem,
    )

    private companion object {
        const val MAX_QUEUE_ITEMS = 500
        val PLAYBACK_AUDIO_ATTRIBUTES = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        const val PERCENT_DIVISOR = 100f
        const val PERMILLE_DIVISOR = 1_000f
        const val MIN_RATE_PERMILLE = 250
        const val MAX_RATE_PERMILLE = 4_000
        const val CONTENT_SCHEME = "content"

    }
}

internal fun PlaybackSnapshot.availableMedia3Commands(): Player.Commands {
    val builder = Player.Commands.Builder().addAllReadOnlyCommands()
    media3CommandPolicy().forEach(builder::add)
    return builder.build()
}

internal fun PlaybackSnapshot.media3CommandPolicy(): Set<Int> {
    val available = capabilities.available
    val resetRequired = error?.recovery == ErrorRecovery.RESET
    return buildSet {
        add(Player.COMMAND_RELEASE)

        if (status != PlayerStatus.CLOSED) {
            add(Player.COMMAND_SET_MEDIA_ITEM)
            add(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            add(Player.COMMAND_SET_VIDEO_SURFACE)
            if (!resetRequired) {
                add(Player.COMMAND_PREPARE)
            }
        }
        val requiredPlayPauseCapability = if (playWhenReady) {
            PlayerCapability.PAUSE
        } else {
            PlayerCapability.PLAY
        }
        if (requiredPlayPauseCapability in available) {
            add(Player.COMMAND_PLAY_PAUSE)
        }
        if (PlayerCapability.STOP in available) {
            add(Player.COMMAND_STOP)
        }
        if (PlayerCapability.SEEK in available) {
            add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            add(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
            add(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
        }
        if (PlayerCapability.SKIP_NEXT in available) {
            add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            add(Player.COMMAND_SEEK_TO_NEXT)
        }
        if (PlayerCapability.SKIP_PREVIOUS in available) {
            add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            add(Player.COMMAND_SEEK_TO_PREVIOUS)
        }
        if (PlayerCapability.SET_REPEAT in available) {
            add(Player.COMMAND_SET_REPEAT_MODE)
        }
        if (PlayerCapability.SET_SHUFFLE in available) {
            add(Player.COMMAND_SET_SHUFFLE_MODE)
        }
        if (PlayerCapability.SET_RATE in available) {
            add(Player.COMMAND_SET_SPEED_AND_PITCH)
        }
        if (
            PlayerCapability.SET_VOLUME in available &&
            PlayerCapability.SET_MUTED in available
        ) {
            add(Player.COMMAND_SET_VOLUME)
        }
        if (PlayerCapability.SELECT_TRACK in available) add(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
    }
}

private fun PlaybackSnapshot.toMedia3Playlist(
    retainedMediaItems: Map<QueueItemId, Media3MediaItem>,
): List<SimpleBasePlayer.MediaItemData> = queue.items.mapIndexed { index, item ->
    val isCurrent = index == queue.currentIndex
    val mediaItem = retainedMediaItems[item.id]
        ?: item.toMedia3MediaItem()
    SimpleBasePlayer.MediaItemData.Builder(item.id.value)
        .setMediaItem(mediaItem)
        .setMediaMetadata(mediaItem.mediaMetadata)
        .setIsSeekable(PlayerCapability.SEEK in capabilities.available)
        .setTracks(if (isCurrent) tracks.toMedia3Tracks(item.id.value) else Tracks.EMPTY)
        .setDurationUs(
            if (isCurrent) {
                timeline.duration?.value
                    ?.takeIf { it <= Long.MAX_VALUE / MILLIS_TO_MICROS }
                    ?.times(MILLIS_TO_MICROS)
                    ?: C.TIME_UNSET
            } else {
                C.TIME_UNSET
            },
        )
        .build()
}

private fun QueueItem.toMedia3MediaItem(): Media3MediaItem = Media3MediaItem.Builder()
    .setMediaId(media.id.value)
    .setUri(media.source.locator)
    .apply { media.source.mimeType?.let(::setMimeType) }
    .setMediaMetadata(media.metadata.toMedia3Metadata(id))
    .build()

private fun MediaMetadata.toMedia3Metadata(queueItemId: QueueItemId): Media3MediaMetadata = Media3MediaMetadata.Builder()
    .setExtras(android.os.Bundle().apply { putString(PlaybackRequestMetadata.QUEUE_ITEM_EXTRA, queueItemId.value) })
    .apply {
        title?.let(::setTitle)
        artist?.let(::setArtist)
        album?.let(::setAlbumTitle)
        artworkLocator?.let { setArtworkUri(it.toUri()) }
    }
    .build()

private fun RepeatMode.toMedia3RepeatMode(): Int = when (this) {
    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
}

private fun Int.toCoreRepeatMode(): RepeatMode = when (this) {
    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
    else -> RepeatMode.OFF
}

private fun PlayerError.toPlaybackException(): PlaybackException = PlaybackException(
    message,
    null,
    PlaybackException.ERROR_CODE_UNSPECIFIED,
)

internal class ShuffledPlaylistTimeline(
    private val delegate: androidx.media3.common.Timeline,
    private val order: List<Int>,
) : androidx.media3.common.Timeline() {
    override fun getWindowCount(): Int = delegate.windowCount
    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
        delegate.getWindow(windowIndex, window, defaultPositionProjectionUs)
    override fun getPeriodCount(): Int = delegate.periodCount
    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
        delegate.getPeriod(periodIndex, period, setIds)
    override fun getIndexOfPeriod(uid: Any): Int = delegate.getIndexOfPeriod(uid)
    override fun getUidOfPeriod(periodIndex: Int): Any = delegate.getUidOfPeriod(periodIndex)

    override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int =
        if (shuffleModeEnabled && order.isNotEmpty()) order.first() else delegate.getFirstWindowIndex(false)

    override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int =
        if (shuffleModeEnabled && order.isNotEmpty()) order.last() else delegate.getLastWindowIndex(false)

    override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
        if (!shuffleModeEnabled || order.size != windowCount) {
            return delegate.getNextWindowIndex(windowIndex, repeatMode, false)
        }
        if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
        val pos = order.indexOf(windowIndex)
        if (pos < 0) return C.INDEX_UNSET
        return if (pos + 1 < order.size) order[pos + 1]
        else if (repeatMode == Player.REPEAT_MODE_ALL && order.isNotEmpty()) order.first()
        else C.INDEX_UNSET
    }

    override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
        if (!shuffleModeEnabled || order.size != windowCount) {
            return delegate.getPreviousWindowIndex(windowIndex, repeatMode, false)
        }
        if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
        val pos = order.indexOf(windowIndex)
        if (pos < 0) return C.INDEX_UNSET
        return if (pos - 1 >= 0) order[pos - 1]
        else if (repeatMode == Player.REPEAT_MODE_ALL && order.isNotEmpty()) order.last()
        else C.INDEX_UNSET
    }
}

internal fun selectAutoSidecar(
    saved: MediaPlaybackPreferences,
    discovered: List<DiscoveredSubtitle>,
): DiscoveredSubtitle? {
    if (discovered.isEmpty()) return null
    if (saved.subtitlesDisabled) return null
    val savedSubtitle = saved.subtitle
    if (savedSubtitle == null) {
        return if (saved.externalSubtitles.isEmpty()) discovered.first() else null
    }
    if (!savedSubtitle.external) return null
    if (saved.externalSubtitles.any { it.title == savedSubtitle.label }) return null
    return discovered.firstOrNull { it.title == savedSubtitle.label }
}

/**
 * Returns sibling sidecar subtitles to mount so users can switch among all matching tracks.
 * The primary auto-selected track (when applicable) is placed last so AddSubtitle selects it naturally.
 */
internal fun selectAutoSidecars(
    saved: MediaPlaybackPreferences,
    discovered: List<DiscoveredSubtitle>,
    maxCount: Int = 6,
): List<DiscoveredSubtitle> {
    if (discovered.isEmpty() || maxCount <= 0) return emptyList()
    val savedTitles = saved.externalSubtitles.mapTo(HashSet()) { it.title.lowercase() }
    val available = discovered
        .distinctBy { it.uri }
        .filter { it.title.lowercase() !in savedTitles }
        .take(maxCount)
    if (available.isEmpty()) return emptyList()
    val primary = selectAutoSidecar(saved, available)
    return if (primary == null) {
        if (saved.subtitlesDisabled || saved.subtitle != null) available else emptyList()
    } else {
        available.filterNot { it.uri == primary.uri } + primary
    }
}
