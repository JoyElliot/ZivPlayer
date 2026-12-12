// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ContinueWatchingCardShape = ZivSmoothRoundedShape(18.dp)
private val VideoGridCardShape = ZivSmoothRoundedShape(20.dp)

@Composable
fun ZivSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

@Composable
fun ZivSelectionCheckBadge(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier
            .size(22.dp)
            .clip(ZivShapes.Capsule)
            .background(if (selected) colors.primary else Color(0x99121620))
            .border(1.5.dp, if (selected) colors.primary else Color.White.copy(alpha = 0.85f), ZivShapes.Capsule),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            ZivPlaybackGlyph(ZivPlaybackIcon.CHECK, Modifier.size(13.dp), color = colors.onPrimary)
        }
    }
}

@Composable
fun ZivVideoThumbnailFrame(
    durationText: String?,
    watchProgress: Float?,
    completed: Boolean,
    modifier: Modifier = Modifier,
    resolutionBadge: String? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    thumbnail: (@Composable (Modifier) -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier
            .clip(ZivShapes.Small)
            .background(colors.surfaceVariant),
    ) {
        if (thumbnail != null) {
            thumbnail(Modifier.fillMaxSize())
        } else {
            ZivLibraryTile(ZivPlaybackIcon.PLAY, Modifier.fillMaxSize(), cornerRadius = 14.dp)
        }
        val showBottomScrim = durationText != null || completed || (watchProgress != null && watchProgress > 0.02f)
        if (showBottomScrim) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)))),
            )
        }
        if (resolutionBadge != null) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(ZivShapes.Capsule)
                    .background(Color(0xC00D111A))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = resolutionBadge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        if (durationText != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = if (completed || (watchProgress != null && watchProgress > 0.02f)) 7.dp else 5.dp)
                    .clip(ZivShapes.Capsule)
                    .background(Color(0xCC0D111A))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = durationText,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        val progressFill = when {
            completed -> 1f
            watchProgress != null && watchProgress > 0.02f -> watchProgress.coerceIn(0.02f, 1f)
            else -> null
        }
        if (progressFill != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .background(Color.White.copy(alpha = 0.28f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressFill)
                        .background(if (completed) Color(0xFF4CD964) else colors.primary),
                )
            }
        }
        AnimatedVisibility(
            visible = selectionMode,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            enter = fadeIn(tween(140)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.7f),
            exit = fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.7f),
        ) {
            ZivSelectionCheckBadge(selected)
        }
    }
}

@Composable
fun ZivContinueWatchingCard(
    title: String,
    subtitle: String,
    durationText: String?,
    watchProgress: Float?,
    completed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: (@Composable (Modifier) -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val cardShape = ContinueWatchingCardShape
    Row(
        modifier
            .width(236.dp)
            .zivPressScale(interaction, pressedScale = 0.97f)
            .clip(cardShape)
            .background(colors.surfaceContainer)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ZivVideoThumbnailFrame(
            durationText = durationText,
            watchProgress = watchProgress,
            completed = completed,
            modifier = Modifier.size(width = 92.dp, height = 52.dp),
            thumbnail = thumbnail,
        )
        Column(
            Modifier.weight(1f).padding(end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                color = colors.onBackground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = colors.onSurfaceVariantSummary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ZivVideoGridCard(
    title: String,
    detail: String,
    durationText: String?,
    resolutionBadge: String?,
    watchProgress: Float?,
    completed: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    moreDescription: String,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: (@Composable (Modifier) -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val cardShape = VideoGridCardShape
    Column(
        modifier
            .zivPressScale(interaction, pressedScale = 0.97f, enabled = enabled)
            .semantics { this.selected = selected }
            .clip(cardShape)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.surfaceContainer)
            .then(
                if (selected) Modifier.border(1.5.dp, colors.primary.copy(alpha = 0.45f), cardShape)
                else Modifier,
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ZivVideoThumbnailFrame(
            durationText = durationText,
            watchProgress = watchProgress,
            completed = completed,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            resolutionBadge = resolutionBadge,
            selectionMode = selectionMode,
            selected = selected,
            thumbnail = thumbnail,
        )
        Column(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = if (selected) colors.primary else colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = detail,
                    modifier = Modifier.weight(1f),
                    color = colors.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!selectionMode) {
                    ZivLibraryIconButton(
                        ZivPlaybackIcon.MORE,
                        moreDescription,
                        onMore,
                        enabled = enabled,
                    )
                }
            }
        }
    }
}

@Composable
fun ZivSelectionActionDock(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(ZivShapes.Sheet)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outline.copy(alpha = 0.22f), ZivShapes.Sheet)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun RowScope.ZivSelectionDockButton(
    icon: ZivPlaybackIcon,
    label: String,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tint = when {
        !enabled -> colors.onSurfaceVariantSummary.copy(alpha = 0.4f)
        destructive -> Color(0xFFE5484D)
        else -> colors.onBackground
    }
    Column(
        Modifier
            .weight(1f)
            .zivPressScale(interaction, pressedScale = 0.92f, enabled = enabled)
            .clip(ZivShapes.Medium)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ZivPlaybackGlyph(icon, Modifier.size(20.dp), enabled = enabled, color = tint)
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
