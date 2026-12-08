package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.theme.LocalShotBinColors

/**
 * Compact tonal banner for missing/partial media access or disabled notifications.
 */
@Composable
fun PermissionUnavailableBanner(
    health: PermissionHealth,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mediaMissing = health.mediaAccessLevel != MediaAccessLevel.FULL
    val title = when (health.mediaAccessLevel) {
        MediaAccessLevel.DENIED -> "Media access is off"
        MediaAccessLevel.PARTIAL -> "Limited photo access"
        MediaAccessLevel.FULL -> "Notifications are off"
    }
    val body = when (health.mediaAccessLevel) {
        MediaAccessLevel.DENIED -> "Allow photo access for automatic screenshot detection, or use Choose Folder / Photo Picker."
        MediaAccessLevel.PARTIAL -> "Selected-photo access cannot guarantee automatic detection of new screenshots. Allow full photo access or use Choose Folder / Photo Picker."
        MediaAccessLevel.FULL -> "Enable notifications for fallback quick-decision cards."
    }
    val primaryActionLabel = when (health.mediaAccessLevel) {
        MediaAccessLevel.DENIED -> "Grant access"
        MediaAccessLevel.PARTIAL -> "Allow full access"
        MediaAccessLevel.FULL -> "Enable"
    }

    ShotBinSurfaceCard(
        modifier = modifier.testTag("permission_unavailable_banner"),
        shape = ShotBinTokens.CompactCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (mediaMissing) Icons.Rounded.PhotoLibrary else Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = if (mediaMissing) onRequestMediaPermission else onRequestNotificationPermission,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("banner_fix_permission_button")
                ) {
                    Text(primaryActionLabel)
                }
                if (mediaMissing) {
                    OutlinedButton(
                        onClick = onImportPhotoPicker,
                        shape = ShotBinTokens.ControlShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("banner_import_picker_button")
                    ) {
                        Text("Import")
                    }
                }
            }
        }
    }
}

/**
 * Compact internal queue header on the Deleted tab distinguishing ShotBin queue vs Android Trash
 * with clear, visually separated batch actions.
 */
@Composable
fun DeletedQueueBanner(
    inQueueCount: Int,
    inAndroidTrashCount: Int,
    onSelectAll: () -> Unit,
    onMoveQueueToAndroidTrash: () -> Unit,
    onDeleteAllPermanently: () -> Unit,
    modifier: Modifier = Modifier,
    activeTrashFilter: TrashFilter = TrashFilter.READY_FOR_REMOVAL
) {
    val activeCount = if (activeTrashFilter == TrashFilter.READY_FOR_REMOVAL) {
        inQueueCount
    } else {
        inAndroidTrashCount
    }
    val showMoveToAndroidTrash =
        activeTrashFilter == TrashFilter.READY_FOR_REMOVAL && inQueueCount > 0

    ShotBinSurfaceCard(
        modifier = modifier.testTag("deleted_queue_banner"),
        shape = ShotBinTokens.CompactCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val summaryParts = if (activeTrashFilter == TrashFilter.READY_FOR_REMOVAL) {
                        buildList {
                            if (inQueueCount > 0) add("$inQueueCount ready for removal")
                            if (inAndroidTrashCount > 0) add("$inAndroidTrashCount in Android Trash")
                        }
                    } else {
                        buildList {
                            if (inAndroidTrashCount > 0) add("$inAndroidTrashCount in Android Trash")
                            if (inQueueCount > 0) add("$inQueueCount ready for removal")
                        }
                    }
                    Text(
                        text = summaryParts.joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (activeTrashFilter == TrashFilter.READY_FOR_REMOVAL) {
                            "These screenshots are held by ShotBin for recovery. They may still be present in your Gallery until you choose a final removal action."
                        } else {
                            "These screenshots have been moved to your device's Trash."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (activeCount > 0) {
                    TextButton(
                        onClick = onSelectAll,
                        modifier = Modifier.testTag("deleted_banner_select_all")
                    ) {
                        Text("Select all")
                    }
                }
            }

            if (activeCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showMoveToAndroidTrash) {
                        ShotBinActionButton(
                            text = "Android Trash",
                            icon = Icons.Rounded.DeleteOutline,
                            tone = ShotBinActionTone.NEUTRAL,
                            onClick = onMoveQueueToAndroidTrash,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("deleted_move_all_android_trash")
                        )
                    }
                    ShotBinActionButton(
                        text = "Delete all",
                        icon = Icons.Rounded.DeleteForever,
                        tone = ShotBinActionTone.DESTRUCTIVE,
                        onClick = onDeleteAllPermanently,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("deleted_purge_all_button")
                    )
                }
            }
        }
    }
}

