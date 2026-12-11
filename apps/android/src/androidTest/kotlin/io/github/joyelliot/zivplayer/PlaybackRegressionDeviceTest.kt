// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joyelliot.zivplayer

import android.content.ComponentName
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestMetadata
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestSequencer
import io.github.joyelliot.zivplayer.platform.playback.PlaybackService
import io.github.joyelliot.zivplayer.platform.playback.VideoSurfaceRequests
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertFalse

/** Opt in with an already granted regressionUri; detailed source names stay out of reports. */
class PlaybackRegressionDeviceTest {
    @get:Rule(order = 0) val foreground = DeviceForegroundRule()
    @get:Rule(order = 1) val activity = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun libraryRowOpensVideoWithoutAnAudioOnlyState() {
        val source = InstrumentationRegistry.getArguments().getString("regressionUri")
        assumeNotNull(source)
        val app = instrumentation.targetContext.applicationContext as ZivPlayerApplication
        val item = runBlocking { app.mediaRepositories.library.observeMedia().first().firstOrNull { it.sourceUri.value == source } }
        assumeNotNull(item)
        val folder = runBlocking { app.mediaRepositories.library.folders().single { it.id == item!!.folderId } }
        val directory = item!!.relativePath.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { folder.name }
        val vm = onMain { ViewModelProvider(activity.activity)[PlaybackControllerViewModel::class.java] }
        onMain { activity.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        activity.onNodeWithTag("app_video").performClick()
        activity.onNodeWithText(directory).performScrollTo().performClick()
        val row = activity.onNodeWithText(item.title).performScrollTo()
        activity.waitUntil(20_000) { activity.onAllNodesWithTag("video_preview", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        capture("playback-regression-home-preview.png")
        val observations = mutableListOf<String>()
        var started = Long.MAX_VALUE
        var observedAudio = false
        var observedVideoDuringLoading = false
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val observer = scope.launch {
            snapshotFlow { vm.playerState.value }.collect { state ->
                if (started != Long.MAX_VALUE && state.sourceUri == source) {
                    observedAudio = observedAudio || state.isAudioOnly
                    if (state.hasVideo && state.playbackStatus in setOf(
                            io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus.LOADING,
                            io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus.BUFFERING)) observedVideoDuringLoading = true
                    observations += "${SystemClock.elapsedRealtime() - started}ms status=${state.playbackStatus} video=${state.hasVideo} audioOnly=${state.isAudioOnly} geometry=${state.orientationAspectRatio}"
                }
            }
        }
        try {
            activity.waitUntil(10_000) { onMain { vm.controller.value?.isConnected == true } }
            val selection = onMain { ViewModelProvider(activity.activity)[MediaSelectionViewModel::class.java] }
            started = SystemClock.elapsedRealtime()
            activity.mainClock.autoAdvance = false
            row.performClick()
            val sequence = PlaybackRequestSequencer.current()
            activity.waitUntil(15_000) { onMain { selection.pendingPlayback.value?.requestId == sequence } }
            activity.mainClock.advanceTimeBy(96)
            activity.waitUntil(15_000) { onMain { vm.playerState.value.let {
                it.playbackRequestSequence == sequence && it.hasVideo && it.orientationAspectRatio != null
            } } }
            activity.onNodeWithTag("home_cover_opening").assertExists()
            onMain { assertFalse("The prepared video must stay paused during the row expansion", vm.controller.value!!.playWhenReady) }
            activity.mainClock.autoAdvance = true
            activity.waitUntil(15_000) { onMain { vm.playerState.value.let { it.sourceUri == source && it.hasVideo } } }
            observations += "videoObservedMs=${SystemClock.elapsedRealtime() - started}"
            val rotate = app.getString(io.github.joyelliot.zivplayer.feature.player.R.string.player_rotate)
            activity.waitUntil(10_000) { activity.onAllNodesWithContentDescription(rotate).fetchSemanticsNodes().isNotEmpty() }
            observations += "expandedControlsMs=${SystemClock.elapsedRealtime() - started}"
            activity.waitUntil(10_000) { onMain { vm.controller.value?.isPlaying == true } }
            val aspect = onMain { checkNotNull(vm.playerState.value.orientationAspectRatio) }
            if (aspect != 1f && !activity.activity.isInMultiWindowMode) {
                val orientation = if (aspect > 1f) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                onMain { org.junit.Assert.assertEquals("System orientation when playback starts", orientation,
                    activity.activity.resources.configuration.orientation) }
            }
            activity.waitUntil(10_000) { onMain { VideoSurfaceRequests.renderedFrame.value?.matches(vm.playerState.value) == true } }
            activity.onNodeWithTag("home_cover_opening").assertDoesNotExist()
            val before = onMain { vm.controller.value!!.currentPosition }
            SystemClock.sleep(600)
            onMain { org.junit.Assert.assertTrue("Playback must advance after the cover handoff", vm.controller.value!!.currentPosition > before + 250) }
            observations += "renderedAndAdvancingMs=${SystemClock.elapsedRealtime() - started}"
            onMain { assertFalse("A video must not temporarily be presented as audio", observedAudio) }
            if (InstrumentationRegistry.getArguments().getString("requireEarlyVideo") == "true") {
                onMain { org.junit.Assert.assertTrue("Container geometry must reach the UI before playback readiness", observedVideoDuringLoading) }
            }
            capture("playback-regression-library.png")
        } finally {
            activity.mainClock.autoAdvance = true
            onMain { observer.cancel(); scope.cancel(); vm.pause() }
            File(app.cacheDir, "playback-regression-startup.txt").writeText(observations.joinToString("\n"))
        }
    }

    @Test fun realSourceSeeksCompleteAndContinuePlaying() {
        val arguments = InstrumentationRegistry.getArguments()
        val source = arguments.getString("regressionUri")
        assumeNotNull(source)
        val target = arguments.getString("regressionPositionMs")?.toLong() ?: 287_444L
        val context = instrumentation.targetContext
        val observations = mutableListOf<String>()
        onMain { activity.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        val controller = onMain {
            MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        }.get(15, TimeUnit.SECONDS)
        try {
            val started = SystemClock.elapsedRealtime()
            onMain {
                val sequence = PlaybackRequestSequencer.next()
                controller.setMediaItem(MediaItem.Builder().setMediaId("zivplayer-regression-$sequence")
                    .setUri(Uri.parse(source)).setMediaMetadata(MediaMetadata.Builder().setTitle("Playback regression fixture")
                        .setExtras(Bundle().apply {
                            putLong(PlaybackRequestMetadata.SEQUENCE_EXTRA, sequence)
                            putString(PlaybackRequestMetadata.TOKEN_EXTRA, "regression-$sequence")
                        }).build()).build())
                controller.prepare()
            }
            await(controller, "video discovered") { currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO } }
            observations += "videoTracksMs=${SystemClock.elapsedRealtime() - started}"
            await(controller, "source ready") { playbackState == Player.STATE_READY }
            onMain { controller.play() }
            await(controller, "first advancing playback") { isPlaying && currentPosition > 500 }
            observations += "advancingPlaybackMs=${SystemClock.elapsedRealtime() - started}"
            activity.waitUntil(5000) {
                activity.onAllNodesWithText("Playback regression fixture").fetchSemanticsNodes().isNotEmpty()
            }
            activity.onNodeWithText("Playback regression fixture").performClick()
            activity.waitForIdle()
            for ((index, position) in listOf(target, 22_193L, target + 12_000, target - 15_000, target).withIndex()) {
                onMain { controller.pause() }
                await(controller, "paused before seek $index") { !isPlaying && !playWhenReady }
                val seekStarted = SystemClock.elapsedRealtime()
                onMain { controller.seekTo(position) }
                await(controller, "paused seek $index ready") {
                    playbackState == Player.STATE_READY && currentPosition in (position - 50)..(position + 50)
                }
                // Optimistic controller position alone cannot establish successful decoder flush.
                onMain { controller.play() }
                await(controller, "seek $index decodes and advances") {
                    playbackState == Player.STATE_READY && isPlaying && currentPosition >= position + 750
                }
                observations += "seek$index=${position},readyAndAdvancedMs=${SystemClock.elapsedRealtime() - seekStarted}"
            }
            onMain { controller.pause(); controller.seekTo(target) }
            await(controller, "incident frame ready") {
                playbackState == Player.STATE_READY && currentPosition in (target - 50)..(target + 50)
            }
            SystemClock.sleep(700)
            capture("playback-regression-paused.png")
            onMain { controller.play() }
            await(controller, "incident point resumes") { isPlaying && currentPosition >= target + 1000 }
            capture("playback-regression-playing.png")
        } finally {
            File(context.cacheDir, "playback-regression.txt").writeText(observations.joinToString("\n"))
            onMain { controller.stop(); controller.release() }
        }
    }

    private fun capture(name: String) {
        activity.waitForIdle()
        SystemClock.sleep(250)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    private fun await(controller: MediaController, description: String, predicate: MediaController.() -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onMain {
                check(controller.playerError == null) { "$description: ${controller.playerError}" }
                controller.predicate()
            }) return
            SystemClock.sleep(30)
        }
        error(onMain { "$description: state=${controller.playbackState}, position=${controller.currentPosition}, playWhenReady=${controller.playWhenReady}, suppression=${controller.playbackSuppressionReason}" })
    }

    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return checkNotNull(result).getOrThrow()
    }
}
