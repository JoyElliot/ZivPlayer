// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ZivScreen(
    title: String,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    ZivLibrarySurface(modifier.fillMaxSize().windowInsetsPadding(ZivInsets.safeDrawing)) {
        ZivPageHeader(title, leading = leading, actions = actions)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(2.dp))
            content()
            Spacer(Modifier.height(bottomPadding + 16.dp))
        }
    }
}

@Composable
fun ZivPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .zivPressScale(interaction, pressedScale = 0.96f, enabled = enabled)
            .heightIn(min = 48.dp)
            .clip(ZivShapes.Capsule)
            .background(colors.primary.copy(alpha = if (enabled) 1f else 0.3f))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = colors.onPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
fun ZivSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val danger = Color(0xFFE53935)
    val bg = if (destructive) danger.copy(alpha = if (enabled) 0.12f else 0.05f)
    else colors.surfaceContainer.copy(alpha = if (enabled) 1f else 0.5f)
    val fg = if (destructive) danger.copy(alpha = if (enabled) 1f else 0.4f)
    else colors.onBackground.copy(alpha = if (enabled) 1f else 0.4f)
    Box(
        modifier
            .zivPressScale(interaction, pressedScale = 0.96f, enabled = enabled)
            .heightIn(min = 48.dp)
            .clip(ZivShapes.Capsule)
            .background(bg)
            .border(1.dp, if (destructive) danger.copy(alpha = 0.22f) else colors.onBackground.copy(alpha = 0.08f), ZivShapes.Capsule)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
fun ZivCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = ZivShapes.Card
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .then(if (onClick != null) Modifier.zivPressScale(interaction, pressedScale = 0.98f) else Modifier)
            .fillMaxWidth()
            .clip(shape)
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .then(if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick) else Modifier),
        content = content,
    )
}

@Composable
fun ZivSettingsGroup(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        title?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp).semantics { heading() },
                color = colors.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ZivShapes.Card)
                .background(colors.surfaceContainer),
            content = content,
        )
        footer?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                modifier = Modifier.padding(horizontal = 12.dp),
                color = colors.onSurfaceVariantSummary,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
fun ZivSettingsDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.6.dp)
            .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.06f)),
    )
}

