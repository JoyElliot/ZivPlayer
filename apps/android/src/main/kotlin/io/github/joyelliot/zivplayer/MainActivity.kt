// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.Manifest
import android.os.Bundle
import android.os.Build
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.provider.MediaStore
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MediaFileClassifier
import io.github.joyelliot.zivplayer.data.media.toDiagnosticJson
import io.github.joyelliot.zivplayer.feature.library.LibraryViewModel
import io.github.joyelliot.zivplayer.feature.library.isSystemMediaDeletable
import io.github.joyelliot.zivplayer.feature.settings.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private val appContainer: AppContainer
        get() = (application as AppContainerProvider).appContainer

    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = appContainer.viewModelFactory

    private val playbackController by viewModels<PlaybackControllerViewModel>()
    private val mediaSelection by viewModels<MediaSelectionViewModel>()
    private val library by viewModels<LibraryViewModel>()
    private val settings by viewModels<SettingsViewModel>()
    private var fullscreen by mutableStateOf(false)
    private var rotationBasis by mutableStateOf<PlayerRotationBasis?>(null)
    private var measuredWindowRotation: Int? = null
    private var rotationAnimationSettled = true
    private var rotationUnavailable by mutableStateOf(false)
    private var orientationCheck: Job? = null
    private var manualPipRequested = false
    private var immediatePipAlignment by mutableStateOf(false)
    private var videoAlignedWithWindow = true
    private var videoPresentationReady = false
    private var inPictureInPicture by mutableStateOf(false)
    private var playerVisible by mutableStateOf(false)
    private var rowOpeningAnimating by mutableStateOf(false)
    private var playbackBrightness by mutableStateOf<Float?>(null)
    private var systemBrightness by mutableFloatStateOf(0.5f)
    private var originalWindowBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private var pipEntryPending = false
    private var pipTransitioning by mutableStateOf(false)
    private var videoBounds: android.graphics.Rect? = null
    private var publishedPipParameters: PictureInPictureParams? = null
    private val hasPipSupport by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    private val pipToggleIntent by lazy {
        PendingIntent.getBroadcast(this, 1, Intent(PIP_TOGGLE_ACTION).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private val pipPrevIntent by lazy {
        PendingIntent.getBroadcast(this, 2, Intent(PIP_PREV_ACTION).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private val pipNextIntent by lazy {
        PendingIntent.getBroadcast(this, 3, Intent(PIP_NEXT_ACTION).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private val pipPlayAction by lazy { pipAction(android.R.drawable.ic_media_play, R.string.app_play_pause, pipToggleIntent) }
    private val pipPauseAction by lazy { pipAction(android.R.drawable.ic_media_pause, R.string.app_play_pause, pipToggleIntent) }
    private var externalOpenRevision by mutableIntStateOf(0)
    private var stoppedPlaybackCheck: Job? = null
    private var started by mutableStateOf(false)
    private var windowFocused by mutableStateOf(false)
    private var diagnosticsPageVisible = false
    private var pendingDiagnosticJson: String? = null
    private var allFilesAccessGranted by mutableStateOf(false)
    private var pendingMediaPermissionAudio = false
    private val requestNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val deleteMediaRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            library.refreshSystemLibrary()
            Toast.makeText(this, R.string.media_deleted, Toast.LENGTH_SHORT).show()
        }
    }
    private val requestMediaPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        allFilesAccessGranted = StorageAccessCapability.hasAllFilesAccess()
        library.refreshSystemLibrary()
        val anyGranted = results.values.any { it }
        if (!anyGranted) {
            val primary = if (pendingMediaPermissionAudio) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_MEDIA_VIDEO
            val permanentlyDenied = !shouldShowRequestPermissionRationale(primary)
            val prefs = getSharedPreferences(RUNTIME_PROMPT_PREFS, MODE_PRIVATE)
            val key = if (pendingMediaPermissionAudio) KEY_AUDIO_PERM_PROMPTED else KEY_VIDEO_PERM_PROMPTED
            val alreadyPrompted = prefs.getBoolean(key, false)
            prefs.edit { putBoolean(key, true) }
            if (permanentlyDenied && alreadyPrompted) {
                runCatching {
                    startActivity(
                        Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            "package:$packageName".toUri(),
                        ),
                    )
                }
            }
        }
    }
    private val exportDiagnostics = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = pendingDiagnosticJson
        pendingDiagnosticJson = null
        if (uri != null && json != null) lifecycleScope.launch {
            val result = try {
                appContainer.diagnosticsExporter.write(uri, json)
                R.string.diagnostics_exported
            } catch (_: TimeoutCancellationException) { R.string.diagnostics_export_failed
            } catch (failure: CancellationException) { throw failure
            } catch (_: Exception) { R.string.diagnostics_export_failed }
            Toast.makeText(this@MainActivity, result, Toast.LENGTH_LONG).show()
        }
    }
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PIP_TOGGLE_ACTION -> playbackController.togglePlayPause()
                PIP_PREV_ACTION -> {
                    mediaSelection.cancelPendingPlayback()
                    playbackController.previous()
                }
                PIP_NEXT_ACTION -> {
                    mediaSelection.cancelPendingPlayback()
                    playbackController.next()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        originalWindowBrightness = window.attributes.screenBrightness
        systemBrightness = (android.provider.Settings.System.getInt(contentResolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f)
        playbackBrightness = savedInstanceState?.takeIf { it.containsKey("playback-brightness") }?.getFloat("playback-brightness")
        fullscreen = savedInstanceState?.getBoolean("fullscreen") ?: false
        inPictureInPicture = isInPictureInPictureMode
        rotationBasis = savedInstanceState?.takeIf { it.containsKey("rotation-basis") }?.let {
            PlayerRotationBasis(it.getInt("rotation-basis"), it.getBoolean("rotation-basis-landscape"))
        }
        window.attributes = window.attributes.apply {
            // The player already animates the turn. SEAMLESS may fall back to a second WM
            // rotation (for example when the navigation bar changes sides on Xiaomi).
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
        }
        allFilesAccessGranted = StorageAccessCapability.hasAllFilesAccess()
        pendingDiagnosticJson = savedInstanceState?.getString("pending-diagnostics-export")
        if (!inPictureInPicture) changeFullscreen(fullscreen)
        val pipFilter = IntentFilter().apply {
            addAction(PIP_TOGGLE_ACTION)
            addAction(PIP_PREV_ACTION)
            addAction(PIP_NEXT_ACTION)
        }
        ContextCompat.registerReceiver(this, pipReceiver, pipFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (savedInstanceState == null) handleIncomingMediaIntent(intent)
        enableEdgeToEdge()
        setContent {
            val playing = playbackController.playerState.value.playWhenReady
            val hasVideo = playbackController.playerState.value.hasVideo
            val canRenderVideo = playbackController.playerState.value.canRenderVideo
            val aspectRatio = playbackController.playerState.value.videoAspectRatio
            val preferences = settings.preferences.value
            LaunchedEffect(playing, preferences.keepScreenOn) {
                if (playing && preferences.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            LaunchedEffect(playing, preferences.backgroundPlayback, started, windowFocused) {
                if (playing && preferences.backgroundPlayback && started && windowFocused) {
                    maybeRequestNotificationPermission()
                }
            }
            val hideSystemBars = (fullscreen || playerVisible || rotationBasis != null) && !inPictureInPicture && !rowOpeningAnimating
            LaunchedEffect(hideSystemBars) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (hideSystemBars) {
                    bars.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    bars.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            val desiredBrightness = if (playerVisible && !inPictureInPicture && !rowOpeningAnimating)
                playbackBrightness?.coerceIn(0.01f, 1f) ?: originalWindowBrightness else originalWindowBrightness
            LaunchedEffect(desiredBrightness) {
                window.attributes = window.attributes.apply {
                    screenBrightness = desiredBrightness
                }
            }
            val canPrevious = playbackController.playerState.value.canPrevious
            val canNext = playbackController.playerState.value.canNext
            val queueSize = playbackController.playerState.value.queue.size
            LaunchedEffect(playing, hasVideo, canRenderVideo, aspectRatio, canPrevious, canNext, queueSize,
                preferences.autoPictureInPicture, settings.loaded.value, playerVisible) { updatePipParameters() }
            ZivPlayerApp(
                library = library,
                settings = settings,
                interactionEnabled = started && windowFocused,
                onBeginTemporarySpeed = playbackController::beginTemporarySpeed,
                onTemporarySpeedChange = playbackController::updateTemporarySpeed,
                onEndTemporarySpeed = playbackController::endTemporarySpeed,
                fullscreen = fullscreen,
                rotationBasis = rotationBasis,
                rotationUnavailable = rotationUnavailable,
                rotationActive = started,
                onRotationAnimationFinished = ::onRotationAnimationFinished,
                onWindowRotation = { measuredWindowRotation = it; releaseRotationIfIdle() },
                onRotationAlignmentChange = {
                    if (videoAlignedWithWindow != it) {
                        videoAlignedWithWindow = it
                        updatePipParameters()
                    }
                },
                pictureInPicture = inPictureInPicture,
                pictureInPictureTransition = pipTransitioning,
                pictureInPictureImmediateTransition = immediatePipAlignment,
                onVideoBounds = { bounds ->
                    val visibleBounds = android.graphics.Rect(bounds)
                    val visible = visibleBounds.intersect(0, 0, window.decorView.width, window.decorView.height)
                    if (!inPictureInPicture && visible && videoBounds != visibleBounds) {
                        videoBounds = visibleBounds
                        // Keep the latest local bounds during motion; publish once the expanded
                        // video is aligned. Explicit PiP entry reads videoBounds directly.
                        if (videoAlignedWithWindow && !pipTransitioning) updatePipParameters()
                    }
                },
                onFullscreenChange = ::changeFullscreen,
                onEnterPictureInPicture = { enterPip(showFailure = true) },
                onCancelPictureInPicture = ::cancelManualPipEntry,
                onPlayerVisibilityChange = {
                    playerVisible = it
                    if (it && rotationBasis == null && !inPictureInPicture) {
                        rotationBasis = PlayerRotationBasis(display?.rotation ?: 0,
                            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                        measuredWindowRotation = rotationBasis?.rotation
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
                    }
                    releaseRotationIfIdle()
                },
                onRowOpeningAnimatingChange = { rowOpeningAnimating = it },
                diagnostics = playbackController.diagnostics.value,
                diagnosticsMessage = playbackController.diagnosticsMessage.value,
                configurationMessage = playbackController.configurationMessage.value,
                onDiagnosticsVisibilityChange = {
                    diagnosticsPageVisible = it
                    playbackController.setDiagnosticsVisible(started && it)
                },
                onExportDiagnostics = {
                    val sample = playbackController.diagnostics.value
                    val sampledAt = playbackController.diagnosticsSampledAtEpochMs
                    if (sample != null && sampledAt != null) {
                        pendingDiagnosticJson = sample.toDiagnosticJson(sampledAt, System.currentTimeMillis())
                        exportDiagnostics.launch("zivplayer-diagnostics.json")
                    }
                },
                onRequestMediaAccess = ::requestMediaAccess,
                supportsAllFilesAccess = StorageAccessCapability.supportsAllFilesAccess,
                allFilesAccessGranted = allFilesAccessGranted,
                onOpenAllFilesAccessSettings = if (StorageAccessCapability.supportsAllFilesAccess) ::openAllFilesAccessSettings else null,
                onShareMedia = ::shareMediaItems,
                onDeleteMedia = ::deleteMediaItems,
                controller = playbackController.controller.value,
                playerState = playbackController.playerState.value,
                pendingPlayback = mediaSelection.pendingPlayback.value,
                cancelledPlayback = mediaSelection.cancelledPlayback.value,
                onVideoPresentationReady = {
                    if (videoPresentationReady != it) {
                        videoPresentationReady = it
                        updatePipParameters()
                    }
                },
                recentMedia = mediaSelection.recentMedia.value,
                selectionNotice = mediaSelection.notice.value,
                historyUnavailable = mediaSelection.historyUnavailable.value,
                onDocumentSelected = { selection ->
                    playbackController.cancelTemporarySpeed()
                    mediaSelection.onDocumentSelected(
                        selection = selection,
                        hasObservedCompletion = playbackController::hasObservedCompletion,
                    )
                },
                onPlaybackConsumed = mediaSelection::onPlaybackConsumed,
                onLibraryPlaylist = { items, index ->
                    playbackController.cancelTemporarySpeed()
                    mediaSelection.onLibraryPlaylist(items, index)
                },
                onSelectQueueItem = { index -> mediaSelection.cancelPendingPlayback(); playbackController.selectQueueItem(index) },
                onPrevious = { mediaSelection.cancelPendingPlayback(); playbackController.previous() },
                onNext = { mediaSelection.cancelPendingPlayback(); playbackController.next() },
                onPlaybackFailed = mediaSelection::onPlaybackFailed,
                onCancelPendingPlayback = mediaSelection::cancelPendingPlayback,
                isPlaybackPending = mediaSelection::isPlaybackPending,
                onPlayPause = {
                    mediaSelection.cancelPendingPlayback()
                    playbackController.togglePlayPause()
                },
                onStop = {
                    mediaSelection.cancelPendingPlayback()
                    playbackController.stop()
                },
                onRetry = {
                    mediaSelection.cancelPendingPlayback()
                    playbackController.retryCurrent()
                },
                onSeekTo = { position -> mediaSelection.cancelPendingPlayback(); playbackController.seekTo(position) },
                onSeekPreviewTo = playbackController::previewSeekTo,
                onSeekPreviewFinished = playbackController::finishSeekPreview,
                onPlaybackSpeedChange = playbackController::setPlaybackSpeed,
                onVolumeChange = playbackController::setVolume,
                brightness = playbackBrightness ?: systemBrightness,
                onBrightnessChange = { playbackBrightness = it.coerceIn(0f, 1f) },
                onRepeatModeChange = playbackController::setRepeatMode,
                onShuffleModeChange = playbackController::setShuffleEnabled,
                externalOpenRevision = externalOpenRevision,
                onSelectTrack = playbackController::selectTrack,
                onBeginSubtitleSelection = playbackController::beginSubtitleSelection,
                onSubtitleSelected = playbackController::onSubtitleSelected,
                onOpenRecent = { mediaId ->
                    playbackController.cancelTemporarySpeed()
                    mediaSelection.onRecentSelected(
                        mediaId = mediaId,
                        startFromBeginning = playbackController.hasObservedCompletion(mediaId),
                    )
                },
                onForgetRecent = mediaSelection::forgetRecent,
                onClearRecentHistory = mediaSelection::clearRecentHistory,
            )
        }
    }

    private fun changeFullscreen(value: Boolean) {
        playbackController.cancelTemporarySpeed()
        cancelManualPipEntry()
        rotationUnavailable = false
        orientationCheck?.cancel()
        if (fullscreen != value) {
            videoAlignedWithWindow = false
            updatePipParameters()
            rotationAnimationSettled = false
        }
        fullscreen = value
    }

    private fun cancelManualPipEntry() {
        if (manualPipRequested) {
            manualPipRequested = false
            immediatePipAlignment = false
            pipEntryPending = false
            pipTransitioning = false
        }
    }

    private fun onRotationAnimationFinished(turned: Boolean, pipTransition: Boolean) {
        // Compose cancels superseded animation jobs; also reject callbacks after lifecycle/PiP changes.
        if (inPictureInPicture || turned != fullscreen || pipTransition != pipTransitioning) return
        if (pipTransition) {
            if (manualPipRequested && started) completePipEntry()
            return
        }
        rotationAnimationSettled = true
        val basis = rotationBasis ?: return
        if (!started) return
        val target = basis.targetRotation(turned)
        val naturalLandscape = basis.landscape != (basis.rotation % 2 != 0)
        val reverseDefault = runCatching {
            val id = resources.getIdentifier("config_reverseDefaultRotation", "bool", "android")
            id != 0 && resources.getBoolean(id)
        }.getOrDefault(false)
        // Fixed orientations avoid sensor changes choosing the opposite 90-degree endpoint.
        val fixed = fixedOrientationForRotation(target, naturalLandscape, reverseDefault)
        if (requestedOrientation == fixed && (measuredWindowRotation == target || orientationCheck?.isActive == true)) {
            releaseRotationIfIdle()
            return
        }
        requestedOrientation = fixed
        orientationCheck?.cancel()
        orientationCheck = lifecycleScope.launch {
            // Recovery only: this timer never schedules or completes a visual handoff.
            delay(1_500)
            if (rotationBasis == basis && fullscreen == turned && !inPictureInPicture && !pipTransitioning &&
                measuredWindowRotation != target) {
                rotationUnavailable = true
                releaseRotationIfIdle()
            }
        }
        releaseRotationIfIdle()
    }

    private fun releaseRotationIfIdle() {
        val basis = rotationBasis ?: return
        if (!playerVisible && !fullscreen && rotationAnimationSettled && !pipTransitioning &&
            !inPictureInPicture && (measuredWindowRotation == basis.rotation || rotationUnavailable)) {
            orientationCheck?.cancel()
            rotationBasis = null
            measuredWindowRotation = null
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun pipSupported() = hasPipSupport

    private fun pipAction(icon: Int, labelRes: Int, intent: PendingIntent, enabled: Boolean = true) =
        RemoteAction(Icon.createWithResource(this, icon), getString(labelRes), getString(labelRes), intent).apply {
            isEnabled = enabled
        }

    private fun pipParameters(): PictureInPictureParams {
        val state = playbackController.playerState.value
        val playPause = if (state.playWhenReady) pipPauseAction else pipPlayAction
        val actions = if (state.queue.size > 1) {
            listOf(
                pipAction(android.R.drawable.ic_media_previous, R.string.app_previous, pipPrevIntent, state.canPrevious),
                playPause,
                pipAction(android.R.drawable.ic_media_next, R.string.app_next, pipNextIntent, state.canNext),
            )
        } else {
            listOf(playPause)
        }
        val ratio = state.videoAspectRatio.coerceIn(0.42f, 2.38f)
        return PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 10_000).roundToInt(), 10_000)).setActions(actions).apply {
            videoBounds?.let(::setSourceRectHint)
            setAutoEnterEnabled(settings.loaded.value && settings.preferences.value.autoPictureInPicture &&
                videoPresentationReady && videoAlignedWithWindow && playerVisible && state.hasVideo && state.canRenderVideo && state.playWhenReady)
            setSeamlessResizeEnabled(true)
        }.build()
    }

    private fun updatePipParameters() {
        if (!pipSupported()) return
        val parameters = pipParameters()
        // Alignment changes need not change auto-enter (for example when disabled).
        // Avoid a synchronous WM call in the resize frame for an identical snapshot.
        if (parameters == publishedPipParameters) return
        runCatching { setPictureInPictureParams(parameters) }
            .onSuccess { publishedPipParameters = parameters }
    }

    private fun enterPip(showFailure: Boolean) {
        if (inPictureInPicture) return
        if (!pipSupported() || !videoPresentationReady || !playbackController.playerState.value.let { it.hasVideo && it.canRenderVideo }) {
            if (showFailure) Toast.makeText(this, R.string.app_pip_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        manualPipRequested = true
        immediatePipAlignment = false
        orientationCheck?.cancel()
        pipEntryPending = true
        pipTransitioning = true
        // The callback enters PiP after the live video has aligned with the current window.
    }

    private fun completePipEntry(showFailure: Boolean = true) {
        manualPipRequested = false
        // Explicit entry supplies its own parameters, bypassing the normal publisher.
        // Invalidate even on failure so a later update can retry the current snapshot.
        publishedPipParameters = null
        val accepted = pipSupported() && videoPresentationReady && playbackController.playerState.value.hasVideo && playbackController.playerState.value.canRenderVideo &&
            runCatching { enterPictureInPictureMode(pipParameters()) }.getOrDefault(false)
        pipEntryPending = accepted
        if (!accepted) { pipTransitioning = false; immediatePipAlignment = false }
        if (!accepted && showFailure) Toast.makeText(this, R.string.app_pip_unavailable, Toast.LENGTH_SHORT).show()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (settings.loaded.value && settings.preferences.value.autoPictureInPicture && playerVisible && videoPresentationReady &&
            playbackController.playerState.value.let { it.playWhenReady && it.hasVideo && it.canRenderVideo }) {
            if (!videoAlignedWithWindow) {
                // Home can stop the Compose frame clock before a spring completes. Submit PiP
                // while foreground, and align its live window immediately instead of waiting.
                orientationCheck?.cancel()
                pipEntryPending = true
                pipTransitioning = true
                immediatePipAlignment = true
                completePipEntry(showFailure = false)
                return
            }
            pipEntryPending = true
            pipTransitioning = true
            lifecycleScope.launch {
                delay(1_200)
                if (started && !inPictureInPicture) { pipEntryPending = false; pipTransitioning = false }
            }
        }
    }

    override fun onPictureInPictureUiStateChanged(pipState: android.app.PictureInPictureUiState) {
        super.onPictureInPictureUiStateChanged(pipState)
        if (Build.VERSION.SDK_INT >= 35 && pipState.isTransitioningToPip) {
            pipEntryPending = true
            pipTransitioning = true
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        immediatePipAlignment = false
        orientationCheck?.cancel()
        manualPipRequested = false
        pipEntryPending = false
        pipTransitioning = false
        if (!isInPictureInPictureMode && !started) checkStoppedPlayback()
    }

    override fun onStop() {
        super.onStop()
        playbackController.setVolumeUiActive(false)
        playbackController.cancelTemporarySpeed()
        started = false
        playbackController.setDiagnosticsVisible(false)
        checkStoppedPlayback()
    }

    private fun checkStoppedPlayback() {
        stoppedPlaybackCheck?.cancel()
        if (isChangingConfigurations || isInPictureInPictureMode) return
        stoppedPlaybackCheck = lifecycleScope.launch {
            if (pipEntryPending) delay(1_200)
            if (!started && !isInPictureInPictureMode && !isChangingConfigurations &&
                (!settings.loaded.value || !settings.preferences.value.backgroundPlayback)) {
                pipEntryPending = false
                pipTransitioning = false
                mediaSelection.cancelPendingPlayback()
                playbackController.pause()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        allFilesAccessGranted = StorageAccessCapability.hasAllFilesAccess()
        library.refreshSystemLibrary()
        playbackController.setVolumeUiActive(true)
        started = true
        stoppedPlaybackCheck?.cancel()
        manualPipRequested = false
        immediatePipAlignment = false
        pipEntryPending = false
        pipTransitioning = false
        playbackController.setDiagnosticsVisible(diagnosticsPageVisible)
    }

    override fun onResume() {
        super.onResume()
        val granted = StorageAccessCapability.hasAllFilesAccess()
        if (granted != allFilesAccessGranted) {
            allFilesAccessGranted = granted
            library.refreshSystemLibrary()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) playbackController.refreshSystemVolume()
        windowFocused = hasFocus
        if (hasFocus && playbackBrightness == null) systemBrightness =
            (android.provider.Settings.System.getInt(contentResolver,
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f)
        if (!hasFocus) playbackController.cancelTemporarySpeed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("fullscreen", fullscreen)
        rotationBasis?.let {
            outState.putInt("rotation-basis", it.rotation)
            outState.putBoolean("rotation-basis-landscape", it.landscape)
        }
        playbackBrightness?.let { outState.putFloat("playback-brightness", it) }
        outState.putString("pending-diagnostics-export", pendingDiagnosticJson)
        super.onSaveInstanceState(outState)
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val handled = super.onKeyUp(keyCode, event)
        if (keyCode in listOf(
                android.view.KeyEvent.KEYCODE_VOLUME_UP, android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
                android.view.KeyEvent.KEYCODE_VOLUME_MUTE)) {
            window.decorView.post { playbackController.refreshSystemVolume(hardwareKey = true) }
        }
        return handled
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingMediaIntent(intent)
    }

    private fun handleIncomingMediaIntent(intent: Intent?) {
        val selection = extractIncomingMediaSelection(intent) ?: return
        playbackController.cancelTemporarySpeed()
        mediaSelection.onDocumentSelected(
            selection = selection,
            hasObservedCompletion = playbackController::hasObservedCompletion,
        )
        externalOpenRevision++
    }

    private fun requestMediaAccess(audio: Boolean) {
        pendingMediaPermissionAudio = audio
        val permissions = if (audio) {
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        } else {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        }
        requestMediaPermissions.launch(permissions)
    }

    private fun shareMediaItems(items: List<LibraryMedia>) {
        if (items.isEmpty()) return
        val uris = ArrayList<Uri>(items.size)
        items.forEach { uris += it.sourceUri.value.toUri() }
        val allAudio = items.all { MediaFileClassifier.isAudio(it.title, it.mimeType) }
        val allVideo = items.none { MediaFileClassifier.isAudio(it.title, it.mimeType) }
        val mime = when {
            allAudio -> "audio/*"
            allVideo -> "video/*"
            else -> "*/*"
        }
        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items.first().mimeType ?: mime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = ClipData.newRawUri(items.first().title, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                clipData = ClipData.newRawUri(items.first().title, uris.first()).apply {
                    for (index in 1 until uris.size) addItem(ClipData.Item(uris[index]))
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        runCatching {
            startActivity(Intent.createChooser(shareIntent, getString(R.string.media_share_title)))
        }.onFailure {
            Toast.makeText(this, R.string.media_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteMediaItems(items: List<LibraryMedia>) {
        val uris = items.filter(::isSystemMediaDeletable).map { it.sourceUri.value.toUri() }
        if (uris.isEmpty()) return
        runCatching {
            val pending = MediaStore.createDeleteRequest(contentResolver, uris)
            deleteMediaRequest.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        }.onFailure {
            Toast.makeText(this, R.string.media_delete_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAllFilesAccessSettings() {
        val intent = StorageAccessCapability.createAllFilesAccessIntent(this) ?: return
        runCatching { startActivity(intent) }.onFailure {
            runCatching {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:$packageName".toUri(),
                    ),
                )
            }
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences(RUNTIME_PROMPT_PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_NOTIFICATIONS_PROMPTED, false)) return
        prefs.edit { putBoolean(KEY_NOTIFICATIONS_PROMPTED, true) }
        requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onDestroy() {
        unregisterReceiver(pipReceiver)
        super.onDestroy()
    }

    private companion object {
        const val PIP_TOGGLE_ACTION = "io.github.joyelliot.zivplayer.PIP_TOGGLE"
        const val PIP_PREV_ACTION = "io.github.joyelliot.zivplayer.PIP_PREV"
        const val PIP_NEXT_ACTION = "io.github.joyelliot.zivplayer.PIP_NEXT"
        const val RUNTIME_PROMPT_PREFS = "ziv_runtime_prompts"
        const val KEY_NOTIFICATIONS_PROMPTED = "notifications_prompted"
        const val KEY_VIDEO_PERM_PROMPTED = "video_perm_prompted"
        const val KEY_AUDIO_PERM_PROMPTED = "audio_perm_prompted"
    }
}

internal fun extractIncomingMediaSelection(intent: Intent?): OpenMediaDocumentResult? {
    if (intent == null) return null
    val uri = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        else -> null
    } ?: return null
    if (uri.scheme !in setOf("content", "file")) return null
    return OpenMediaDocumentResult(uri = uri, resultFlags = intent.flags)
}

internal class OpenMediaFolder : ActivityResultContract<Unit, OpenMediaDocumentResult?>() {
    override fun createIntent(context: Context, input: Unit) = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        .addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
        )

    override fun parseResult(resultCode: Int, intent: Intent?): OpenMediaDocumentResult? {
        if (resultCode != android.app.Activity.RESULT_OK) return null
        return intent?.data?.let { OpenMediaDocumentResult(it, intent.flags) }
    }
}