/**
 * Calm scanning / loading state when no items are loaded yet.
 */
@Composable
fun MediaLoadingState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp)
            .testTag("media_loading_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(
            strokeWidth = 3.dp,
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = "Scanning device media…",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Friendly compact state when MediaStore access is denied and no items exist yet.
 */
@Composable
fun NoAccessibleMediaState(
    onRequestMediaPermission: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    EmptyStateLayout(
        icon = Icons.Rounded.FolderOff,
        iconContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
        title = "No accessible media",
        subtitle = "Allow photo access for automatic discovery or import via Photo Picker.",
        modifier = modifier.testTag("no_accessible_media_state")
    ) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRequestMediaPermission,
                shape = ShotBinTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Grant access")
            }
            OutlinedButton(
                onClick = onImportPhotoPicker,
                shape = ShotBinTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Import photo")
            }
        }
    }
}

/**
 * Clean, minimal empty state for Inbox, Trash, and Saved tabs in List and Grid views.
 */
@Composable
fun MediaEmptyTabState(
    tab: HomeTab,
    onScanNow: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    onTestPopup: () -> Unit,
    inboxFilter: InboxFilter = InboxFilter.NEEDS_REVIEW,
    alternateInboxCount: Int = 0,
    onSwitchInboxFilter: (InboxFilter) -> Unit = {},
    trashFilter: TrashFilter = TrashFilter.READY_FOR_REMOVAL,
    trashReadyForRemovalCount: Int = 0,
    trashAndroidCount: Int = 0,
    onSwitchTrashFilter: (TrashFilter) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    when (tab) {
        HomeTab.PENDING -> {
            if (inboxFilter == InboxFilter.SCHEDULED) {
                EmptyStateLayout(
                    icon = Icons.Rounded.Schedule,
                    iconContainer = semantic.timerContainer.copy(alpha = 0.7f),
                    iconTint = semantic.onTimerContainer,
                    title = "No scheduled screenshots",
                    subtitle = "Set a cleanup timer on screenshots in Inbox to schedule them for later removal.",
                    modifier = modifier.testTag("empty_state_scheduled")
                ) {
                    if (alternateInboxCount > 0) {
                        FilledTonalButton(
                            onClick = { onSwitchInboxFilter(InboxFilter.NEEDS_REVIEW) },
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("empty_view_needs_review_button")
                        ) {
                            Text("Review Inbox ($alternateInboxCount)")
                        }
                    }
                }
            } else {
                val subtitle = if (alternateInboxCount > 0) {
                    val noun = if (alternateInboxCount == 1) "screenshot is" else "screenshots are"
                    "$alternateInboxCount $noun scheduled for cleanup. New screenshots appear here automatically."
                } else {
                    "New screenshots appear here automatically, or scan your device now."
                }
                EmptyStateLayout(
                    icon = Icons.Rounded.DoneAll,
                    iconContainer = semantic.keptContainer.copy(alpha = 0.7f),
                    iconTint = semantic.onKeptContainer,
                    title = "Inbox is caught up",
                    subtitle = subtitle,
                    modifier = modifier.testTag("empty_state_pending")
                ) {
                    if (alternateInboxCount > 0) {
                        FilledTonalButton(
                            onClick = { onSwitchInboxFilter(InboxFilter.SCHEDULED) },
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("empty_view_scheduled_button")
                        ) {
                            Text("View scheduled ($alternateInboxCount)")
                        }
                    }
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onScanNow,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("empty_scan_button")
                        ) {
                            Text("Scan now")
                        }
                        OutlinedButton(
                            onClick = onImportPhotoPicker,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("empty_import_button")
                        ) {
                            Text("Import")
                        }
                    }
                    TextButton(
                        onClick = onTestPopup,
                        modifier = Modifier.testTag("empty_test_popup_button")
                    ) {
                        Text("Preview 5-second popup")
                    }
                }
            }
        }

        HomeTab.DELETED -> {
            val allTrashEmpty = trashReadyForRemovalCount == 0 && trashAndroidCount == 0
            when {
                allTrashEmpty -> EmptyStateLayout(
                    icon = Icons.Rounded.DeleteSweep,
                    iconContainer = semantic.expiredContainer.copy(alpha = 0.7f),
                    iconTint = semantic.onExpiredContainer,
                    title = "Your Trash is empty",
                    subtitle = "Screenshots you delete from Inbox or whose cleanup timers expire appear here for recovery or final removal.",
                    modifier = modifier.testTag("empty_state_deleted")
                )
                trashFilter == TrashFilter.READY_FOR_REMOVAL -> EmptyStateLayout(
                    icon = Icons.Rounded.DeleteSweep,
                    iconContainer = semantic.expiredContainer.copy(alpha = 0.7f),
                    iconTint = semantic.onExpiredContainer,
                    title = "Nothing ready for removal",
                    subtitle = "Screenshots deleted from Inbox or whose timers expire appear here before moving to Android Trash. $trashAndroidCount ${if (trashAndroidCount == 1) "item is" else "items are"} in Android Trash.",
                    modifier = modifier.testTag("empty_state_deleted_ready")
                ) {
                    FilledTonalButton(
                        onClick = { onSwitchTrashFilter(TrashFilter.IN_ANDROID_TRASH) },
                        shape = ShotBinTokens.ControlShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("empty_view_android_trash_button")
                    ) {
                        Text("View Android Trash ($trashAndroidCount)")
                    }
                }
                else -> EmptyStateLayout(
                    icon = Icons.Rounded.DeleteOutline,
                    iconContainer = semantic.expiredContainer.copy(alpha = 0.7f),
                    iconTint = semantic.onExpiredContainer,
                    title = "No items in Android Trash",
                    subtitle = "Move screenshots from Ready for removal when you want them placed in your device's Trash. $trashReadyForRemovalCount ${if (trashReadyForRemovalCount == 1) "item is" else "items are"} ready for removal.",
                    modifier = modifier.testTag("empty_state_deleted_android")
                ) {
                    FilledTonalButton(
                        onClick = { onSwitchTrashFilter(TrashFilter.READY_FOR_REMOVAL) },
                        shape = ShotBinTokens.ControlShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("empty_view_ready_for_removal_button")
                    ) {
                        Text("View Ready for removal ($trashReadyForRemovalCount)")
                    }
                }
            }
        }

        HomeTab.KEPT -> EmptyStateLayout(
            icon = Icons.Rounded.CheckCircle,
            iconContainer = semantic.keptContainer.copy(alpha = 0.7f),
            iconTint = semantic.onKeptContainer,
            title = "No saved screenshots yet",
            subtitle = "Screenshots you save are protected from ShotBin's scheduled cleanup and stay stored locally on your device.",
            modifier = modifier.testTag("empty_state_kept")
        )
    }
}