@Composable
fun ZivSettingsNavigationRow(
    title: String,
    detail: String? = null,
    value: String? = null,
    icon: ZivPlaybackIcon? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (icon != null) 70.dp else 58.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            ZivLibraryTile(icon)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = colors.onBackground.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            detail?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
            }
        }
        value?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.width(8.dp))
            Text(
                text = it,
                color = colors.onSurfaceVariantSummary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        ZivPlaybackGlyph(
            ZivPlaybackIcon.CHEVRON_RIGHT,
            Modifier.size(18.dp),
            enabled = enabled,
            color = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
fun ZivSettingsSelectRow(
    title: String,
    value: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = colors.onBackground.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            detail?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier
                .clip(ZivShapes.Capsule)
                .background(colors.primary.copy(alpha = if (enabled) 0.11f else 0.04f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                color = colors.primary.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ZivPlaybackGlyph(
                ZivPlaybackIcon.CHEVRON_RIGHT,
                Modifier.size(14.dp),
                enabled = enabled,
                color = colors.primary,
            )
        }
    }
}

@Composable
fun <T> ZivSegmentedRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    detail: String? = null,
    enabled: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = colors.onBackground.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            detail?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(ZivShapes.Capsule)
                .background(colors.onBackground.copy(alpha = 0.05f))
                .selectableGroup()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { (optionValue, label) ->
                val isSelected = optionValue == selected
                val emphasis by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0f,
                    animationSpec = ZivMotion.QuickSpring,
                    label = "segmented_option",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(ZivShapes.Capsule)
                        .background(colors.primary.copy(alpha = 0.16f * emphasis))
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(optionValue) },
                        )
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = lerp(colors.onSurfaceVariantSummary, colors.primary, emphasis.coerceIn(0f, 1f)),
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun ZivSettingsSliderCard(
    title: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: () -> Unit,
    detail: String? = null,
    quickActions: List<Pair<String, () -> Unit>> = emptyList(),
    collapsible: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    var expanded by rememberSaveable(collapsible) { mutableStateOf(!collapsible) }
    val chevronAngle by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 600f),
        label = "slider_expand",
    )
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(
                    if (collapsible) {
                        Modifier.clickable(role = Role.Button) { expanded = !expanded }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = colors.onBackground,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .clip(ZivShapes.Capsule)
                        .background(colors.primary.copy(alpha = 0.11f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = valueText,
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                if (collapsible) {
                    ZivPlaybackGlyph(
                        ZivPlaybackIcon.CHEVRON_RIGHT,
                        Modifier.size(18.dp).rotate(chevronAngle),
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }
        AnimatedVisibility(visible = !collapsible || expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ZivSlider(
                    value = value,
                    onValueChange = onValueChange,
                    valueRange = valueRange,
                    onValueChangeFinished = onValueChangeFinished,
                    stateDescription = "$title $valueText",
                )
                if (quickActions.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        quickActions.forEach { (label, action) ->
                            val interaction = remember { MutableInteractionSource() }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .zivPressScale(interaction, pressedScale = 0.94f)
                                    .heightIn(min = 38.dp)
                                    .clip(ZivShapes.Capsule)
                                    .background(colors.onBackground.copy(alpha = 0.06f))
                                    .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = action)
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    color = colors.onBackground,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                detail?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun ZivKeyValueRow(
    label: String,
    value: String,
    monospaceValue: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = colors.onSurfaceVariantSummary,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Text(
            text = value,
            color = colors.onBackground,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = if (monospaceValue) FontFamily.Monospace else FontFamily.Default,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
fun ZivConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    cancelText: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    ZivFloatingSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 20.dp)) {
            Text(title, color = colors.onBackground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(message, color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZivSecondaryButton(cancelText, onDismiss, Modifier.weight(1f))
                if (destructive) {
                    ZivSecondaryButton(confirmText, onConfirm, Modifier.weight(1f), destructive = true)
                } else {
                    ZivPrimaryButton(confirmText, onConfirm, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Smooth floating bottom sheet with spring entrance and swipe-down dismissal. */
@Composable
internal fun ZivFloatingSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dismissThresholdPx = with(LocalDensity.current) { 84.dp.toPx() }
    var entered by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = ZivMotion.StandardSpring,
        label = "floating_sheet_enter",
    )
    val settledDrag by animateFloatAsState(
        targetValue = if (dragging) dragOffsetPx else 0f,
        animationSpec = ZivMotion.QuickSpring,
        label = "floating_sheet_drag",
    )
    val effectiveDrag = if (dragging) dragOffsetPx else settledDrag

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.BottomCenter,
        ) {
            ZivLibrarySurface(
                Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .graphicsLayer {
                        val enterOffset = (1f - enterProgress) * 56.dp.toPx()
                        translationY = enterOffset + effectiveDrag
                        alpha = enterProgress.coerceIn(0f, 1f)
                        val s = 0.96f + 0.04f * enterProgress
                        scaleX = s
                        scaleY = s
                    }
                    .clip(ZivShapes.Sheet)
                    .border(1.dp, colors.onBackground.copy(alpha = 0.07f), ZivShapes.Sheet)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .pointerInput(dismissThresholdPx) {
                        detectVerticalDragGestures(
                            onDragStart = { dragging = true },
                            onVerticalDrag = { _, dragAmount ->
                                dragOffsetPx = (dragOffsetPx + dragAmount).coerceAtLeast(0f)
                            },
                            onDragEnd = {
                                val shouldDismiss = dragOffsetPx >= dismissThresholdPx
                                dragging = false
                                dragOffsetPx = 0f
                                if (shouldDismiss) onDismiss()
                            },
                            onDragCancel = {
                                dragging = false
                                dragOffsetPx = 0f
                            },
                        )
                    },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(colors.onBackground.copy(alpha = 0.16f)),
                    )
                }
                content()
            }
        }
    }
}

@Composable
fun ZivSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    stateDescription: String? = null,
) {
    val describedModifier = modifier.semantics {
        stateDescription?.let { this.stateDescription = it }
        if (!enabled) {
            disabled()
        }
    }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    ZivPlaybackSlider((value.coerceIn(valueRange) - valueRange.start) / span,
        { onValueChange(valueRange.start + it * span) }, { onValueChangeFinished?.invoke() },
        describedModifier.fillMaxWidth(), enabled, description = stateDescription.orEmpty(),
        trackColor = MiuixTheme.colorScheme.onBackground)
}

@Composable
fun ZivLinearProgress(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    LinearProgressIndicator(
        modifier = modifier.fillMaxWidth(),
        progress = progress.coerceIn(0f, 1f),
    )
}

@Composable
fun ZivLoadingIndicator(modifier: Modifier = Modifier) {
    CircularProgressIndicator(modifier = modifier)
}

@Composable
fun ZivText(
    text: String,
    modifier: Modifier = Modifier,
    secondary: Boolean = false,
) {
    Text(
        text = text,
        modifier = modifier,
        color = if (secondary) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onBackground,
        fontSize = if (secondary) 13.sp else 15.sp,
    )
}

@Composable
fun ZivStatusText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .clip(ZivShapes.Medium)
            .background(colors.primary.copy(alpha = 0.10f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
fun ZivToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    detail: String? = null,
    enabled: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val progress by animateFloatAsState(if (checked) 1f else 0f,
        spring(dampingRatio = 0.85f, stiffness = 600f), label = "toggle")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = colors.onBackground.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            detail?.let { Text(it, color = colors.onSurfaceVariantSummary, fontSize = 12.sp) }
        }
        Spacer(Modifier.width(12.dp))
        Canvas(Modifier.size(52.dp, 48.dp)) {
            val t = progress.coerceIn(0f, 1f)
            val track = lerp(colors.onBackground.copy(alpha = 0.15f), colors.primary, t)
            drawRoundRect(track.copy(alpha = track.alpha * if (enabled) 1f else 0.4f),
                Offset(2.dp.toPx(), 9.dp.toPx()), Size(48.dp.toPx(), 30.dp.toPx()), CornerRadius(15.dp.toPx()))
            drawCircle(Color.White.copy(alpha = if (enabled) 1f else 0.7f), 11.dp.toPx(),
                Offset((17 + 18 * t).dp.toPx(), 24.dp.toPx()))
        }
    }
}

@Composable
fun ZivTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}

/** A non-scrolling scaffold for virtualized lists owned by the feature. */
@Composable
fun ZivListScreen(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(modifier = modifier, topBar = { SmallTopAppBar(title = title) }) { padding ->
        content(Modifier.fillMaxSize().padding(padding))
    }
}

@Composable
fun ZivSubtitlePreviewBox(
    text: String,
    textColor: Color,
    scalePercent: Int,
    positionPercent: Int,
    hasBorder: Boolean,
) {
    val scale = (scalePercent / 100f).coerceIn(0.6f, 2.2f)
    val verticalBias = (positionPercent / 100f).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(14.dp)
            .height(116.dp)
            .clip(ZivShapes.Medium)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1A2230), Color(0xFF0E131B)),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.08f), ZivShapes.Medium)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val topSpace = ((1f - verticalBias) * 8f).coerceAtLeast(0.01f)
        val bottomSpace = (verticalBias * 8f).coerceAtLeast(0.01f)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(bottomSpace))
            Text(
                text = text,
                color = textColor,
                fontSize = (14f * scale).coerceIn(10f, 26f).sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = if (hasBorder) {
                    TextStyle(
                        shadow = Shadow(
                            color = Color.Black,
                            offset = Offset(2f, 2f),
                            blurRadius = 4f,
                        ),
                    )
                } else {
                    TextStyle.Default
                },
            )
            Spacer(Modifier.weight(topSpace))
        }
    }
}

