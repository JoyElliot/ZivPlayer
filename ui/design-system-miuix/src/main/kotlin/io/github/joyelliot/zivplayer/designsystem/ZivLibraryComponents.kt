// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
fun ZivLibrarySurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.background(MiuixTheme.colorScheme.background), content = content)
}

@Composable
fun ZivLibraryText(
    text: String,
    modifier: Modifier = Modifier,
    secondary: Boolean = false,
    title: Boolean = false,
    maxLines: Int = 2,
) {
    Text(
        text,
        modifier,
        color = if (secondary) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onBackground,
        fontSize = if (title) 26.sp else if (secondary) 13.sp else 16.sp,
        fontWeight = if (title) FontWeight.Bold else FontWeight.Normal,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun ZivLibraryIconButton(
    icon: ZivPlaybackIcon,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    ZivPlaybackIconButton(icon, description, onClick, modifier, enabled, color = MiuixTheme.colorScheme.onBackground)
}

@Composable
fun ZivLibraryChip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val emphasis by animateFloatAsState(if (selected) 1f else 0f,
        ZivMotion.QuickSpring, label = "chip selection")
    Box(
        Modifier
            .zivPressScale(interaction, pressedScale = 0.94f)
            .clip(ZivShapes.Capsule)
            .background(lerp(colors.onBackground.copy(alpha = 0.055f), colors.primary.copy(alpha = 0.15f), emphasis))
            .selectable(selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .heightIn(min = 34.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = lerp(colors.onSurfaceVariantSummary, colors.primary, emphasis.coerceIn(0f, 1f)),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

val ZivLibraryRowGutter = 16.dp
private val LibraryRowShape = ZivSmoothRoundedShape(20.dp)

class ZivLibraryRowAnchor {
    var coordinates: LayoutCoordinates? = null
        internal set
}

class ZivLibraryRowExpansion(
    val source: ZivLibraryRowAnchor,
    val originalHeight: Int,
    val heightGrowth: Int,
    val progress: () -> Float,
    val corners: ZivWindowCorners,
    val leftInset: Int,
    val rightInset: Int,
    val spaceBelow: Int,
) {
    fun addedHeight() = (heightGrowth * progress()).roundToInt()
    fun addedLeft() = (leftInset * progress()).roundToInt()
    fun addedRight() = (rightInset * progress()).roundToInt()
}

val LocalZivLibraryRowAnchor = compositionLocalOf<ZivLibraryRowAnchor?> { null }
val LocalZivLibraryRowExpansion = compositionLocalOf<ZivLibraryRowExpansion?> { null }

/** Pauses cold thumbnail/cover background decodes while a directory transition is animating. */
val LocalZivPreviewDecodePaused = compositionLocalOf { false }

/** The row and its trailing action have separate touch targets and accessibility actions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ZivLibraryRow(
    title: String,
    detail: String?,
    icon: ZivPlaybackIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val shape = LibraryRowShape
    val interaction = remember { MutableInteractionSource() }
    val anchor = if (leading != null) remember { ZivLibraryRowAnchor() } else null
    val expansion = LocalZivLibraryRowExpansion.current?.takeIf { it.source === anchor }
    val gutter = if (expansion == null) Modifier.padding(horizontal = ZivLibraryRowGutter) else Modifier.layout { measurable, constraints ->
        val side = (ZivLibraryRowGutter.roundToPx() * (1f - expansion.progress())).roundToInt()
        val child = measurable.measure(constraints.offset(horizontal = -2 * side))
        layout(child.width + 2 * side, child.height) { child.place(side, 0) }
    }
    val surface = if (expansion == null) Modifier.clip(shape) else Modifier.graphicsLayer {
        val p = expansion.progress()
        val start = 20.dp.toPx()
        fun radius(end: Float) = start + (end - start) * p
        val corners = expansion.corners
        this.shape = ZivWindowCorners(radius(corners.topLeft), radius(corners.topRight),
            radius(corners.bottomRight), radius(corners.bottomLeft))
        clip = true
    }.drawWithContent {
        drawContent()
        drawRect(Color.Black, alpha = expansion.progress())
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .then(gutter)
            .then(if (anchor == null) Modifier else Modifier.onGloballyPositioned { anchor.coordinates = it })
            .then(if (expansion == null) Modifier.zivPressScale(interaction, pressedScale = 0.98f, enabled = enabled) else Modifier)
            .then(surface)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.surfaceContainer)
            .then(if (selected) Modifier.border(1.dp, colors.primary.copy(alpha = 0.28f), shape) else Modifier)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onClick,
                    )
                },
            )
            .then(if (expansion == null) Modifier else Modifier.layout { measurable, constraints ->
                val content = measurable.measure(constraints)
                val height = expansion.originalHeight + expansion.addedHeight()
                layout(content.width, height) { content.place(0, (height - content.height) / 2) }
            })
            .heightIn(min = 60.dp)
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            CompositionLocalProvider(LocalZivLibraryRowAnchor provides anchor) {
                leading()
            }
        } else ZivLibraryTile(icon)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                color = if (selected) colors.primary else colors.onBackground,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            detail?.takeIf { it.isNotBlank() }?.let { ZivLibraryText(it, secondary = true) }
        }
        trailing()
    }
}

@Composable
fun ZivEmptyState(
    icon: ZivPlaybackIcon,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(68.dp)
                .clip(ZivShapes.Card)
                .background(colors.primary.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            ZivPlaybackGlyph(icon, Modifier.size(30.dp), color = colors.primary.copy(alpha = 0.75f))
        }
        Text(
            text = message,
            color = colors.onSurfaceVariantSummary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        action?.invoke()
    }
}

@Composable
fun ZivLibraryDialog(
    title: String,
    onDismiss: () -> Unit,
    closeDescription: String = stringResource(R.string.ziv_close),
    content: @Composable ColumnScope.() -> Unit,
) {
    ZivFloatingSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            Row(
                Modifier.padding(start = 22.dp, top = 6.dp, end = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    color = MiuixTheme.colorScheme.onBackground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ZivLibraryIconButton(ZivPlaybackIcon.CLOSE, closeDescription, onDismiss)
            }
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                content = content,
            )
        }
    }
}

@Composable
fun ZivLibraryMenuItem(label: String, onClick: () -> Unit, selected: Boolean = false) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .zivPressScale(interaction, pressedScale = 0.98f)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(ZivShapes.Medium)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .heightIn(min = 50.dp)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (selected) colors.primary else colors.onBackground,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) {
            ZivPlaybackGlyph(ZivPlaybackIcon.CHECK, Modifier.size(20.dp), color = colors.primary)
        }
    }
}

@Composable
fun ZivScanningBanner(
    text: String,
    cancelDescription: String,
    onCancel: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(ZivShapes.Medium)
            .background(colors.primary.copy(alpha = 0.08f))
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZivLoadingIndicator(Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        ZivLibraryText(text, Modifier.weight(1f), secondary = true)
        ZivLibraryIconButton(ZivPlaybackIcon.CLOSE, cancelDescription, onCancel)
    }
}

@Composable
fun ZivPlayAllButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .zivPressScale(interaction, pressedScale = 0.94f, enabled = enabled)
            .clip(ZivShapes.Capsule)
            .background(colors.primary.copy(alpha = if (enabled) 0.12f else 0.04f))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .heightIn(min = 34.dp)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        ZivPlaybackGlyph(
            ZivPlaybackIcon.PLAY,
            Modifier.size(14.dp),
            enabled = enabled,
            color = colors.primary,
        )
        Text(
            text = label,
            color = colors.primary.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
