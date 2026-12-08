package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.ui.theme.LocalShotBinColors

/**
 * Semantic color roles for ShotBin's unified Inbox and Trash action buttons.
 */
enum class ShotBinActionTone {
    POSITIVE,
    TIMER,
    DESTRUCTIVE,
    NEUTRAL
}

/**
 * Shared Material 3 tonal action button used across single-item and bulk action bars
 * in Inbox, Trash, and Detail views to guarantee uniform height, corner radius,
 * icon-label spacing, typography, and theme-aware semantic colors.
 */
@Composable
fun ShotBinActionButton(
    text: String,
    icon: ImageVector?,
    tone: ShotBinActionTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null
) {
    val semantic = LocalShotBinColors.current
    val (containerColor, contentColor) = when (tone) {
        ShotBinActionTone.POSITIVE -> semantic.keptContainer to semantic.onKeptContainer
        ShotBinActionTone.TIMER -> semantic.timerContainer to semantic.onTimerContainer
        ShotBinActionTone.DESTRUCTIVE -> {
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        }
        ShotBinActionTone.NEUTRAL -> {
            MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    val colors = ButtonDefaults.filledTonalButtonColors(
        containerColor = containerColor,
        contentColor = contentColor,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f)
    )

    val buttonModifier = if (contentDescription != null) {
        modifier
            .heightIn(min = 48.dp)
            .semantics { this.contentDescription = contentDescription }
    } else {
        modifier.heightIn(min = 48.dp)
    }

    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = ShotBinTokens.ControlShape,
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = colors,
        modifier = buttonModifier
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact one-handed Material 3 action controls beneath the Polaroid Swipe Card.
 *
 * For Pending / Kept items:
 * - Left button dynamically mirrors [swipeLeftAction] from Settings
 * - Center button opens the manual Timer selector
 * - Right button dynamically mirrors [swipeRightAction] from Settings
 * - Aligned directional hints sit directly above their corresponding buttons.
 *
 * For Deleted items:
 * - Shows Delete / Trash / Restore strictly for the visible Deleted item.
 */
@Composable
fun MediaActionBar(
    isAlreadyKept: Boolean,
    hasActiveTimer: Boolean,
    isDeletedItem: Boolean,
    isInShotBinQueue: Boolean,
    canUndoTrash: Boolean,
    swipeLeftAction: SwipeAction = SwipeAction.DELETE,
    swipeRightAction: SwipeAction = SwipeAction.KEEP,
    defaultTimerMillis: Long = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
    actionsEnabled: Boolean = true,
    showDirectionHints: Boolean = true,
    onKeep: () -> Unit,
    onStartTimer: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit,
    onMoveToAndroidTrash: () -> Unit,
    onPermanentDelete: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (showDirectionHints) {
            if (isDeletedItem) {
                DeletedSwipeDirectionHintStrip(
                    isInShotBinQueue = isInShotBinQueue,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                SwipeDirectionHintStrip(
                    swipeLeftAction = swipeLeftAction,
                    swipeRightAction = swipeRightAction,
                    defaultTimerMillis = defaultTimerMillis,
                    hasActiveTimer = hasActiveTimer,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("swipe_media_action_bar"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isDeletedItem) {
                ShotBinActionButton(
                    text = "Delete",
                    icon = Icons.Rounded.DeleteForever,
                    tone = ShotBinActionTone.DESTRUCTIVE,
                    enabled = actionsEnabled,
                    onClick = onPermanentDelete,
                    contentDescription = "Delete permanently",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("swipe_action_permanent_delete")
                )

                if (isInShotBinQueue) {
                    ShotBinActionButton(
                        text = "Trash",
                        icon = Icons.Rounded.DeleteOutline,
                        tone = ShotBinActionTone.NEUTRAL,
                        enabled = actionsEnabled,
                        onClick = onMoveToAndroidTrash,
                        contentDescription = "Move to Android Trash",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("swipe_action_android_trash")
                    )
                }

                ShotBinActionButton(
                    text = "Restore",
                    icon = Icons.Rounded.RestoreFromTrash,
                    tone = ShotBinActionTone.POSITIVE,
                    enabled = actionsEnabled,
                    onClick = onRestore,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("swipe_action_restore")
                )
            } else {
                val leftTag = resolveSlotButtonTag(
                    action = swipeLeftAction,
                    otherAction = swipeRightAction,
                    isLeft = true
                )
                val rightTag = resolveSlotButtonTag(
                    action = swipeRightAction,
                    otherAction = swipeLeftAction,
                    isLeft = false
                )

                DynamicSwipeActionButton(
                    action = swipeLeftAction,
                    isAlreadyKept = isAlreadyKept,
                    actionsEnabled = actionsEnabled,
                    onClick = {
                        when (swipeLeftAction) {
                            SwipeAction.KEEP -> onKeep()
                            SwipeAction.DELETE -> onDelete()
                            SwipeAction.CHANGE_TIMER -> onStartTimer()
                            SwipeAction.NONE -> Unit
                        }
                    },
                    testTag = leftTag,
                    modifier = Modifier.weight(1f)
                )

                ShotBinActionButton(
                    text = if (hasActiveTimer) "Edit Timer" else "Timer",
                    icon = Icons.Rounded.Schedule,
                    tone = ShotBinActionTone.TIMER,
                    enabled = actionsEnabled,
                    onClick = onStartTimer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("swipe_action_timer")
                )

                DynamicSwipeActionButton(
                    action = swipeRightAction,
                    isAlreadyKept = isAlreadyKept,
                    actionsEnabled = actionsEnabled,
                    onClick = {
                        when (swipeRightAction) {
                            SwipeAction.KEEP -> onKeep()
                            SwipeAction.DELETE -> onDelete()
                            SwipeAction.CHANGE_TIMER -> onStartTimer()
                            SwipeAction.NONE -> Unit
                        }
                    },
                    testTag = rightTag,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun resolveSlotButtonTag(
    action: SwipeAction,
    otherAction: SwipeAction,
    isLeft: Boolean
): String {
    if (action == SwipeAction.KEEP && otherAction != SwipeAction.KEEP) return "swipe_action_keep"
    if (action == SwipeAction.DELETE && otherAction != SwipeAction.DELETE) return "swipe_action_delete"
    val side = if (isLeft) "left" else "right"
    return "swipe_action_${side}_${action.name.lowercase()}"
}

@Composable
private fun DynamicSwipeActionButton(
    action: SwipeAction,
    isAlreadyKept: Boolean,
    actionsEnabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    when (action) {
        SwipeAction.KEEP -> {
            ShotBinActionButton(
                text = if (isAlreadyKept) "Saved" else "Keep",
                icon = Icons.Rounded.CheckCircle,
                tone = ShotBinActionTone.POSITIVE,
                enabled = actionsEnabled && !isAlreadyKept,
                onClick = onClick,
                modifier = modifier.testTag(testTag)
            )
        }

        SwipeAction.DELETE -> {
            ShotBinActionButton(
                text = "Delete",
                icon = Icons.Rounded.DeleteOutline,
                tone = ShotBinActionTone.DESTRUCTIVE,
                enabled = actionsEnabled,
                onClick = onClick,
                modifier = modifier.testTag(testTag)
            )
        }

        SwipeAction.CHANGE_TIMER -> {
            ShotBinActionButton(
                text = "Timer",
                icon = Icons.Rounded.Schedule,
                tone = ShotBinActionTone.TIMER,
                enabled = actionsEnabled,
                onClick = onClick,
                modifier = modifier.testTag(testTag)
            )
        }

        SwipeAction.NONE -> {
            ShotBinActionButton(
                text = "Off",
                icon = Icons.Rounded.Block,
                tone = ShotBinActionTone.NEUTRAL,
                enabled = false,
                onClick = {},
                modifier = modifier.testTag(testTag)
            )
        }
    }
}

/**
 * Compact floating Material 3 contextual action bar for multi-select mode in Pending and Kept.
 */
@Composable
fun BulkMediaActionBar(
    onKeep: () -> Unit,
    onSetTimer: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.widthIn(max = 460.dp),
        shape = ShotBinTokens.CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShotBinActionButton(
                text = "Keep",
                icon = Icons.Rounded.CheckCircle,
                tone = ShotBinActionTone.POSITIVE,
                onClick = onKeep,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_keep_button")
            )

            ShotBinActionButton(
                text = "Timer",
                icon = Icons.Rounded.Schedule,
                tone = ShotBinActionTone.TIMER,
                onClick = onSetTimer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_timer_button")
            )

            ShotBinActionButton(
                text = "Delete",
                icon = Icons.Rounded.DeleteOutline,
                tone = ShotBinActionTone.DESTRUCTIVE,
                onClick = onDelete,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_delete_button")
            )
        }
    }
}

/**
 * Compact floating contextual action bar dedicated to the Deleted tab:
 * Restore selected, Move selected to Android Trash, or Delete permanently.
 */
@Composable
fun BulkDeletedActionBar(
    canMoveToAndroidTrash: Boolean,
    onRestore: () -> Unit,
    onMoveToAndroidTrash: () -> Unit,
    onDeletePermanently: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.widthIn(max = 460.dp),
        shape = ShotBinTokens.CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShotBinActionButton(
                text = "Restore",
                icon = Icons.Rounded.RestoreFromTrash,
                tone = ShotBinActionTone.POSITIVE,
                onClick = onRestore,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_deleted_restore")
            )

            ShotBinActionButton(
                text = "Trash",
                icon = Icons.Rounded.DeleteOutline,
                tone = ShotBinActionTone.NEUTRAL,
                enabled = canMoveToAndroidTrash,
                onClick = onMoveToAndroidTrash,
                contentDescription = "Move selected to Android Trash",
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_deleted_android_trash")
            )

            ShotBinActionButton(
                text = "Delete",
                icon = Icons.Rounded.DeleteForever,
                tone = ShotBinActionTone.DESTRUCTIVE,
                onClick = onDeletePermanently,
                contentDescription = "Delete selected permanently",
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_deleted_permanent_delete")
            )
        }
    }
}