/**
 * Clean, minimal empty state for Polaroid Swipe Mode when no cards remain in the active tab.
 */
@Composable
fun SwipeModeEmptyState(
    tab: HomeTab,
    onScanNow: () -> Unit,
    onSwitchToList: () -> Unit,
    inboxFilter: InboxFilter = InboxFilter.NEEDS_REVIEW,
    alternateInboxCount: Int = 0,
    onSwitchInboxFilter: (InboxFilter) -> Unit = {},
    trashFilter: TrashFilter = TrashFilter.READY_FOR_REMOVAL,
    trashReadyForRemovalCount: Int = 0,
    trashAndroidCount: Int = 0,
    onSwitchTrashFilter: (TrashFilter) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val (title, subtitle) = when (tab) {
        HomeTab.DELETED -> {
            val allTrashEmpty = trashReadyForRemovalCount == 0 && trashAndroidCount == 0
            when {
                allTrashEmpty ->
                    "Your Trash is empty" to
                        "Screenshots you delete from Inbox or whose cleanup timers expire appear here for recovery or final removal."
                trashFilter == TrashFilter.READY_FOR_REMOVAL ->
                    "Nothing ready for removal" to
                        "Screenshots held by ShotBin for recovery appear here. $trashAndroidCount ${if (trashAndroidCount == 1) "item is" else "items are"} in Android Trash."
                else ->
                    "No items in Android Trash" to
                        "Move items from Ready for removal to place them in your device's Trash. $trashReadyForRemovalCount ${if (trashReadyForRemovalCount == 1) "item is" else "items are"} ready for removal."
            }
        }
        HomeTab.KEPT ->
            "No saved screenshots yet" to
                "Screenshots you save are protected from ShotBin's scheduled cleanup and stay stored locally on your device."
        HomeTab.PENDING -> when (inboxFilter) {
            InboxFilter.SCHEDULED ->
                "No scheduled screenshots" to
                    "Set a cleanup timer on screenshots in Inbox to schedule them for later removal."
            InboxFilter.NEEDS_REVIEW ->
                "Inbox is caught up" to if (alternateInboxCount > 0) {
                    val noun = if (alternateInboxCount == 1) "screenshot is" else "screenshots are"
                    "$alternateInboxCount $noun scheduled for cleanup."
                } else {
                    "All caught up. Scan for new media or switch to List view."
                }
        }
    }

    Surface(
        modifier = modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag("swipe_mode_empty_state"),
        shape = ShotBinTokens.CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(semantic.keptContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DoneAll,
                    contentDescription = null,
                    tint = semantic.onKeptContainer,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (tab == HomeTab.PENDING && alternateInboxCount > 0) {
                val targetFilter = if (inboxFilter == InboxFilter.NEEDS_REVIEW) {
                    InboxFilter.SCHEDULED
                } else {
                    InboxFilter.NEEDS_REVIEW
                }
                val switchLabel = if (targetFilter == InboxFilter.SCHEDULED) {
                    "View scheduled ($alternateInboxCount)"
                } else {
                    "Review Inbox ($alternateInboxCount)"
                }
                FilledTonalButton(
                    onClick = { onSwitchInboxFilter(targetFilter) },
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("swipe_empty_switch_inbox_filter")
                ) {
                    Text(switchLabel)
                }
            } else if (tab == HomeTab.DELETED) {
                val alternateTrashCount = if (trashFilter == TrashFilter.READY_FOR_REMOVAL) {
                    trashAndroidCount
                } else {
                    trashReadyForRemovalCount
                }
                if (alternateTrashCount > 0) {
                    val targetFilter = if (trashFilter == TrashFilter.READY_FOR_REMOVAL) {
                        TrashFilter.IN_ANDROID_TRASH
                    } else {
                        TrashFilter.READY_FOR_REMOVAL
                    }
                    val switchLabel = if (targetFilter == TrashFilter.IN_ANDROID_TRASH) {
                        "View Android Trash ($alternateTrashCount)"
                    } else {
                        "View Ready for removal ($alternateTrashCount)"
                    }
                    FilledTonalButton(
                        onClick = { onSwitchTrashFilter(targetFilter) },
                        shape = ShotBinTokens.ControlShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("swipe_empty_switch_trash_filter")
                    ) {
                        Text(switchLabel)
                    }
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onScanNow,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Scan now")
                }
                OutlinedButton(
                    onClick = onSwitchToList,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("List view")
                }
            }
        }
    }
}

@Composable
private fun EmptyStateLayout(
    icon: ImageVector,
    iconContainer: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(iconContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actions != null) {
            Spacer(modifier = Modifier.height(4.dp))
            actions()
        }
    }
}
