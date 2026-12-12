// SPDX-License-Identifier: GPL-3.0-or-later

@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package io.github.joyelliot.zivplayer

import android.app.Application
import android.content.ComponentName
import android.os.Looper
import android.os.Bundle
import android.os.SystemClock
import android.net.Uri
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.joyelliot.zivplayer.feature.player.PlayerConnectionStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerRepeatMode
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.PlayerQueueUiItem
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackKind
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackUiItem
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestMetadata
import io.github.joyelliot.zivplayer.platform.playback.forPlaybackQueueItem
import io.github.joyelliot.zivplayer.platform.playback.SubtitleRequestContract
import io.github.joyelliot.zivplayer.platform.playback.PlaybackService
import io.github.joyelliot.zivplayer.platform.playback.PlaybackDiagnosticsContract
import io.github.joyelliot.zivplayer.platform.playback.TemporarySpeedContract
import io.github.joyelliot.zivplayer.platform.playback.ScrubSeekContract
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Owns the application-scoped MediaController across Activity recreation.
 *
 * A disconnected controller is terminal in Media3. Each reconnect therefore creates a fresh
 * controller and uses a generation fence so late futures and callbacks cannot replace it.
 */
class PlaybackControllerViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val applicationContext = application.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(applicationContext)
    private val sessionToken = SessionToken(
        applicationContext,
        ComponentName(applicationContext, PlaybackService::class.java),
    )

    private val mutableController = mutableStateOf<MediaController?>(null)
    val controller: State<MediaController?> = mutableController

    private val mutablePlayerState = mutableStateOf(PlayerUiState())
    val playerState: State<PlayerUiState> = mutablePlayerState

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var connectionGeneration = 0L
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0
    private var positionTickerJob: Job? = null
    private val scrubQueue = ConflatedSeekQueue<SpeedPlaybackIdentity>()
    private var scrubWakeup: Job? = null
    private var lastScrubTarget: ScrubTarget<SpeedPlaybackIdentity>? = null
    private var cleared = false
    private val temporarySpeed = TemporaryPlaybackSpeed()
    private var lastCompletedMediaId: String? = null
    private var subtitleTarget: Pair<String, Long>? = null
    private var subtitleMessage: String? = null
    private var subtitleMessageMediaId: String? = null
    private var subtitleMessageSequence: Long? = null
    private var subtitleOperationGeneration = 0L
    val diagnostics = mutableStateOf<PlaybackDiagnostics?>(null)
    val diagnosticsMessage = mutableStateOf<String?>(null)
    val configurationMessage = mutableStateOf<String?>(null)
    var diagnosticsSampledAtEpochMs: Long? = null
        private set
    private var diagnosticsJob: Job? = null
    private var diagnosticsGeneration = 0L
    private var diagnosticsRequest: ListenableFuture<SessionResult>? = null
    private var diagnosticsController: MediaController? = null
    private val systemVolume: SystemMediaVolume = SystemMediaVolume(applicationContext, applyGain = { gain ->
        mutableController.value?.takeIf { it.isConnected && it.isCommandAvailable(Player.COMMAND_SET_VOLUME) }
            ?.let { it.volume = gain }
    }, onChanged = {
        mutablePlayerState.value = mutablePlayerState.value.copy(volume = systemVolumeLevel(),
            canSetVolume = systemVolumeAvailable())
    })
    private fun systemVolumeLevel(): Float = systemVolume.level
    private fun systemVolumeAvailable(): Boolean = systemVolume.canAdjust && mutableController.value?.let {
        it.isConnected && it.isCommandAvailable(Player.COMMAND_SET_VOLUME)
    } == true
    fun setVolumeUiActive(active: Boolean) = systemVolume.setActive(active)
    fun refreshSystemVolume(hardwareKey: Boolean = false) = systemVolume.refresh(hardwareKey = hardwareKey)

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // Position/buffering events are frequent while scrubbing. Only rebuild lists
            // when their source changes, not for every intermediate decoded frame.
            refreshState(player,
                rebuildQueue = events.containsAny(Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_AVAILABLE_COMMANDS_CHANGED),
                rebuildTracks = events.containsAny(Player.EVENT_TRACKS_CHANGED,
                    Player.EVENT_TRACK_SELECTION_PARAMETERS_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_AVAILABLE_COMMANDS_CHANGED))
        }
    }

    init {
        connect(reconnecting = false)
    }

    fun togglePlayPause() = withControllerCommand(Player.COMMAND_PLAY_PAUSE) { active ->
        cancelTemporarySpeed()
        if (active.playbackState == Player.STATE_ENDED &&
            active.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        ) {
            active.seekTo(0L)
        }
        if (active.isPlaying || active.playWhenReady) {
            active.pause()
        } else {
            active.play()
        }
    }

    fun stop() { cancelTemporarySpeed(); withControllerCommand(Player.COMMAND_STOP, MediaController::stop) }
    fun pause() { cancelTemporarySpeed(); withControllerCommand(Player.COMMAND_PLAY_PAUSE, MediaController::pause) }

    fun setDiagnosticsVisible(visible: Boolean) {
        if (visible && diagnosticsJob?.isActive == true) return
        ++diagnosticsGeneration
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        diagnosticsRequest?.cancel(false)
        diagnosticsRequest = null
        diagnosticsController = null
        diagnosticsMessage.value = null
        diagnosticsSampledAtEpochMs = null
        if (!visible) { diagnostics.value = null; return }
        val generation = diagnosticsGeneration
        diagnosticsJob = viewModelScope.launch {
            while (isActive) {
                val active = mutableController.value
                val command = SessionCommand(PlaybackDiagnosticsContract.ACTION_READ, Bundle.EMPTY)
                if (active != null && active.isConnected && active.isSessionCommandAvailable(command) &&
                    (diagnosticsRequest?.isDone != false || diagnosticsController !== active)) {
                    val connection = connectionGeneration
                    diagnosticsController = active
                    val request = active.sendCustomCommand(command, Bundle.EMPTY)
                    diagnosticsRequest = request
                    request.addListener({
                        if (cleared || generation != diagnosticsGeneration || connection != connectionGeneration ||
                            mutableController.value !== active || diagnosticsRequest !== request) return@addListener
                        val result = runCatching { request.get() }.getOrNull()
                        if (result?.resultCode == SessionResult.RESULT_SUCCESS) {
                            diagnostics.value = PlaybackDiagnosticsContract.decode(result.extras)
                            diagnosticsSampledAtEpochMs = System.currentTimeMillis()
                            diagnosticsMessage.value = null
                            configurationMessage.value = result.extras.getString(PlaybackDiagnosticsContract.SETTINGS_MESSAGE)
                        } else diagnosticsMessage.value = applicationContext.getString(R.string.diagnostics_read_failed)
                    }, mainExecutor)
                }
                delay(1_000)
            }
        }
    }

    fun seekTo(positionMs: Long) { lastScrubTarget = null; requestSeek(positionMs, exact = true) }

    fun previewSeekTo(positionMs: Long) { requestSeek(positionMs, exact = false) }

    fun finishSeekPreview() {
        val target = lastScrubTarget ?: return
        lastScrubTarget = null
        if (mutableController.value?.let(::speedIdentity) == target.identity) requestSeek(target.positionMs, exact = true)
    }

    private fun requestSeek(positionMs: Long, exact: Boolean) {
        val active = mutableController.value ?: return
        if (!active.isConnected || !active.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) return
        val identity = speedIdentity(active) ?: return
        val command = SessionCommand(ScrubSeekContract.ACTION, Bundle.EMPTY)
        if (!active.isSessionCommandAvailable(command)) {
            if (exact) active.seekTo(positionMs.coerceAtLeast(0L))
            return
        }
        val target = ScrubTarget(identity, positionMs.coerceAtLeast(0L), exact)
        if (!exact) lastScrubTarget = target
        scrubQueue.offer(target)
        scheduleScrubSeek()
    }

    private fun scheduleScrubSeek() {
        scrubWakeup?.cancel()
        val wait = scrubQueue.delayUntilReady(SystemClock.uptimeMillis()) ?: return
        scrubWakeup = viewModelScope.launch {
            if (wait > 0) delay(wait)
            val target = scrubQueue.take(SystemClock.uptimeMillis()) ?: return@launch
            val active = mutableController.value
            if (active == null || speedIdentity(active) != target.identity) {
                scrubQueue.complete()
                return@launch
            }
            val operation = active.sendCustomCommand(SessionCommand(ScrubSeekContract.ACTION, Bundle.EMPTY), Bundle().apply {
                putString(ScrubSeekContract.MEDIA_ID, target.identity.mediaId)
                putLong(ScrubSeekContract.SEQUENCE, target.identity.sequence)
                putInt(ScrubSeekContract.INDEX, target.identity.index)
                putLong(ScrubSeekContract.POSITION, target.positionMs)
                putBoolean(ScrubSeekContract.EXACT, target.exact)
            })
            operation.addListener({
                // A disconnected controller's late reply cannot complete a new connection's RPC.
                if (mutableController.value !== active || connectionGeneration != target.identity.connection) return@addListener
                val result = runCatching { operation.get() }.getOrNull()
                if (result?.resultCode != SessionResult.RESULT_SUCCESS)
                    android.util.Log.w("ZivSeek", "Scrub request was not accepted: ${result?.resultCode}")
                scrubQueue.complete()
                if (!cleared) scheduleScrubSeek()
            }, mainExecutor)
        }
    }

    fun setPlaybackSpeed(speed: Float) =
        withControllerCommand(Player.COMMAND_SET_SPEED_AND_PITCH) { active ->
            if (speed.isFinite()) {
                temporarySpeed.invalidate()
                active.setPlaybackSpeed(speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED))
            }
        }

    fun beginTemporarySpeed(): Long? {
        val active = mutableController.value ?: return null
        if (!active.isConnected || !active.isPlaying || !active.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) return null
        cancelTemporarySpeed()
        return temporarySpeed.begin(speedIdentity(active) ?: return null, active.playbackParameters.speed)
    }

    fun updateTemporarySpeed(token: Long, speed: Float) {
        val active = mutableController.value ?: return
        if (speed.isFinite() && temporarySpeed.owns(token, speedIdentity(active)) && active.playWhenReady &&
            active.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
            sendTemporarySpeed(active, token, speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED))
        }
    }

    fun endTemporarySpeed(token: Long) {
        val active = mutableController.value
        if (temporarySpeed.activeToken != token) return
        temporarySpeed.finish(token, active?.let(::speedIdentity))
        if (active != null) sendTemporarySpeed(active, token, null)
    }

    private fun sendTemporarySpeed(active: MediaController, token: Long, speed: Float?) {
        val command = SessionCommand(TemporarySpeedContract.ACTION, Bundle.EMPTY)
        if (!active.isConnected || !active.isSessionCommandAvailable(command)) return
        val identity = speedIdentity(active)
        active.sendCustomCommand(command, Bundle().apply {
            putLong(TemporarySpeedContract.TOKEN, token)
            if (speed != null) putFloat(TemporarySpeedContract.RATE, speed)
            putString(TemporarySpeedContract.MEDIA_ID, identity?.mediaId)
            putLong(TemporarySpeedContract.SEQUENCE, identity?.sequence ?: 0L)
            putInt(TemporarySpeedContract.INDEX, identity?.index ?: -1)
        })
    }

    fun cancelTemporarySpeed() { temporarySpeed.activeToken?.let(::endTemporarySpeed) }

    private fun speedIdentity(player: Player): SpeedPlaybackIdentity? {
        if (player !== mutableController.value || mutableController.value?.isConnected != true) return null
        val item = player.currentMediaItem ?: return null
        val sequence = item.mediaMetadata.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) ?: 0L
        return SpeedPlaybackIdentity(connectionGeneration, item.mediaId, sequence, player.currentMediaItemIndex)
    }

    fun setVolume(volume: Float) = withControllerCommand(Player.COMMAND_SET_VOLUME) { active ->
        systemVolume.changeLevel(volume)
    }

    fun setRepeatMode(mode: PlayerRepeatMode) =
        withControllerCommand(Player.COMMAND_SET_REPEAT_MODE) { active ->
            active.repeatMode = when (mode) {
                PlayerRepeatMode.OFF -> Player.REPEAT_MODE_OFF
                PlayerRepeatMode.ONE -> Player.REPEAT_MODE_ONE
                PlayerRepeatMode.ALL -> Player.REPEAT_MODE_ALL
            }
        }

    fun setShuffleEnabled(enabled: Boolean) =
        withControllerCommand(Player.COMMAND_SET_SHUFFLE_MODE) { active ->
            active.shuffleModeEnabled = enabled
        }

    fun selectQueueItem(index: Int) = withControllerCommand(Player.COMMAND_SEEK_TO_MEDIA_ITEM) { active ->
        if (index in 0 until active.mediaItemCount) {
            cancelTemporarySpeed()
            active.seekTo(index, 0L)
            active.play()
        }
    }

    fun previous() = withControllerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) { active ->
        cancelTemporarySpeed(); active.seekToPreviousMediaItem()
    }

    fun next() = withControllerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) { active ->
        cancelTemporarySpeed(); active.seekToNextMediaItem()
    }

    fun retryCurrent() = withControllerCommand(Player.COMMAND_SET_MEDIA_ITEM) { active ->
        val count = active.mediaItemCount
        val index = active.currentMediaItemIndex
        if (count <= 0 || index !in 0 until count) return@withControllerCommand
        cancelTemporarySpeed()
        val items = (0 until count).map(active::getMediaItemAt)
        val position = active.currentPosition.coerceAtLeast(0L)
        active.setMediaItems(items, index, position)
        active.prepare()
        active.play()
    }

    fun selectTrack(kind: PlayerTrackKind, trackId: String?) =
        withControllerCommand(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS) { active ->
            if (trackId == null && kind != PlayerTrackKind.SUBTITLE) return@withControllerCommand
            val type = if (kind == PlayerTrackKind.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
            val builder = active.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
                .setTrackTypeDisabled(type, trackId == null)
            if (trackId != null) {
                val (group, trackIndex) = resolveTrackSelection(active.currentTracks.groups, type, trackId)
                    ?: return@withControllerCommand
                builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            }
            active.trackSelectionParameters = builder.build()
        }

    fun beginSubtitleSelection(): Boolean {
        val active = mutableController.value ?: return false
        val item = active.currentMediaItem ?: return false
        val sequence = item.mediaMetadata.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) ?: return false
        if (!playerState.value.canAddSubtitle || sequence <= 0) return false
        subtitleTarget = item.mediaId to sequence
        return true
    }

    fun onSubtitleSelected(uri: Uri?) {
        val target = subtitleTarget
        subtitleTarget = null
        if (uri == null || target == null) return
        val active = mutableController.value ?: return
        val generation = connectionGeneration
        val operation = ++subtitleOperationGeneration
        val command = SessionCommand(SubtitleRequestContract.ACTION_ADD, Bundle.EMPTY)
        if (!active.isConnected || !active.isSessionCommandAvailable(command)) return
        subtitleMessage = applicationContext.getString(R.string.subtitle_loading)
        subtitleMessageMediaId = target.first
        subtitleMessageSequence = target.second
        refreshState(active)
        val future = active.sendCustomCommand(command, Bundle().apply {
            putString(SubtitleRequestContract.URI, uri.toString())
            putString(SubtitleRequestContract.MEDIA_ID, target.first)
            putLong(SubtitleRequestContract.REQUEST_SEQUENCE, target.second)
        })
        future.addListener({
            if (cleared || operation != subtitleOperationGeneration || generation != connectionGeneration || mutableController.value !== active ||
                active.currentMediaItem?.mediaId != target.first ||
                active.currentMediaItem?.mediaMetadata?.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) != target.second) return@addListener
            val result = runCatching { future.get() }.getOrNull()
            subtitleMessage = if (result?.resultCode == SessionResult.RESULT_SUCCESS) {
                applicationContext.getString(R.string.subtitle_added)
            } else {
                result?.extras?.getString(SubtitleRequestContract.ERROR_MESSAGE)
                    ?: applicationContext.getString(R.string.subtitle_failed)
            }
            refreshState(active)
        }, mainExecutor)
    }

    /** Covers the short interval before the service's completed checkpoint reaches Room. */
    fun hasObservedCompletion(mediaId: String): Boolean = lastCompletedMediaId == mediaId

    private fun connect(reconnecting: Boolean) {
        if (cleared) return
        reconnectJob?.cancel()
        reconnectJob = null
        val generation = ++connectionGeneration
        mutablePlayerState.value = unavailableState(
            if (reconnecting) {
                PlayerConnectionStatus.RECONNECTING
            } else {
                PlayerConnectionStatus.CONNECTING
            },
        )

        val connectionListener = object : MediaController.Listener {
            override fun onCustomCommand(controller: MediaController, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (!cleared && generation == connectionGeneration && command.customAction == PlaybackDiagnosticsContract.ACTION_SETTINGS_STATUS) {
                    configurationMessage.value = args.getString(PlaybackDiagnosticsContract.SETTINGS_MESSAGE)
                    return com.google.common.util.concurrent.Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(controller, command, args)
            }
            override fun onDisconnected(controller: MediaController) {
                handleDisconnected(controller, generation)
            }
        }
        val future = MediaController.Builder(applicationContext, sessionToken)
            .setApplicationLooper(Looper.getMainLooper())
            .setListener(connectionListener)
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                if (cleared || generation != connectionGeneration || controllerFuture !== future) {
                    MediaController.releaseFuture(future)
                    return@addListener
                }
                runCatching(future::get)
                    .onSuccess { connectedController ->
                        if (!connectedController.isConnected) {
                            releaseControllerFuture()
                            scheduleReconnect(generation)
                            return@onSuccess
                        }
                        mutableController.value = connectedController
                        systemVolume.applyCurrentGain()
                        reconnectAttempt = 0
                        connectedController.addListener(playerListener)
                        refreshState(connectedController)
                        startPositionTicker(connectedController, generation)
                    }
                    .onFailure {
                        releaseControllerFuture()
                        scheduleReconnect(generation)
                    }
            },
            mainExecutor,
        )
    }

    private fun scheduleReconnect(expectedGeneration: Long) {
        if (cleared || expectedGeneration != connectionGeneration) return
        mutablePlayerState.value = unavailableState(PlayerConnectionStatus.RECONNECTING)
        val reconnectDelayMs = (
            RECONNECT_BASE_DELAY_MS *
                (1L shl reconnectAttempt.coerceAtMost(MAX_RECONNECT_BACKOFF_SHIFT))
            ).coerceAtMost(RECONNECT_MAX_DELAY_MS)
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(MAX_RECONNECT_BACKOFF_SHIFT)
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            delay(reconnectDelayMs)
            if (!cleared && expectedGeneration == connectionGeneration) {
                connect(reconnecting = true)
            }
        }
    }

    private fun startPositionTicker(
        connectedController: MediaController,
        generation: Long,
    ) {
        positionTickerJob?.cancel()
        positionTickerJob = viewModelScope.launch {
            while (isActive && !cleared && generation == connectionGeneration &&
                mutableController.value === connectedController
            ) {
                if (!connectedController.isConnected) {
                    handleDisconnected(connectedController, generation)
                    break
                }
                // Position sampling must not rebuild every queue item and track on each tick.
                val current = mutablePlayerState.value
                val position = connectedController.currentPosition.coerceAtLeast(0L)
                mutablePlayerState.value = current.copy(
                    positionMs = current.durationMs?.let { position.coerceAtMost(it) } ?: position,
                    bufferedPositionMs = connectedController.bufferedPosition.knownTime(),
                )
                delay(POSITION_REFRESH_INTERVAL_MS)
            }
        }
    }

    private fun handleDisconnected(
        disconnectedController: MediaController,
        generation: Long,
    ) {
        if (cleared || generation != connectionGeneration ||
            mutableController.value !== disconnectedController
        ) {
            return
        }
        detachConnectedController(disconnectedController)
        temporarySpeed.invalidate()
        releaseControllerFuture()
        scheduleReconnect(generation)
    }

    private fun refreshState(player: Player, rebuildQueue: Boolean = true, rebuildTracks: Boolean = true) {
        if (cleared || mutableController.value !== player) return
        temporarySpeed.activeToken?.let { token ->
            if (!temporarySpeed.owns(token, speedIdentity(player))) temporarySpeed.invalidate()
            else if (!player.playWhenReady || player.playbackState == Player.STATE_ENDED || player.playerError != null) endTemporarySpeed(token)
        }
        val currentItem = player.currentMediaItem
        val duration = player.duration.knownTime()
        val position = player.currentPosition.coerceAtLeast(0L)
        val bufferedPosition = player.bufferedPosition.knownTime()
        val metadata = player.mediaMetadata
        val error = player.playerError
        val playbackStatus = when {
            error != null -> PlayerPlaybackStatus.ERROR
            currentItem == null -> PlayerPlaybackStatus.EMPTY
            player.playbackState == Player.STATE_BUFFERING && duration == null && position == 0L ->
                PlayerPlaybackStatus.LOADING

            player.playbackState == Player.STATE_BUFFERING -> PlayerPlaybackStatus.BUFFERING
            player.playbackState == Player.STATE_READY && player.isPlaying ->
                PlayerPlaybackStatus.PLAYING

            player.playbackState == Player.STATE_READY -> PlayerPlaybackStatus.PAUSED
            player.playbackState == Player.STATE_ENDED -> PlayerPlaybackStatus.ENDED
            player.playbackState == Player.STATE_IDLE -> PlayerPlaybackStatus.STOPPED
            else -> PlayerPlaybackStatus.PAUSED
        }
        val currentMediaId = currentItem?.mediaId
        val queueItemId = currentItem?.mediaMetadata?.extras?.getString(PlaybackRequestMetadata.QUEUE_ITEM_EXTRA)
        val currentTracks = player.currentTracks.forPlaybackQueueItem(queueItemId)
        val identity = if (queueItemId != null) speedIdentity(player)?.toString() else null
        if (currentMediaId != subtitleMessageMediaId ||
            currentItem?.mediaMetadata?.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) != subtitleMessageSequence) {
            subtitleMessage = null
        }
        if (playbackStatus == PlayerPlaybackStatus.ENDED && currentMediaId != null) {
            lastCompletedMediaId = currentMediaId
        } else if (currentMediaId == lastCompletedMediaId) {
            lastCompletedMediaId = null
        }
        mutablePlayerState.value = PlayerUiState(
            connectionStatus = PlayerConnectionStatus.CONNECTED,
            playbackStatus = playbackStatus,
            mediaId = currentMediaId,
            sourceUri = (currentItem?.localConfiguration?.uri ?: currentItem?.requestMetadata?.mediaUri)?.toString(),
            playbackIdentity = identity,
            playbackRequestSequence = currentItem?.mediaMetadata?.extras?.getLong(PlaybackRequestMetadata.SEQUENCE_EXTRA) ?: 0L,
            queueIndex = player.currentMediaItemIndex,
            queue = if (!rebuildQueue) mutablePlayerState.value.queue else (0 until player.mediaItemCount).map { index ->
                val item = player.getMediaItemAt(index)
                PlayerQueueUiItem(index, item.mediaMetadata.title.cleanText() ?: item.mediaId,
                    index == player.currentMediaItemIndex)
            },
            canPrevious = player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM),
            canNext = player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM),
            canSelectQueueItem = player.isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM),
            title = metadata.title.cleanText(),
            supportingText = listOfNotNull(
                metadata.artist.cleanText(),
                metadata.albumTitle.cleanText(),
            ).distinct().joinToString(METADATA_SEPARATOR).ifBlank { null },
            positionMs = duration?.let { position.coerceIn(0L, it) } ?: position,
            durationMs = duration,
            bufferedPositionMs = bufferedPosition,
            playWhenReady = player.playWhenReady,
            playbackSpeed = player.playbackParameters.speed.finiteOrDefault(1f)
                .coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED),
            volume = systemVolume.level,
            repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> PlayerRepeatMode.ONE
                Player.REPEAT_MODE_ALL -> PlayerRepeatMode.ALL
                else -> PlayerRepeatMode.OFF
            },
            shuffleEnabled = player.shuffleModeEnabled,
            canPlayPause = currentItem != null &&
                player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE),
            canStop = currentItem != null && player.isCommandAvailable(Player.COMMAND_STOP),
            canSeek = currentItem != null && duration != null &&
                player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
            canSetSpeed = currentItem != null &&
                player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH),
            canSetVolume = systemVolume.canAdjust && player.isCommandAvailable(Player.COMMAND_SET_VOLUME),
            canSetRepeat = currentItem != null &&
                player.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE),
            canSetShuffle = currentItem != null &&
                player.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE),
            canRenderVideo = player.isCommandAvailable(Player.COMMAND_SET_VIDEO_SURFACE),
            hasVideo = currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 },
            videoAspectRatio = currentTracks.videoDisplayAspectRatio(),
            orientationAspectRatio = currentTracks.knownVideoDisplayAspectRatio(),
            tracks = if (currentTracks.groups.isEmpty()) emptyList()
            else if (!rebuildTracks && identity == mutablePlayerState.value.playbackIdentity) mutablePlayerState.value.tracks
            else buildPlayerTrackUiItems(currentTracks.groups),
            canSelectTracks = player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS),
            canAddSubtitle = currentItem != null && player.playbackState == Player.STATE_READY &&
                player.isSessionCommandAvailable(SessionCommand(SubtitleRequestContract.ACTION_ADD, Bundle.EMPTY)),
            subtitleMessage = subtitleMessage,
            errorMessage = error?.message?.takeUnless(String::isBlank),
        )
    }

    private inline fun withControllerCommand(
        command: Int,
        action: (MediaController) -> Unit,
    ) {
        val active = mutableController.value ?: return
        if (!active.isConnected || !active.isCommandAvailable(command)) return
        action(active)
        refreshState(active, rebuildQueue = false, rebuildTracks = false)
    }

    private fun unavailableState(connectionStatus: PlayerConnectionStatus): PlayerUiState =
        mutablePlayerState.value.copy(
            connectionStatus = connectionStatus,
            canPlayPause = false,
            canStop = false,
            canSeek = false,
            canSetSpeed = false,
            canSetVolume = false,
            canSetRepeat = false,
            canRenderVideo = false,
            canSelectTracks = false,
            canAddSubtitle = false,
            canPrevious = false,
            canNext = false,
            canSelectQueueItem = false,
        )

    private fun detachConnectedController(controller: MediaController) {
        scrubWakeup?.cancel()
        scrubQueue.reset()
        lastScrubTarget = null
        positionTickerJob?.cancel()
        positionTickerJob = null
        controller.removeListener(playerListener)
        if (mutableController.value === controller) {
            mutableController.value = null
        }
    }

    private fun releaseControllerFuture() {
        val future = controllerFuture ?: return
        controllerFuture = null
        MediaController.releaseFuture(future)
    }

    override fun onCleared() {
        systemVolume.close()
        scrubWakeup?.cancel()
        scrubQueue.clearPending()
        cancelTemporarySpeed()
        cleared = true
        diagnosticsJob?.cancel()
        diagnosticsRequest?.cancel(false)
        ++connectionGeneration
        reconnectJob?.cancel()
        reconnectJob = null
        mutableController.value?.let(::detachConnectedController)
        releaseControllerFuture()
    }
}

