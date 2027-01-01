package com.ishaan.shotbin.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.ShotBinSemanticColors
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Pure positional evaluation for list-row horizontal swipes.
 * Requires horizontal displacement of at least 50% of the measured row width regardless of velocity.
 */
internal fun evaluateListSwipeAction(
    offsetX: Float,
    rowWidthPx: Int,
    enableStartToEnd: Boolean,
    enableEndToStart: Boolean,
    swipeRightAction: SwipeAction,
    swipeLeftAction: SwipeAction
): SwipeAction? {
    if (rowWidthPx <= 0) return null
    val thresholdPx = rowWidthPx * 0.5f
    return when {
        offsetX >= thresholdPx && enableStartToEnd && swipeRightAction != SwipeAction.NONE -> swipeRightAction
        offsetX <= -thresholdPx && enableEndToStart && swipeLeftAction != SwipeAction.NONE -> swipeLeftAction
        else -> null
    }
}

/**
 * Mode A — Clean, information-rich Material 3 media list row.
 * Supports Pending/Kept items (with configurable swipe actions + overflow) as well as
 * Deleted items (showing queue status, original folder, retention countdown, Restore & Clear).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MediaListItem(
    item: MediaItemUiModel,
    nowMillis: Long,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    swipeRightAction: SwipeAction,
    swipeLeftAction: SwipeAction,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipeAction: (SwipeAction) -> Unit,
    onKeep: () -> Unit,
    onSetTimer: () -> Unit,
    onCancelTimer: () -> Unit = {},
    onDelete: () -> Unit,
    onRestore: () -> Unit = {},
    onMoveToAndroidTrash: () -> Unit = {},
    onPermanentDelete: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val scope = rememberCoroutineScope()
    val isDeleted = item.isDeletedItem
    val enableStartToEnd = !isDeleted && !isSelectionMode && swipeRightAction != SwipeAction.NONE
    val enableEndToStart = !isDeleted && !isSelectionMode && swipeLeftAction != SwipeAction.NONE
    var overflowExpanded by remember { mutableStateOf(false) }

    val currentEnableStartToEnd by rememberUpdatedState(enableStartToEnd)
    val currentEnableEndToStart by rememberUpdatedState(enableEndToStart)
    val currentSwipeRightAction by rememberUpdatedState(swipeRightAction)
    val currentSwipeLeftAction by rememberUpdatedState(swipeLeftAction)
    val currentOnSwipeAction by rememberUpdatedState(onSwipeAction)

    var rowWidthPx by remember { mutableIntStateOf(0) }
    val offsetX = remember(item.id) { Animatable(0f) }
    var isCommitting by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(enableStartToEnd, enableEndToStart) {
        if (!enableStartToEnd && !enableEndToStart) {
            isCommitting = false
            if (offsetX.value != 0f) {
                offsetX.snapTo(0f)
            }
        }
    }

    val rowShape = ShotBinTokens.CompactCardShape
    val currentOffset = offsetX.value

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidthPx = it.width }
            .clip(rowShape)
            .pointerInput(item.id) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (isCommitting ||
                        (!currentEnableStartToEnd && !currentEnableEndToStart) ||
                        rowWidthPx <= 0
                    ) {
                        return@awaitEachGesture
                    }

                    val pointerId = down.id
                    val startX = down.position.x
                    val startY = down.position.y
                    var horizontalLocked = false
                    var gestureEndedNormally = false

                    try {
                        while (true) {
                            val pass = if (horizontalLocked) {
                                PointerEventPass.Initial
                            } else {
                                PointerEventPass.Main
                            }
                            val event = awaitPointerEvent(pass)
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break

                            val minBound = if (currentEnableEndToStart) -rowWidthPx.toFloat() else 0f
                            val maxBound = if (currentEnableStartToEnd) rowWidthPx.toFloat() else 0f

                            if (!change.pressed) {
                                gestureEndedNormally = true
                                if (horizontalLocked) {
                                    change.consume()
                                    val finalX = (change.position.x - startX).coerceIn(minBound, maxBound)
                                    val action = evaluateListSwipeAction(
                                        offsetX = finalX,
                                        rowWidthPx = rowWidthPx,
                                        enableStartToEnd = currentEnableStartToEnd,
                                        enableEndToStart = currentEnableEndToStart,
                                        swipeRightAction = currentSwipeRightAction,
                                        swipeLeftAction = currentSwipeLeftAction
                                    )
                                    if (action != null && !isCommitting) {
                                        isCommitting = true
                                        currentOnSwipeAction(action)
                                    }
                                    scope.launch {
                                        try {
                                            if (offsetX.value != finalX) {
                                                offsetX.snapTo(finalX)
                                            }
                                            offsetX.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMedium
                                                )
                                            )
                                        } finally {
                                            isCommitting = false
                                        }
                                    }
                                }
                                break
                            }

                            if (change.isConsumed && !horizontalLocked) {
                                break
                            }

                            val totalDx = change.position.x - startX
                            val totalDy = change.position.y - startY

                            if (!horizontalLocked) {
                                val absDx = abs(totalDx)
                                val absDy = abs(totalDy)
                                if (absDy > touchSlop && absDy >= absDx) {
                                    break
                                }
                                if (absDx > touchSlop && absDx > absDy * 1.25f) {
                                    val directionEnabled = if (totalDx > 0f) {
                                        currentEnableStartToEnd
                                    } else {
                                        currentEnableEndToStart
                                    }
                                    if (!directionEnabled) {
                                        break
                                    }
                                    horizontalLocked = true
                                }
                            }

                            if (horizontalLocked) {
                                change.consume()
                                val clamped = totalDx.coerceIn(minBound, maxBound)
                                scope.launch {
                                    offsetX.snapTo(clamped)
                                }
                            }
                        }
                    } finally {
                        if (!gestureEndedNormally && horizontalLocked && offsetX.value != 0f) {
                            scope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }
                    }
                }
            }
            .testTag("media_list_item_${item.id}")
    ) {
        if (abs(currentOffset) > 0.5f) {
            val action = if (currentOffset > 0f) swipeRightAction else swipeLeftAction
            if (action != SwipeAction.NONE) {
                val (bgColor, fgColor, icon) = listSwipeVisuals(
                    action = action,
                    semantic = semantic,
                    colorScheme = MaterialTheme.colorScheme
                )
                val thresholdPx = (rowWidthPx * 0.5f).coerceAtLeast(1f)
                val progress = (abs(currentOffset) / thresholdPx).coerceIn(0f, 1f)
                val alignment = if (currentOffset > 0f) Alignment.CenterStart else Alignment.CenterEnd
                val feedbackKind = resolveSwipeFeedbackKind(action)
                val feedbackEdge = if (currentOffset > 0f) SwipeFeedbackEdge.LEFT else SwipeFeedbackEdge.RIGHT
                val rowGradientColor = if (feedbackKind == SwipeFeedbackKind.SAVE_GREEN ||
                    feedbackKind == SwipeFeedbackKind.DELETE_RED
                ) {
                    resolveSwipeFeedbackColor(feedbackKind, MaterialTheme.colorScheme)
                } else {
                    bgColor
                }
                val rowGradientAlpha = if (feedbackKind == SwipeFeedbackKind.SAVE_GREEN ||
                    feedbackKind == SwipeFeedbackKind.DELETE_RED
                ) {
                    computeSwipeFeedbackAlpha(progress, maxAlpha = 0.48f)
                } else {
                    0.45f + (0.55f * progress)
                }

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(rowShape)
                        .background(
                            brush = swipeDirectionalGradientBrush(
                                color = rowGradientColor,
                                alpha = rowGradientAlpha,
                                edge = feedbackEdge
                            )
                        )
                        .padding(horizontal = 20.dp)
                        .testTag("media_list_swipe_bg_${item.id}"),
                    contentAlignment = alignment
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.graphicsLayer {
                            val indicatorScale = 0.9f + (0.1f * progress)
                            scaleX = indicatorScale
                            scaleY = indicatorScale
                            alpha = 0.55f + (0.45f * progress)
                        }
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = action.label,
                            tint = fgColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = fgColor
                        )
                    }
                }
            }
        }

        Surface(
            shape = rowShape,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = currentOffset }
                .clip(rowShape)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Consistent 56dp thumbnail with crisp selection overlay
                Box(modifier = Modifier.size(56.dp)) {
                    MediaPreview(
                        contentUri = item.contentUri,
                        contentDescription = "Thumbnail for ${item.displayName}",
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }

                // Clean, compact hierarchy: Filename -> Status chip -> Supporting detail
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    MediaStatusChip(
                        item = item,
                        nowMillis = nowMillis
                    )

                    val detailLine = when {
                        item.lifecycleState == LifecycleState.TIMED && item.expiresAtMillis != null ->
                            "Expires ${formatDeletedTimestamp(item.expiresAtMillis)}"
                        item.isInShotBinQueue -> {
                            val captured = formatDeletedTimestamp(item.dateAddedMillis)
                            val retention = formatRetentionRemaining(item.purgeAtMillis, nowMillis)
                            if (captured.isNotBlank()) "Captured $captured · $retention" else retention
                        }
                        item.isInAndroidTrash -> {
                            val movedAt = formatDeletedTimestamp(item.trashedAtMillis)
                            if (movedAt.isNotBlank()) "Moved $movedAt" else null
                        }
                        else -> null
                    }
                    if (!detailLine.isNullOrBlank()) {
                        Text(
                            text = detailLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Trailing controls: Restore + overflow for Deleted items, or overflow for Pending/Kept
                if (!isSelectionMode) {
                    if (isDeleted) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(
                                onClick = onRestore,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    horizontal = 12.dp,
                                    vertical = 0.dp
                                ),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = semantic.keptContainer,
                                    contentColor = semantic.onKeptContainer
                                ),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("deleted_restore_${item.id}")
                            ) {
                                Text(
                                    text = "Restore",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { overflowExpanded = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("deleted_overflow_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "More Trash options for ${item.displayName}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                DropdownMenu(
                                    expanded = overflowExpanded,
                                    onDismissRequest = { overflowExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Restore to Inbox") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null)
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onRestore()
                                        }
                                    )
                                    if (item.isInShotBinQueue) {
                                        DropdownMenuItem(
                                            text = { Text("Move to Android Trash") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                            },
                                            onClick = {
                                                overflowExpanded = false
                                                onMoveToAndroidTrash()
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Delete permanently",
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.DeleteForever,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onPermanentDelete()
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Box {
                            IconButton(
                                onClick = { overflowExpanded = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("media_list_overflow_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More actions for ${item.displayName}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { overflowExpanded = false }
                            ) {
                                if (item.lifecycleState != LifecycleState.KEPT) {
                                    DropdownMenuItem(
                                        text = { Text("Save screenshot") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onKeep()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (item.lifecycleState == LifecycleState.TIMED) {
                                                "Change timer"
                                            } else {
                                                "Schedule timer"
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Schedule, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        onSetTimer()
                                    }
                                )
                                if (item.lifecycleState == LifecycleState.TIMED) {
                                    DropdownMenuItem(
                                        text = { Text("Cancel timer") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.TimerOff, contentDescription = null)
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onCancelTimer()
                                        },
                                        modifier = Modifier.testTag("media_list_cancel_timer_${item.id}")
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (item.lifecycleState == LifecycleState.TIMED) {
                                                "Delete now"
                                            } else {
                                                "Delete"
                                            },
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        onDelete()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun listSwipeVisuals(
    action: SwipeAction,
    semantic: ShotBinSemanticColors,
    colorScheme: androidx.compose.material3.ColorScheme
): Triple<Color, Color, ImageVector> {
    return when (action) {
        SwipeAction.KEEP -> Triple(semantic.keptContainer, semantic.onKeptContainer, Icons.Rounded.CheckCircle)
        SwipeAction.DELETE -> Triple(colorScheme.errorContainer, colorScheme.onErrorContainer, Icons.Rounded.DeleteOutline)
        SwipeAction.CHANGE_TIMER -> Triple(semantic.expiredContainer, semantic.onExpiredContainer, Icons.Rounded.Schedule)
        SwipeAction.NONE -> Triple(Color.Transparent, Color.Transparent, Icons.Rounded.Check)
    }
}