@Composable
fun ZivFontChoiceRow(
    title: String,
    detail: String,
    selected: Boolean,
    onSelect: () -> Unit,
    deleteDescription: String = "",
    onDelete: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .semantics { this.selected = selected }
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(start = 16.dp, end = if (onDelete != null) 6.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = title,
                color = if (selected) colors.primary else colors.onBackground,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
            Text(
                text = detail,
                color = colors.onSurfaceVariantSummary,
                fontSize = 12.sp,
            )
        }
        if (selected) {
            ZivPlaybackGlyph(
                ZivPlaybackIcon.CHECK,
                Modifier.padding(horizontal = 8.dp).size(20.dp),
                color = colors.primary,
            )
        }
        onDelete?.let { deleteAction ->
            ZivLibraryIconButton(
                icon = ZivPlaybackIcon.DELETE,
                description = deleteDescription,
                onClick = deleteAction,
            )
        }
    }
}

@Composable
fun ZivResourceRow(
    title: String,
    detail: String,
    icon: ZivPlaybackIcon,
    deleteDescription: String,
    enabled: Boolean = true,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZivLibraryTile(icon)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 14.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                color = colors.onBackground,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                color = colors.onSurfaceVariantSummary,
                fontSize = 12.sp,
            )
        }
        ZivLibraryIconButton(
            icon = ZivPlaybackIcon.DELETE,
            description = deleteDescription,
            onClick = onDelete,
            enabled = enabled,
        )
    }
}
