package com.ishaan.shotbin.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.ui.theme.LocalShotBinColors

/**
 * Mode B — Modern 3-column Android photo library tile.
 * The media preview dominates with minimal, unobtrusive status badges and
 * Google Photos-style selection inset animation when multi-select mode is active.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaGridItem(
    item: MediaItemUiModel,
    nowMillis: Long,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val imageScale by animateFloatAsState(
        targetValue = if (isSelected) 0.87f else 1f,
        label = "grid_selection_scale"
    )
    val tileShape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(tileShape)
            .background(
                if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("media_grid_item_${item.id}")
    ) {
        MediaPreview(
            contentUri = item.contentUri,
            contentDescription = item.displayName,
            shape = RoundedCornerShape(if (isSelected) 10.dp else 12.dp),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = imageScale
                    scaleY = imageScale
                }
        )

        // Minimal, unobtrusive status badge in bottom-end corner
        if (!isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            ) {
                when (item.lifecycleState) {
                    LifecycleState.TIMED -> {
                        val remaining = ((item.expiresAtMillis ?: nowMillis) - nowMillis).coerceAtLeast(0L)
                        MediaTimerBadge(
                            remainingMillis = remaining,
                            compact = true,
                            highContrastOverlay = true
                        )
                    }
                    LifecycleState.PENDING_DECISION -> {
                        GridStatusDot(
                            containerColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.62f),
                            iconColor = Color.White,
                            icon = Icons.Rounded.HourglassTop,
                            contentDescription = "Needs review"
                        )
                    }
                    LifecycleState.KEPT -> {
                        GridStatusDot(
                            containerColor = semantic.keptContainer.copy(alpha = 0.92f),
                            iconColor = semantic.onKeptContainer,
                            icon = Icons.Rounded.CheckCircle,
                            contentDescription = "Saved"
                        )
                    }
                    LifecycleState.IN_APP_TRASH -> {
                        GridStatusDot(
                            containerColor = semantic.expiredContainer.copy(alpha = 0.94f),
                            iconColor = semantic.onExpiredContainer,
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = "Ready for removal — still in Gallery"
                        )
                    }
                    LifecycleState.DELETED -> {
                        GridStatusDot(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                            iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            icon = Icons.Rounded.RestoreFromTrash,
                            contentDescription = "In Android Trash"
                        )
                    }
                    else -> Unit
                }
            }
        }

        // Selection indicator in top-start corner when multi-select is active
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
            ) {
                if (isSelected) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.9f)),
                        modifier = Modifier.size(24.dp)
                    ) {}
                }
            }
        }
    }
}

@Composable
private fun GridStatusDot(
    containerColor: Color,
    iconColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier.size(24.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconColor,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
