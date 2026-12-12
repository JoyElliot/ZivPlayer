// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import io.github.joyelliot.zivplayer.designsystem.*
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    snapshot: PlaybackDiagnostics?,
    device: String,
    message: String?,
    onBack: () -> Unit,
    onExport: () -> Unit,
    bottomPadding: Dp = 0.dp,
) {
    val missing = stringResource(R.string.diagnostics_unavailable)
    fun number(value: Double?, suffix: String = ""): String? = value?.takeIf(Double::isFinite)?.let {
        String.format(Locale.getDefault(), "%.3f%s", it, suffix)
    }
    val data = snapshot ?: PlaybackDiagnostics()

    ZivScreen(
        title = stringResource(R.string.settings_diagnostics),
        bottomPadding = bottomPadding,
        leading = {
            ZivLibraryIconButton(ZivPlaybackIcon.BACK, stringResource(R.string.diagnostics_back), onBack)
        },
    ) {
        message?.let { ZivStatusText(it) }

        ZivCard {
            ZivText(device, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp))
            ZivText(
                text = stringResource(R.string.diagnostics_hint),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                secondary = true,
            )
        }

        DiagnosticsSectionCard(
            title = stringResource(R.string.diagnostics_section_engine),
            items = listOf(
                "ExoPlayer" to (data.engineVersion ?: missing),
                stringResource(R.string.diagnostics_decoder) to (data.decoder ?: missing),
                stringResource(R.string.diagnostics_video_codec) to (data.videoCodec ?: missing),
                stringResource(R.string.diagnostics_audio_codec) to (data.audioCodec ?: missing),
                stringResource(R.string.diagnostics_video_output) to (data.videoOutput ?: missing),
                stringResource(R.string.diagnostics_audio_output) to (data.audioOutput ?: missing),
                stringResource(R.string.diagnostics_hardware_interop) to (data.hardwareInterop ?: missing),
                stringResource(R.string.diagnostics_audio_offloaded) to when (data.audioOffloaded) {
                    true -> stringResource(R.string.diagnostics_yes)
                    false -> stringResource(R.string.diagnostics_no)
                    null -> missing
                },
            ),
        )

        DiagnosticsSectionCard(
            title = stringResource(R.string.diagnostics_section_video),
            items = listOf(
                stringResource(R.string.diagnostics_resolution) to (data.videoWidth?.let { w -> data.videoHeight?.let { h -> "$w × $h" } } ?: missing),
                stringResource(R.string.diagnostics_pixel_format) to (data.pixelFormat ?: missing),
                stringResource(R.string.diagnostics_color_primaries) to (data.colorPrimaries ?: missing),
                stringResource(R.string.diagnostics_transfer) to (data.transferFunction ?: missing),
            ),
        )

        DiagnosticsSectionCard(
            title = stringResource(R.string.diagnostics_section_timing),
            items = listOf(
                stringResource(R.string.diagnostics_source_fps) to (number(data.sourceFramesPerSecond, " fps") ?: missing),
                stringResource(R.string.diagnostics_display_fps) to (number(data.displayFramesPerSecond, " Hz") ?: missing),
                stringResource(R.string.diagnostics_av_sync) to (number(data.audioVideoSyncSeconds?.times(1000), " ms") ?: missing),
                stringResource(R.string.diagnostics_dropped) to (data.droppedFrames?.toString() ?: missing),
                stringResource(R.string.diagnostics_decoder_dropped) to (data.decoderDroppedFrames?.toString() ?: missing),
            ),
        )

        DiagnosticsSectionCard(
            title = stringResource(R.string.diagnostics_section_buffer),
            items = listOf(
                stringResource(R.string.diagnostics_cache_bytes) to (number(data.cacheUsedBytes?.div(1048576.0), " MiB") ?: missing),
                stringResource(R.string.diagnostics_cache_time) to (number(data.cacheDurationSeconds, " s") ?: missing),
                stringResource(R.string.diagnostics_video_bitrate) to (number(data.videoBitrate?.div(1000.0), " kbit/s") ?: missing),
                stringResource(R.string.diagnostics_audio_bitrate) to (number(data.audioBitrate?.div(1000.0), " kbit/s") ?: missing),
            ),
        )

        ZivPrimaryButton(
            text = stringResource(R.string.diagnostics_export),
            onClick = onExport,
            modifier = Modifier.fillMaxWidth(),
            enabled = snapshot != null,
        )
    }
}

@Composable
private fun DiagnosticsSectionCard(
    title: String,
    items: List<Pair<String, String>>,
) {
    ZivSettingsGroup(title = title) {
        items.forEachIndexed { index, (label, value) ->
            if (index > 0) ZivSettingsDivider()
            ZivKeyValueRow(label = label, value = value)
        }
    }
}