private fun Long.knownTime(): Long? = takeIf { it != C.TIME_UNSET && it >= 0L }

private fun CharSequence?.cleanText(): String? = this?.toString()?.takeUnless(String::isBlank)

private fun Float.finiteOrDefault(default: Float): Float = if (isFinite()) this else default

internal data class TrackEntryDescriptor(
    val groupId: String,
    val index: Int,
    val groupLength: Int,
    val kind: PlayerTrackKind,
    val label: String?,
    val language: String?,
    val codecs: String?,
    val formatId: String?,
    val selected: Boolean,
)

internal fun encodeTrackSelectionId(groupId: String, index: Int, groupLength: Int): String =
    if (groupLength == 1) groupId else "$groupId$TRACK_INDEX_SEPARATOR$index"

internal fun decodeTrackSelectionId(trackId: String): Pair<String, Int>? {
    val separator = trackId.lastIndexOf(TRACK_INDEX_SEPARATOR)
    if (separator <= 0 || separator == trackId.lastIndex) return null
    val groupId = trackId.substring(0, separator)
    val trackIndex = trackId.substring(separator + 1).toIntOrNull() ?: return null
    return if (trackIndex >= 0) groupId to trackIndex else null
}

internal fun buildPlayerTrackUiItemsFromDescriptors(entries: List<TrackEntryDescriptor>): List<PlayerTrackUiItem> =
    entries.map { entry ->
        PlayerTrackUiItem(
            id = encodeTrackSelectionId(entry.groupId, entry.index, entry.groupLength),
            kind = entry.kind,
            label = listOfNotNull(entry.label, entry.language, entry.codecs)
                .filter(String::isNotBlank).distinct().joinToString(METADATA_SEPARATOR)
                .ifBlank { entry.formatId ?: "Track" },
            selected = entry.selected,
        )
    }

