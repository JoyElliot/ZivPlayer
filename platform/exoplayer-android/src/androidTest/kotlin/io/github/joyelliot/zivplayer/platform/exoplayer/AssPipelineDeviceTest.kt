// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package io.github.joyelliot.zivplayer.platform.exoplayer

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.core.model.PlaybackOptions
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.type.AssRenderType
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class AssPipelineDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun earlyGeometryDoesNotChooseBetweenMultipleVideoTracks() {
        val formats = mutableListOf<androidx.media3.common.Format>()
        val output = object : androidx.media3.extractor.ExtractorOutput {
            override fun track(id: Int, type: Int) = androidx.media3.extractor.DiscardingTrackOutput()
            override fun endTracks() = Unit
            override fun seekMap(seekMap: androidx.media3.extractor.SeekMap) = Unit
        }
        val format = androidx.media3.common.Format.Builder().setWidth(640).setHeight(360).setRotationDegrees(90).build()
        val single = EarlyVideoFormatOutput(output, formats::add)
        single.track(1, C.TRACK_TYPE_VIDEO).format(format)
        assertSame(format, formats.single())
        formats.clear()
        val multiple = EarlyVideoFormatOutput(output, formats::add)
        val first = multiple.track(1, C.TRACK_TYPE_VIDEO)
        val second = multiple.track(2, C.TRACK_TYPE_VIDEO)
        first.format(format); second.format(format.buildUpon().setRotationDegrees(0).build())
        assertTrue("The selected video's orientation is unknown until real track selection", formats.isEmpty())
        val selector = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
        assertFalse(canPublishEarlyVideoGeometry(context, format.buildUpon().setSampleMimeType("video/x-unsupported-test").build(), selector))
        assertTrue(canPublishEarlyVideoGeometry(context, format.buildUpon().setSampleMimeType("video/avc").build(), selector))
    }

    @Test fun switchingToAnUnloadedAssTrackClearsThePreviousLanguage() {
        val ass = AssHandler(AssRenderType.OVERLAY_OPEN_GL)
        val selection = AssTrackSelection(ass)
        fun format(id: String) = androidx.media3.common.Format.Builder().setId(id).setSampleMimeType("text/x-ssa").build()
        fun selected(id: String) = Tracks(listOf(Tracks.Group(androidx.media3.common.TrackGroup(format("0:$id")),
            false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))))
        try {
            ass.setVideoSize(640, 360); ass.onSurfaceSizeChanged(640, 360)
            val first = ass.createTrack(format("a"))
            selection.update(selected("a"))
            assertSame(first, ass.track)
            selection.update(selected("b"))
            assertNull("The old language must disappear before the lazy replacement loads", ass.track)
            val second = ass.createTrack(format("b"))
            assertSame(second, ass.track)
            selection.update(selected("a"))
            assertSame(first, ass.track)
        } finally { ass.release() }
    }

    @Test fun bilingualMarginsAndAnimationRemainDistinct() {
        val ass = AssHandler(AssRenderType.OVERLAY_OPEN_GL)
        try {
            ass.setVideoSize(640, 360)
            ass.onSurfaceSizeChanged(640, 360)
            val track = ass.createTrack(androidx.media3.common.Format.Builder().setId("test")
                .setSampleMimeType("text/x-ssa").build())
            val script = instrumentation.context.assets.open("external.ass").bufferedReader().use { it.readText() }
                .replace("ASS subtitle - ZivPlayer", "{\\c&H0000FF&}Lower line") +
                "\nDialogue: 1,0:00:00.50,0:00:04.00,Default,,0,0,85,,{\\c&H00FF00&}Upper line\n"
            track.readBuffer(script.toByteArray())
            val render = checkNotNull(ass.render)
            render.setTrack(track)
            val bilingual = checkNotNull(render.renderFrame(2000, AssTexType.BITMAP_RGBA)).images.orEmpty()
            val lower = bilingual.filter { (it.color ushr 8) == 0xff0000 }
            val upper = bilingual.filter { (it.color ushr 8) == 0x00ff00 }
            assertTrue("Both language lines must render", lower.isNotEmpty() && upper.isNotEmpty())
            assertTrue("Authored margins must not overlap", upper.maxOf { it.y + it.h } < lower.minOf { it.y })
            assertTrue("Native raster output must contain pixels", bilingual.any { it.bitmap != null })
            val first = checkNotNull(render.renderFrame(8500, AssTexType.BITMAP_RGBA)).images.orEmpty().minOf { it.x }
            val second = checkNotNull(render.renderFrame(10500, AssTexType.BITMAP_RGBA)).images.orEmpty().minOf { it.x }
            assertTrue("ASS move must advance instead of freezing at its endpoint", second > first + 100)
        } finally { ass.release() }
    }

    @Test fun embeddedAndSidecarAssSurviveInitialSeekOffsetsAndTrackDisable() {
        for (embedded in listOf(false, true)) for (offset in listOf(-1000, 0, 1000)) {
            val media = MediaItem.Builder().setUri(fixture(if (embedded) "tracks-subtitles.mkv" else "baseline-av.mp4"))
                .setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(fixture("external.ass"))
                    .setId("external:0").setMimeType("text/x-ssa").setLanguage("ja").build())).build()
            val ass = AssHandler(AssRenderType.OVERLAY_OPEN_GL)
            val order = AtomicInteger()
            val videoFormatOrder = AtomicInteger()
            val assRenderOrder = AtomicInteger()
            ass.renderCallback = { assRenderOrder.compareAndSet(0, order.incrementAndGet()) }
            val player = onMain {
                ass.setVideoSize(640, 360); ass.onSurfaceSizeChanged(640, 360)
                ExoPlayer.Builder(context, AssPlaybackRenderers(DelayRenderersFactory(context, 0), ass, offset * 1000L))
                    .setLoadControl(playbackLoadControlBuilder(PlaybackOptions()).build()).build().apply {
                        volume = 0f
                        addListener(object : Player.Listener {
                            override fun onTracksChanged(tracks: Tracks) { ass.onTracksChanged(assTracks(tracks, offset != 0)) }
                        })
                        trackSelectionParameters = trackSelectionParameters.buildUpon()
                            .setPreferredTextLanguage(if (embedded) "zh" else "ja").build()
                        setMediaSource(playbackMediaSource(context, media, offset, ass,
                            onVideoFormat = { videoFormatOrder.compareAndSet(0, order.incrementAndGet()) }), 9500L + offset)
                        prepare()
                    }
            }
            try {
                await("ASS ready embedded=$embedded offset=$offset") {
                    onMain { check(player.playerError == null) { player.playerError.toString() }
                        player.playbackState == Player.STATE_READY && ass.track != null }
                }
                val selected = onMain { player.currentTracks.groups.single { it.type == C.TRACK_TYPE_TEXT && it.isSelected } }
                if (embedded) assertTrue("Video geometry must be available before native ASS initialization",
                    videoFormatOrder.get() > 0 && videoFormatOrder.get() < assRenderOrder.get())
                assertEquals(if (embedded) "zh" else "ja", selected.getTrackFormat(0).language)
                await("Paused initial seek must load the final ASS event") {
                    ass.render?.renderFrame(9500, AssTexType.BITMAP_RGBA)?.images?.isNotEmpty() == true
                }
                onMain { player.seekTo(5500L + offset) }
                await("ASS backwards seek ready") { onMain { player.playbackState == Player.STATE_READY && player.currentPosition == 5500L + offset } }
                await("ASS backwards seek renders") { ass.render?.renderFrame(5500, AssTexType.BITMAP_RGBA)?.images?.isNotEmpty() == true }
                onMain { player.play() }
                await("ASS clock follows playback and signed delay") {
                    onMain { player.isPlaying && player.currentPosition > 5700L + offset &&
                        kotlin.math.abs(ass.videoTime / 1000 - (player.currentPosition - offset)) < 150 }
                }
                onMain { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() }
                await("Disabling subtitles clears native selection") { onMain { ass.track == null } }
            } finally { onMain { player.release(); ass.release() } }
        }
    }

    private fun fixture(name: String): Uri {
        val file = File(context.cacheDir, "ass-pipeline-$name")
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use(input::copyTo) }
        return Uri.fromFile(file)
    }

    private fun await(reason: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(30)
        }
        error(reason)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }
}
