// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.media.PlaybackResource
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.model.*
import io.github.joyelliot.zivplayer.designsystem.*
import java.util.Locale
import kotlin.math.roundToInt

/** Routes belong to settings; the reusable page stack only stores their stable names. */
enum class SettingsPage(val title: Int, val icon: ZivPlaybackIcon) {
    GENERAL(R.string.settings_general, ZivPlaybackIcon.PLAY),
    VIDEO(R.string.settings_video, ZivPlaybackIcon.FIT),
    AUDIO(R.string.settings_audio, ZivPlaybackIcon.AUDIO),
    SUBTITLES(R.string.settings_subtitles, ZivPlaybackIcon.SUBTITLES),
    DIAGNOSTICS(R.string.settings_diagnostics, ZivPlaybackIcon.LIST),
    ABOUT(R.string.settings_about, ZivPlaybackIcon.INFO),
}

private enum class SettingsPicker {
    PLAYBACK_SPEED,
    SEEK_STEP,
    CACHE_SIZE,
    AUDIO_LANGUAGE,
    SUBTITLE_LANGUAGE,
}

@Composable
fun SettingsScreen(
    message: String?,
    onOpenPage: (SettingsPage) -> Unit,
    onReset: () -> Unit,
    bottomPadding: Dp = 0.dp,
    onClearPreviewCache: (() -> Unit)? = null,
    skipHiddenFiles: Boolean = true,
    onSkipHiddenFilesChange: ((Boolean) -> Unit)? = null,
    supportsAllFilesAccess: Boolean = false,
    allFilesAccessGranted: Boolean = false,
    onOpenAllFilesAccessSettings: (() -> Unit)? = null,
) {
    var confirmReset by remember { mutableStateOf(false) }
    ZivScreen(stringResource(R.string.settings_title), bottomPadding = bottomPadding) {
        message?.let { ZivStatusText(it) }

        if (supportsAllFilesAccess && !allFilesAccessGranted && onOpenAllFilesAccessSettings != null) {
            ZivCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ZivAttentionDotColor.copy(alpha = 0.35f), ZivShapes.Card)
                    .testTag("settings_all_files_prompt"),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(ZivAttentionDotColor, CircleShape)
                                .testTag("settings_all_files_prompt_dot"),
                        )
                        ZivText(stringResource(R.string.settings_all_files_prompt_title))
                    }
                    ZivText(
                        text = stringResource(R.string.settings_all_files_prompt_message),
                        secondary = true,
                    )
                    ZivPrimaryButton(
                        text = stringResource(R.string.settings_all_files_prompt_action),
                        onClick = onOpenAllFilesAccessSettings,
                    )
                }
            }
        }

        if (onSkipHiddenFilesChange != null || (supportsAllFilesAccess && allFilesAccessGranted && onOpenAllFilesAccessSettings != null)) {
            ZivSettingsGroup(title = stringResource(R.string.settings_group_library)) {
                if (onSkipHiddenFilesChange != null) {
                    ZivToggleRow(
                        title = stringResource(R.string.settings_skip_hidden_files),
                        checked = skipHiddenFiles,
                        onCheckedChange = onSkipHiddenFilesChange,
                        detail = stringResource(R.string.settings_skip_hidden_files_hint),
                    )
                }
                if (supportsAllFilesAccess && allFilesAccessGranted && onOpenAllFilesAccessSettings != null) {
                    if (onSkipHiddenFilesChange != null) ZivSettingsDivider()
                    ZivSettingsSelectRow(
                        title = stringResource(R.string.settings_all_files_access),
                        value = stringResource(R.string.settings_permission_granted),
                        onClick = onOpenAllFilesAccessSettings,
                    )
                }
            }
        }

        ZivSettingsGroup(title = stringResource(R.string.settings_group_playback)) {
            SettingsNavigationRow(SettingsPage.GENERAL, stringResource(R.string.settings_general_summary), onOpenPage)
        }

        ZivSettingsGroup(title = stringResource(R.string.settings_group_media)) {
            SettingsNavigationRow(SettingsPage.VIDEO, stringResource(R.string.settings_video_summary), onOpenPage)
            ZivSettingsDivider()
            SettingsNavigationRow(SettingsPage.AUDIO, stringResource(R.string.settings_audio_summary), onOpenPage)
            ZivSettingsDivider()
            SettingsNavigationRow(SettingsPage.SUBTITLES, stringResource(R.string.settings_subtitles_summary), onOpenPage)
        }

        ZivSettingsGroup(title = stringResource(R.string.settings_group_data)) {
            SettingsNavigationRow(SettingsPage.DIAGNOSTICS, stringResource(R.string.settings_diagnostics_summary), onOpenPage)
            if (onClearPreviewCache != null) {
                ZivSettingsDivider()
                ZivSettingsNavigationRow(
                    title = stringResource(R.string.settings_clear_preview_cache),
                    detail = stringResource(R.string.settings_clear_preview_cache_summary),
                    icon = ZivPlaybackIcon.DELETE,
                    onClick = onClearPreviewCache,
                )
            }
            ZivSettingsDivider()
            SettingsNavigationRow(SettingsPage.ABOUT, stringResource(R.string.settings_about_summary), onOpenPage)
        }

        Spacer(Modifier.height(4.dp))
        ZivSecondaryButton(
            text = stringResource(R.string.settings_reset),
            onClick = { confirmReset = true },
            modifier = Modifier.fillMaxWidth(),
            destructive = true,
        )
    }

    if (confirmReset) {
        ZivConfirmDialog(
            title = stringResource(R.string.settings_reset_confirm_title),
            message = stringResource(R.string.settings_reset_confirm_message),
            confirmText = stringResource(R.string.option_reset),
            cancelText = stringResource(R.string.settings_cancel),
            destructive = true,
            onConfirm = {
                confirmReset = false
                onReset()
            },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
fun SettingsDetailScreen(
    page: SettingsPage,
    value: PlayerPreferences,
    resources: List<PlaybackResource>,
    message: String?,
    busy: Boolean,
    onUpdate: ((PlayerPreferences) -> PlayerPreferences) -> Unit,
    onImport: (PlaybackResourceKind) -> Unit,
    onImportFolder: (PlaybackResourceKind) -> Unit = {},
    onDelete: (PlaybackResource) -> Unit,
    onBack: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit = {},
    supportsAllFilesAccess: Boolean = false,
    allFilesAccessGranted: Boolean = false,
    onOpenAllFilesAccessSettings: (() -> Unit)? = null,
) {
    val options = value.options
    var activePicker by remember { mutableStateOf<SettingsPicker?>(null) }

    ZivScreen(
        title = stringResource(page.title),
        leading = {
            ZivLibraryIconButton(ZivPlaybackIcon.BACK, stringResource(R.string.settings_back), onBack)
        },
    ) {
        message?.let { ZivStatusText(it) }
        when (page) {
            SettingsPage.GENERAL -> {
                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_theme),
                    footer = stringResource(R.string.settings_navigation_style_hint),
                ) {
                    ZivSegmentedRow(
                        title = stringResource(R.string.settings_appearance),
                        options = listOf(
                            AppearanceMode.SYSTEM to stringResource(R.string.option_system),
                            AppearanceMode.LIGHT to stringResource(R.string.option_light),
                            AppearanceMode.DARK to stringResource(R.string.option_dark),
                        ),
                        selected = value.appearance,
                        onSelect = { selected -> onUpdate { it.copy(appearance = selected) } },
                    )
                    ZivSettingsDivider()
                    ZivSegmentedRow(
                        title = stringResource(R.string.settings_navigation_style),
                        options = listOf(
                            NavigationStyle.LIQUID_GLASS to stringResource(R.string.option_navigation_glass),
                            NavigationStyle.SIMPLE to stringResource(R.string.option_navigation_simple),
                        ),
                        selected = value.navigationStyle,
                        onSelect = { selected -> onUpdate { it.copy(navigationStyle = selected) } },
                    )
                }

                ZivSettingsGroup(title = stringResource(R.string.settings_section_behavior)) {
                    ZivToggleRow(
                        title = stringResource(R.string.settings_resume),
                        checked = value.resumePlayback,
                        onCheckedChange = { selected -> onUpdate { it.copy(resumePlayback = selected) } },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_background),
                        checked = value.backgroundPlayback,
                        onCheckedChange = { selected -> onUpdate { it.copy(backgroundPlayback = selected) } },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_screen_on),
                        checked = value.keepScreenOn,
                        onCheckedChange = { selected -> onUpdate { it.copy(keepScreenOn = selected) } },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_auto_pip),
                        checked = value.autoPictureInPicture,
                        onCheckedChange = { selected -> onUpdate { it.copy(autoPictureInPicture = selected) } },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_tracks),
                        checked = value.rememberTrackSelection,
                        onCheckedChange = { selected -> onUpdate { it.copy(rememberTrackSelection = selected) } },
                    )
                }

                ZivSettingsGroup(title = stringResource(R.string.settings_section_defaults)) {
                    ZivSettingsSelectRow(
                        title = stringResource(R.string.settings_speed),
                        value = formatSpeedPermille(value.defaultPlaybackRate.value),
                        onClick = { activePicker = SettingsPicker.PLAYBACK_SPEED },
                    )
                    ZivSettingsDivider()
                    ZivSettingsSelectRow(
                        title = stringResource(R.string.settings_seek),
                        value = "${value.seekStepSeconds} s",
                        onClick = { activePicker = SettingsPicker.SEEK_STEP },
                    )
                }
            }

            SettingsPage.VIDEO -> {
                ZivSettingsGroup(title = stringResource(R.string.settings_section_display)) {
                    ZivSegmentedRow(
                        title = stringResource(R.string.settings_fit),
                        options = listOf(
                            VideoFit.FIT to stringResource(R.string.option_fit),
                            VideoFit.FILL to stringResource(R.string.option_fill),
                            VideoFit.STRETCH to stringResource(R.string.option_stretch),
                        ),
                        selected = options.videoFit,
                        onSelect = { selected -> onUpdate { it.copy(options = it.options.copy(videoFit = selected)) } },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_match_frame_rate),
                        checked = options.matchFrameRate,
                        onCheckedChange = { enabled ->
                            onUpdate { it.copy(options = it.options.copy(matchFrameRate = enabled)) }
                        },
                        detail = stringResource(R.string.settings_match_frame_rate_hint),
                    )
                }

                ZivSettingsGroup(title = stringResource(R.string.settings_section_decoding)) {
                    ZivSegmentedRow(
                        title = stringResource(R.string.settings_decoder),
                        options = listOf(
                            DecoderMode.AUTOMATIC to stringResource(R.string.option_auto),
                            DecoderMode.SOFTWARE to stringResource(R.string.option_software),
                        ),
                        selected = options.decoder,
                        onSelect = { selected -> onUpdate { it.copy(options = it.options.copy(decoder = selected)) } },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_decoder_fallback),
                        checked = options.decoderFallback,
                        onCheckedChange = { enabled ->
                            onUpdate { it.copy(options = it.options.copy(decoderFallback = enabled)) }
                        },
                        detail = stringResource(R.string.settings_decoder_fallback_hint),
                    )
                    ZivSettingsDivider()
                    ZivSettingsSelectRow(
                        title = stringResource(R.string.settings_cache),
                        value = "${options.cacheSizeMiB} MiB",
                        onClick = { activePicker = SettingsPicker.CACHE_SIZE },
                    )
                }
            }

            SettingsPage.AUDIO -> {
                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_audio_track),
                    footer = stringResource(R.string.settings_language_hint),
                ) {
                    ZivSettingsSelectRow(
                        title = stringResource(R.string.settings_audio_language),
                        value = languageLabel(options.preferredAudioLanguage),
                        onClick = { activePicker = SettingsPicker.AUDIO_LANGUAGE },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_skip_silence),
                        checked = options.skipSilence,
                        onCheckedChange = { enabled ->
                            onUpdate { it.copy(options = it.options.copy(skipSilence = enabled)) }
                        },
                        detail = stringResource(R.string.settings_skip_silence_hint),
                        enabled = options.audioDelayMs == 0,
                    )
                }

                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_audio_sync),
                    footer = stringResource(R.string.settings_audio_delay_hint),
                ) {
                    SettingSliderRow(
                        title = stringResource(R.string.settings_audio_delay),
                        value = options.audioDelayMs,
                        range = -10000..10000,
                        step = 50,
                        coarseStep = 500,
                        suffix = "ms",
                        resetValue = 0,
                        onChanged = { changed ->
                            onUpdate { it.copy(options = it.options.copy(audioDelayMs = changed)) }
                        },
                    )
                }
            }

            SettingsPage.SUBTITLES -> {
                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_sub_style),
                    footer = stringResource(R.string.settings_sub_ass_scope_hint),
                ) {
                    SubtitleStylePreviewCard(options)
                    ZivSettingsDivider()
                    ZivSegmentedRow(
                        title = stringResource(R.string.settings_sub_color),
                        options = listOf(
                            SubtitleColor.WHITE to stringResource(R.string.option_white),
                            SubtitleColor.YELLOW to stringResource(R.string.option_yellow),
                            SubtitleColor.GREEN to stringResource(R.string.option_green),
                        ),
                        selected = options.subtitleColor,
                        onSelect = { selected ->
                            onUpdate { it.copy(options = it.options.copy(subtitleColor = selected)) }
                        },
                    )
                    ZivSettingsDivider()
                    SettingSliderRow(
                        title = stringResource(R.string.settings_sub_border),
                        value = options.subtitleBorderSize,
                        range = 0..6,
                        step = 1,
                        suffix = "px",
                        resetValue = 3,
                        collapsible = true,
                        onChanged = { changed ->
                            onUpdate { it.copy(options = it.options.copy(subtitleBorderSize = changed)) }
                        },
                    )
                    ZivSettingsDivider()
                    SettingSliderRow(
                        title = stringResource(R.string.settings_sub_scale),
                        value = options.subtitleScalePercent,
                        range = 50..300,
                        step = 5,
                        suffix = "%",
                        resetValue = 100,
                        collapsible = true,
                        onChanged = { changed ->
                            onUpdate { it.copy(options = it.options.copy(subtitleScalePercent = changed)) }
                        },
                    )
                    ZivSettingsDivider()
                    SettingSliderRow(
                        title = stringResource(R.string.settings_sub_position),
                        value = options.subtitlePositionPercent,
                        range = 0..100,
                        step = 1,
                        suffix = "%",
                        resetValue = 100,
                        collapsible = true,
                        onChanged = { changed ->
                            onUpdate { it.copy(options = it.options.copy(subtitlePositionPercent = changed)) }
                        },
                    )
                    ZivSettingsDivider()
                    ZivToggleRow(
                        title = stringResource(R.string.settings_sub_override),
                        checked = options.overrideStyledSubtitles,
                        onCheckedChange = { selected ->
                            onUpdate { it.copy(options = it.options.copy(overrideStyledSubtitles = selected)) }
                        },
                        detail = stringResource(R.string.settings_sub_override_hint),
                    )
                }

                val fonts = resources.filter { it.kind == PlaybackResourceKind.FONT }
                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_font_select),
                    footer = stringResource(
                        R.string.settings_font_current,
                        options.subtitleFontFamily ?: stringResource(R.string.option_default),
                    ),
                ) {
                    FontChoiceRow(
                        title = stringResource(R.string.settings_font_default),
                        detail = stringResource(R.string.option_default),
                        selected = options.subtitleFont == null,
                        onSelect = {
                            onUpdate { it.copy(options = it.options.copy(subtitleFont = null, subtitleFontFamily = null)) }
                        },
                    )
                    fonts.forEach { font ->
                        ZivSettingsDivider()
                        val safeFamily = font.fontFamily?.trim()?.takeIf {
                            it.isNotBlank() && it.length <= 160 && it.none(Char::isISOControl)
                        } ?: font.title.trim().filterNot(Char::isISOControl).take(160).ifBlank { font.id.value }
                        FontChoiceRow(
                            title = font.fontFamily ?: font.title,
                            detail = "${font.title} · ${maxOf(1L, font.sizeBytes / 1024)} KiB",
                            selected = font.id == options.subtitleFont,
                            onSelect = {
                                onUpdate {
                                    it.copy(options = it.options.copy(subtitleFont = font.id, subtitleFontFamily = safeFamily))
                                }
                            },
                            onDelete = if (!busy) ({ onDelete(font) }) else null,
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ZivSecondaryButton(
                        text = stringResource(R.string.settings_import_font),
                        onClick = { onImport(PlaybackResourceKind.FONT) },
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                    )
                    ZivSecondaryButton(
                        text = stringResource(R.string.settings_import_font_folder),
                        onClick = { onImportFolder(PlaybackResourceKind.FONT) },
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                    )
                }

                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_sub_sync),
                    footer = stringResource(R.string.settings_language_hint),
                ) {
                    ZivSettingsSelectRow(
                        title = stringResource(R.string.settings_sub_language),
                        value = languageLabel(options.preferredSubtitleLanguage),
                        onClick = { activePicker = SettingsPicker.SUBTITLE_LANGUAGE },
                    )
                    ZivSettingsDivider()
                    SettingSliderRow(
                        title = stringResource(R.string.settings_sub_delay),
                        value = options.subtitleDelayMs,
                        range = -60000..60000,
                        step = 100,
                        suffix = "ms",
                        resetValue = 0,
                        detail = stringResource(R.string.settings_sub_delay_hint),
                        collapsible = true,
                        onChanged = { changed ->
                            onUpdate { it.copy(options = it.options.copy(subtitleDelayMs = changed)) }
                        },
                    )
                }

                if (supportsAllFilesAccess && onOpenAllFilesAccessSettings != null) {
                    ZivSettingsGroup(
                        title = stringResource(R.string.settings_section_local_subtitles),
                        footer = stringResource(R.string.settings_all_files_access_hint),
                    ) {
                        ZivSettingsSelectRow(
                            title = stringResource(R.string.settings_all_files_access),
                            value = stringResource(
                                if (allFilesAccessGranted) R.string.settings_permission_granted
                                else R.string.settings_permission_not_granted,
                            ),
                            onClick = onOpenAllFilesAccessSettings,
                        )
                    }
                }

                val subtitleCopies = resources.filter { it.kind == PlaybackResourceKind.SUBTITLE }
                ZivSettingsGroup(
                    title = stringResource(R.string.settings_section_sub_cache),
                    footer = stringResource(R.string.settings_resource_hint),
                ) {
                    if (subtitleCopies.isEmpty()) {
                        ZivText(
                            text = stringResource(R.string.settings_resource_empty),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            secondary = true,
                        )
                    } else {
                        subtitleCopies.forEachIndexed { index, resource ->
                            if (index > 0) ZivSettingsDivider()
                            ResourceItemRow(
                                resource = resource,
                                busy = busy,
                                onDelete = { onDelete(resource) },
                            )
                        }
                    }
                }
            }

            SettingsPage.DIAGNOSTICS -> error("Diagnostics uses DiagnosticsScreen")
            SettingsPage.ABOUT -> error("About uses AboutScreen")
        }
    }

    activePicker?.let { picker ->
        when (picker) {
            SettingsPicker.PLAYBACK_SPEED -> {
                val speeds = listOf(500, 750, 1000, 1250, 1500, 2000, 3000, 4000)
                ZivLibraryDialog(stringResource(R.string.settings_speed), { activePicker = null }) {
                    speeds.forEach { permille ->
                        ZivLibraryMenuItem(
                            label = formatSpeedPermille(permille),
                            selected = value.defaultPlaybackRate.value == permille,
                            onClick = {
                                onUpdate { it.copy(defaultPlaybackRate = PlaybackRatePermille(permille)) }
                                activePicker = null
                            },
                        )
                    }
                }
            }

            SettingsPicker.SEEK_STEP -> {
                val steps = listOf(5, 10, 15, 30, 60)
                ZivLibraryDialog(stringResource(R.string.settings_seek), { activePicker = null }) {
                    steps.forEach { step ->
                        ZivLibraryMenuItem(
                            label = "$step s",
                            selected = value.seekStepSeconds == step,
                            onClick = {
                                onUpdate { it.copy(seekStepSeconds = step) }
                                activePicker = null
                            },
                        )
                    }
                }
            }

            SettingsPicker.CACHE_SIZE -> {
                val sizes = listOf(16, 32, 64, 128, 256, 512)
                ZivLibraryDialog(stringResource(R.string.settings_cache), { activePicker = null }) {
                    sizes.forEach { size ->
                        ZivLibraryMenuItem(
                            label = "$size MiB",
                            selected = options.cacheSizeMiB == size,
                            onClick = {
                                onUpdate { it.copy(options = it.options.copy(cacheSizeMiB = size)) }
                                activePicker = null
                            },
                        )
                    }
                }
            }

            SettingsPicker.AUDIO_LANGUAGE -> {
                ZivLibraryDialog(stringResource(R.string.settings_audio_language), { activePicker = null }) {
                    TrackLanguage.entries.forEach { language ->
                        ZivLibraryMenuItem(
                            label = languageLabel(language),
                            selected = options.preferredAudioLanguage == language,
                            onClick = {
                                onUpdate { it.copy(options = it.options.copy(preferredAudioLanguage = language)) }
                                activePicker = null
                            },
                        )
                    }
                }
            }

            SettingsPicker.SUBTITLE_LANGUAGE -> {
                ZivLibraryDialog(stringResource(R.string.settings_sub_language), { activePicker = null }) {
                    TrackLanguage.entries.forEach { language ->
                        ZivLibraryMenuItem(
                            label = languageLabel(language),
                            selected = options.preferredSubtitleLanguage == language,
                            onClick = {
                                onUpdate { it.copy(options = it.options.copy(preferredSubtitleLanguage = language)) }
                                activePicker = null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavigationRow(page: SettingsPage, detail: String, onOpenPage: (SettingsPage) -> Unit) {
    ZivSettingsNavigationRow(
        title = stringResource(page.title),
        detail = detail,
        icon = page.icon,
        modifier = Modifier.testTag("settings_open_${page.name}"),
        onClick = { onOpenPage(page) },
    )
}

@Composable
private fun SubtitleStylePreviewCard(options: PlaybackOptions) {
    val textColor = when (options.subtitleColor) {
        SubtitleColor.WHITE -> Color.White
        SubtitleColor.YELLOW -> Color(0xFFFFEB3B)
        SubtitleColor.GREEN -> Color(0xFF66FF66)
    }
    ZivSubtitlePreviewBox(
        text = stringResource(R.string.settings_sub_preview_sample),
        textColor = textColor,
        scalePercent = options.subtitleScalePercent,
        positionPercent = options.subtitlePositionPercent,
        hasBorder = options.subtitleBorderSize > 0,
    )
}

@Composable
private fun FontChoiceRow(
    title: String,
    detail: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    ZivFontChoiceRow(
        title = title,
        detail = detail,
        selected = selected,
        onSelect = onSelect,
        deleteDescription = stringResource(R.string.settings_delete_copy),
        onDelete = onDelete,
    )
}

@Composable
private fun ResourceItemRow(
    resource: PlaybackResource,
    busy: Boolean,
    onDelete: () -> Unit,
) {
    val kindName = stringResource(
        when (resource.kind) {
            PlaybackResourceKind.FONT -> R.string.settings_resource_kind_font
            PlaybackResourceKind.SUBTITLE -> R.string.settings_resource_kind_subtitle
            PlaybackResourceKind.SHADER -> R.string.settings_resource_kind_shader
        },
    )
    ZivResourceRow(
        title = resource.title,
        detail = "$kindName · ${maxOf(1L, resource.sizeBytes / 1024)} KiB",
        icon = ZivPlaybackIcon.SUBTITLES,
        deleteDescription = stringResource(R.string.settings_delete_copy),
        enabled = !busy,
        onDelete = onDelete,
    )
}

@Composable
private fun SettingSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    suffix: String,
    resetValue: Int = 0,
    coarseStep: Int? = null,
    detail: String? = null,
    collapsible: Boolean = false,
    onChanged: (Int) -> Unit,
) {
    var draft by remember(value) { mutableIntStateOf(value) }
    val resetLabel = stringResource(R.string.option_reset)
    val signedText = if (range.first < 0 && draft > 0) "+$draft $suffix" else "$draft $suffix"
    val actions = buildList<Pair<String, () -> Unit>> {
        if (coarseStep != null) {
            val coarseLabel = if (coarseStep >= 1000 && suffix == "ms") "${coarseStep / 1000}s" else "$coarseStep"
            add("−$coarseLabel" to { onChanged((value - coarseStep).coerceIn(range)) })
        }
        add("−$step" to { onChanged((value - step).coerceIn(range)) })
        add(resetLabel to { onChanged(resetValue) })
        add("+$step" to { onChanged((value + step).coerceIn(range)) })
        if (coarseStep != null) {
            val coarseLabel = if (coarseStep >= 1000 && suffix == "ms") "${coarseStep / 1000}s" else "$coarseStep"
            add("+$coarseLabel" to { onChanged((value + coarseStep).coerceIn(range)) })
        }
    }
    ZivSettingsSliderCard(
        title = title,
        valueText = signedText,
        value = draft.toFloat(),
        onValueChange = { draft = ((it / step).roundToInt() * step).coerceIn(range) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        onValueChangeFinished = { onChanged(draft) },
        detail = detail,
        quickActions = actions,
        collapsible = collapsible,
    )
}

private fun formatSpeedPermille(permille: Int): String {
    val speed = permille / 1000f
    return if (permille % 1000 == 0) "${permille / 1000}.0×"
    else if (permille % 100 == 0) String.format(Locale.US, "%.1f×", speed)
    else String.format(Locale.US, "%.2f×", speed)
}

@Composable
private fun languageLabel(language: TrackLanguage): String =
    if (language == TrackLanguage.MEDIA_DEFAULT) stringResource(R.string.option_media_default)
    else Locale.forLanguageTag(language.tag).getDisplayLanguage(LocalLocale.current.platformLocale)