internal fun buildPlayerTrackUiItems(groups: List<androidx.media3.common.Tracks.Group>): List<PlayerTrackUiItem> =
    buildPlayerTrackUiItemsFromDescriptors(
        groups.flatMap { group ->
            val kind = when (group.type) {
                C.TRACK_TYPE_AUDIO -> PlayerTrackKind.AUDIO
                C.TRACK_TYPE_TEXT -> PlayerTrackKind.SUBTITLE
                else -> return@flatMap emptyList()
            }
            (0 until group.length).map { index ->
                val format = group.getTrackFormat(index)
                TrackEntryDescriptor(
                    groupId = group.mediaTrackGroup.id,
                    index = index,
                    groupLength = group.length,
                    kind = kind,
                    label = format.label,
                    language = format.language,
                    codecs = format.codecs,
                    formatId = format.id,
                    selected = group.isTrackSelected(index),
                )
            }
        },
    )

internal fun resolveTrackSelection(
    groups: List<androidx.media3.common.Tracks.Group>,
    type: Int,
    trackId: String,
): Pair<androidx.media3.common.Tracks.Group, Int>? {
    groups.singleOrNull { it.type == type && it.mediaTrackGroup.id == trackId && it.length > 0 }
        ?.let { return it to 0 }
    val (groupId, trackIndex) = decodeTrackSelectionId(trackId) ?: return null
    val group = groups.singleOrNull { it.type == type && it.mediaTrackGroup.id == groupId } ?: return null
    return if (trackIndex in 0 until group.length) group to trackIndex else null
}

private const val TRACK_INDEX_SEPARATOR = "#"
private const val POSITION_REFRESH_INTERVAL_MS = 500L
private const val RECONNECT_BASE_DELAY_MS = 1_000L
private const val RECONNECT_MAX_DELAY_MS = 30_000L
private const val MAX_RECONNECT_BACKOFF_SHIFT = 5
private const val MIN_PLAYBACK_SPEED = 0.25f
private const val MAX_PLAYBACK_SPEED = 4f
private const val METADATA_SEPARATOR = " · "
