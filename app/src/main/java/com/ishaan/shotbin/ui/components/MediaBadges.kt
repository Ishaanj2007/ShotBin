package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.TimerMonoStyle

/**
 * Reusable media preview with graceful missing-thumbnail placeholder.
 */
@Composable
fun MediaPreview(
    contentUri: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    contentScale: ContentScale = ContentScale.Crop,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Image,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(28.dp)
        )
        AsyncImage(
            model = contentUri,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Adaptive full-media preview used by Swipe mode and Detail sheets.
 * Dynamically adapts its frame to the decoded image's intrinsic aspect ratio and always uses
 * ContentScale.Fit so portrait, landscape, square, and tall screenshots render cleanly
 * without stretching, forced 16:10 cropping, or excessive side letterboxing.
 */
@Composable
fun AdaptiveMediaPreview(
    contentUri: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    fillAvailableSpace: Boolean = false,
    aspectRatioOverride: Float? = null,
    minHeight: Dp = 180.dp,
    maxHeight: Dp = 420.dp,
    previewTag: String = "adaptive_media_preview"
) {
    var measuredAspectRatio by remember(contentUri) { mutableStateOf<Float?>(null) }
    val effectiveRatio = aspectRatioOverride?.takeIf { it > 0f } ?: measuredAspectRatio

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val availWidth = maxWidth
        val boundedMaxHeight = if (constraints.hasBoundedHeight) {
            minOf(maxHeight, this.maxHeight)
        } else {
            maxHeight
        }

        val frameModifier = if (effectiveRatio != null) {
            if (fillAvailableSpace && constraints.hasBoundedHeight) {
                val widthAtMaxHeight = this.maxHeight * effectiveRatio
                val fittedWidth = minOf(availWidth, widthAtMaxHeight)
                val fittedHeight = (fittedWidth / effectiveRatio).coerceAtMost(this.maxHeight)
                Modifier.size(width = fittedWidth, height = fittedHeight)
            } else if (effectiveRatio >= 1f) {
                val fittedHeight = (availWidth / effectiveRatio).coerceIn(120.dp, boundedMaxHeight)
                val fittedWidth = minOf(availWidth, fittedHeight * effectiveRatio)
                Modifier.size(width = fittedWidth, height = fittedHeight)
            } else {
                val idealHeight = (availWidth / effectiveRatio).coerceIn(minHeight, boundedMaxHeight)
                val fittedWidth = minOf(availWidth, idealHeight * effectiveRatio)
                val fittedHeight = (fittedWidth / effectiveRatio).coerceAtMost(boundedMaxHeight)
                Modifier.size(width = fittedWidth, height = fittedHeight)
            }
        } else {
            if (fillAvailableSpace) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight, max = minOf(240.dp, boundedMaxHeight))
            }
        }

        Box(
            modifier = frameModifier
                .clip(shape)
                .background(containerColor)
                .testTag(previewTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(34.dp)
            )
            AsyncImage(
                model = contentUri,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                onSuccess = { success ->
                    val intrinsic = success.painter.intrinsicSize
                    if (intrinsic.width.isFinite() &&
                        intrinsic.height.isFinite() &&
                        intrinsic.width > 0f &&
                        intrinsic.height > 0f
                    ) {
                        measuredAspectRatio = (intrinsic.width / intrinsic.height).coerceIn(0.25f, 4f)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Reusable tabular-mono timer badge for active countdowns.
 */
@Composable
fun MediaTimerBadge(
    remainingMillis: Long,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    highContrastOverlay: Boolean = false
) {
    val semantic = LocalShotBinColors.current
    val containerColor = if (highContrastOverlay) {
        MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f)
    } else {
        semantic.timerContainer
    }
    val contentColor = if (highContrastOverlay) {
        Color.White
    } else {
        semantic.onTimerContainer
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 9.dp,
                vertical = if (compact) 2.5.dp else 3.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (compact) 11.dp else 13.dp)
            )
            Text(
                text = if (compact) {
                    formatCompactCountdown(remainingMillis)
                } else {
                    "Scheduled · ${formatMediaCountdown(remainingMillis)}"
                },
                style = if (compact) {
                    TimerMonoStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize)
                } else {
                    TimerMonoStyle
                },
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Reusable Material 3 lifecycle status chip responding to active ColorScheme.
 */
@Composable
fun MediaStatusChip(
    item: MediaItemUiModel,
    nowMillis: Long,
    modifier: Modifier = Modifier
) {
    if (item.lifecycleState == LifecycleState.TIMED && item.expiresAtMillis != null) {
        val remaining = (item.expiresAtMillis - nowMillis).coerceAtLeast(0L)
        MediaTimerBadge(remainingMillis = remaining, modifier = modifier)
        return
    }

    val semantic = LocalShotBinColors.current
    val style = when (item.lifecycleState) {
        LifecycleState.PENDING_DECISION -> ChipStyle(
            container = MaterialTheme.colorScheme.surfaceContainerHighest,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = Icons.Rounded.HourglassTop,
            label = "Needs review"
        )
        LifecycleState.KEPT -> ChipStyle(
            container = semantic.keptContainer,
            content = semantic.onKeptContainer,
            icon = Icons.Rounded.CheckCircle,
            label = "Saved"
        )
        LifecycleState.IN_APP_TRASH -> {
            val label = when (item.deletionState) {
                DeletionState.CANCELLED_BY_USER -> "Cancelled · still in Gallery"
                DeletionState.FAILED_PERMANENT -> "Removal failed · still in Gallery"
                else -> "Ready for removal · still in Gallery"
            }
            val icon = if (item.deletionState == DeletionState.FAILED_PERMANENT) {
                Icons.Rounded.ErrorOutline
            } else {
                Icons.Rounded.DeleteOutline
            }
            ChipStyle(
                container = semantic.expiredContainer,
                content = semantic.onExpiredContainer,
                icon = icon,
                label = label
            )
        }
        LifecycleState.DELETED -> {
            val isRecoverable = item.deletionState == DeletionState.TRASHED_RECOVERABLE
            ChipStyle(
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
                icon = Icons.Rounded.RestoreFromTrash,
                label = if (isRecoverable) "In Android Trash" else "Permanently removed"
            )
        }
        LifecycleState.REMOVED_EXTERNALLY -> ChipStyle(
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = Icons.Rounded.DeleteOutline,
            label = "Removed outside ShotBin"
        )
        LifecycleState.EXPIRED -> ChipStyle(
            container = semantic.expiredContainer,
            content = semantic.onExpiredContainer,
            icon = Icons.Rounded.WarningAmber,
            label = "Ready for removal · still in Gallery"
        )
        else -> ChipStyle(
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = Icons.Rounded.CheckCircle,
            label = "Needs review"
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = style.container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = style.icon,
                contentDescription = null,
                tint = style.content,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = style.label,
                style = MaterialTheme.typography.labelSmall,
                color = style.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class ChipStyle(
    val container: Color,
    val content: Color,
    val icon: ImageVector,
    val label: String
)
