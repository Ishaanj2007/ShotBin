package com.ishaan.shotbin.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.DeletedActionStatus
import com.ishaan.shotbin.ui.DeletedActionType
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.components.BulkDeletedActionBar
import com.ishaan.shotbin.ui.components.BulkMediaActionBar
import com.ishaan.shotbin.ui.components.DeletedQueueBanner
import com.ishaan.shotbin.ui.components.DeletedSwipeDeckCard
import com.ishaan.shotbin.ui.components.DeletedSwipeExitingCard
import com.ishaan.shotbin.ui.components.MediaActionBar
import com.ishaan.shotbin.ui.components.MediaEmptyTabState
import com.ishaan.shotbin.ui.components.MediaGridItem
import com.ishaan.shotbin.ui.components.MediaItemUiModel
import com.ishaan.shotbin.ui.components.MediaListItem
import com.ishaan.shotbin.ui.components.MediaLoadingState
import com.ishaan.shotbin.ui.components.MediaSourceSelector
import com.ishaan.shotbin.ui.components.MediaSwipeCard
import com.ishaan.shotbin.ui.components.NoAccessibleMediaState
import com.ishaan.shotbin.ui.components.PermissionUnavailableBanner
import com.ishaan.shotbin.ui.components.ShotBinConfirmDialog
import com.ishaan.shotbin.ui.components.ShotBinCountPill
import com.ishaan.shotbin.ui.components.ShotBinTokens
import com.ishaan.shotbin.ui.components.SwipeModeEmptyState
import com.ishaan.shotbin.ui.components.ViewModeSelector
import com.ishaan.shotbin.ui.components.toMediaUiModel
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import kotlinx.coroutines.delay

private sealed interface PermanentDeletePrompt {
    data class Single(val id: Long) : PermanentDeletePrompt
    data class Selected(val count: Int) : PermanentDeletePrompt
    data class All(val count: Int, val filter: TrashFilter) : PermanentDeletePrompt
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: ShotBinUiState,
    snackbarHostState: SnackbarHostState,
    onSelectTab: (HomeTab) -> Unit,
    onSelectViewMode: (ViewMode) -> Unit,
    onOpenSettings: () -> Unit,
    onScanNow: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onCardClick: (ScreenshotEntity) -> Unit,
    onCardLongClick: (ScreenshotEntity) -> Unit,
    onCardSwipe: (ScreenshotEntity, SwipeAction) -> Unit,
    onApplyDefaultTimer: (Long) -> Unit = {},
    onKeepSingle: (Long) -> Unit,
    onSetTimerSingle: (ScreenshotEntity) -> Unit,
    onStageDeleteSingle: (Long) -> Unit,
    onRestoreSingle: (Long) -> Unit,
    onMoveSingleToAndroidTrash: (Long) -> Unit,
    onPermanentDeleteSingle: (Long) -> Unit,
    onUndoTrash: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onBulkKeep: () -> Unit,
    onBulkSetTimer: () -> Unit,
    onBulkStageDelete: () -> Unit,
    onBulkRestoreDeleted: () -> Unit,
    onBulkMoveDeletedToAndroidTrash: () -> Unit,
    onBulkPermanentDelete: () -> Unit,
    onMoveAllQueueToAndroidTrash: () -> Unit = onBulkMoveDeletedToAndroidTrash,
    onPermanentDeleteAllDeleted: () -> Unit = onBulkPermanentDelete,
    onTestPopup: () -> Unit,
    onNavigateHome: () -> Unit = {},
    onClearFolderFilter: () -> Unit = {},
    onOpenManageSources: () -> Unit = onOpenSettings,
    onDismissDeletedInlineError: () -> Unit = {},
    onSelectInboxFilter: (InboxFilter) -> Unit = {},
    onSelectTrashFilter: (TrashFilter) -> Unit = {},
    onDismissInboxGuide: () -> Unit = {},
    onCancelTimerSingle: (Long) -> Unit = {},
    onDismissUndoTrash: () -> Unit = {}
) {
    // Live 1-second ticker only while active TIMED items exist
    val hasActiveTimers = uiState.pending.any { it.lifecycleState == LifecycleState.TIMED }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hasActiveTimers) {
        nowMillis = System.currentTimeMillis()
        while (hasActiveTimers) {
            delay(1_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    var showSourceSelector by remember { mutableStateOf(false) }
    var showInboxHelpDialog by remember { mutableStateOf(false) }
    var deleteConfirmPrompt by remember { mutableStateOf<PermanentDeletePrompt?>(null) }

    val rawItems = uiState.itemsForTab()
    val mediaItems = remember(rawItems) { rawItems.map { it.toMediaUiModel() } }
    val rawById = remember(rawItems) { rawItems.associateBy { it.mediaStoreId } }

    val rawSwipeItems = uiState.swipeItemsForTab()
    val swipeMediaItems = remember(rawSwipeItems) { rawSwipeItems.map { it.toMediaUiModel() } }
    val swipeRawById = remember(rawSwipeItems) { rawSwipeItems.associateBy { it.mediaStoreId } }

    val needsReviewCount = uiState.inboxNeedsReviewItems.size
    val scheduledCount = uiState.inboxScheduledItems.size
    val alternateInboxCount = if (uiState.inboxFilter == InboxFilter.NEEDS_REVIEW) {
        scheduledCount
    } else {
        needsReviewCount
    }

    val trashReadyCount = uiState.trashReadyForRemovalItems.size
    val trashAndroidCount = uiState.trashAndroidItems.size
    val activeTrashCount = uiState.trashFilteredItems.size

    val tabCounts = mapOf(
        HomeTab.PENDING to uiState.inboxAllItems.size,
        HomeTab.DELETED to uiState.deleted.size,
        HomeTab.KEPT to uiState.kept.size
    )
    val activeTabCount = tabCounts[uiState.activeTab] ?: 0

    val needsPermissionBanner =
        uiState.permissionHealth.mediaAccessLevel != MediaAccessLevel.FULL ||
            !uiState.permissionHealth.notificationsGranted

    val noAccessibleMedia =
        uiState.permissionHealth.mediaAccessLevel == MediaAccessLevel.DENIED &&
            uiState.pending.isEmpty() &&
            uiState.deleted.isEmpty() &&
            uiState.kept.isEmpty()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 640.dp
        val screenMaxHeight = maxHeight
        val gridColumnCount = when {
            maxWidth >= 900.dp -> 5
            maxWidth >= 640.dp -> 4
            else -> 3
        }

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                if (uiState.activeTab != HomeTab.DELETED) {
                    SnackbarHost(hostState = snackbarHostState)
                }
            },
            topBar = {
                if (uiState.isSelectionMode) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                        navigationIcon = {
                            IconButton(
                                onClick = onClearSelection,
                                modifier = Modifier.testTag("bulk_clear_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear selection")
                            }
                        },
                        title = {
                            Text(
                                text = "${uiState.selectedIds.size} selected",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        },
                        actions = {
                            TextButton(
                                onClick = onSelectAll,
                                modifier = Modifier.testTag("bulk_select_all_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SelectAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Select all")
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Tappable compact ShotBin Home pill
                                Surface(
                                    shape = ShotBinTokens.ControlShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .clip(ShotBinTokens.ControlShape)
                                        .clickable(onClick = onNavigateHome)
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription = "Return to ShotBin Home"
                                            role = Role.Button
                                        }
                                        .testTag("workspace_brand_home_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoDelete,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Text(
                                            text = "ShotBin",
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            maxLines = 1
                                        )
                                    }
                                }

                                // Clear destination title + live media count
                                Text(
                                    text = uiState.activeTab.label,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .testTag("workspace_destination_title")
                                )
                                if (activeTabCount > 0) {
                                    ShotBinCountPill(
                                        text = if (activeTabCount > 99) "99+" else activeTabCount.toString(),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("workspace_destination_count")
                                    )
                                }
                            }
                        },
                        actions = {
                            if (uiState.activeTab == HomeTab.PENDING) {
                                ToolbarIconWithTooltip(
                                    tooltip = "How Inbox works",
                                    onClick = { showInboxHelpDialog = true },
                                    testTag = "inbox_help_button"
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                        contentDescription = "How Inbox works",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            ToolbarIconWithTooltip(
                                tooltip = "Media sources",
                                onClick = { showSourceSelector = true },
                                testTag = "open_media_sources_button"
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderCopy,
                                    contentDescription = "Media sources",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            ToolbarIconWithTooltip(
                                tooltip = "Scan media",
                                onClick = onScanNow,
                                enabled = !uiState.isScanning,
                                testTag = "scan_now_button"
                            ) {
                                if (uiState.isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh and scan media",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            ToolbarIconWithTooltip(
                                tooltip = "Settings",
                                onClick = onOpenSettings,
                                testTag = "open_settings_button"
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (!isExpanded && !uiState.isSelectionMode) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp
                        ) {
                            HomeTab.entries.forEach { tab ->
                                val selected = uiState.activeTab == tab
                                val count = tabCounts[tab] ?: 0
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { onSelectTab(tab) },
                                    modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (count > 0) {
                                                    Badge(
                                                        containerColor = MaterialTheme.colorScheme.primary,
                                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                                    ) {
                                                        Text(if (count > 99) "99+" else count.toString())
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = tabIcon(tab, selected),
                                                contentDescription = tab.label
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpanded) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        HomeTab.entries.forEach { tab ->
                            val selected = uiState.activeTab == tab
                            val count = tabCounts[tab] ?: 0
                            NavigationRailItem(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (count > 0) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                                ) {
                                                    Text(if (count > 99) "99+" else count.toString())
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = tabIcon(tab, selected),
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (uiState.isScanning && mediaItems.isNotEmpty()) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                            )
                        }

                        AnimatedVisibility(visible = !uiState.isSelectionMode) {
                            ViewModeSelector(
                                selectedMode = uiState.preferences.viewMode,
                                onSelectMode = onSelectViewMode,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = uiState.activeTab == HomeTab.PENDING && !uiState.isSelectionMode
                        ) {
                            InboxFilterBar(
                                selectedFilter = uiState.inboxFilter,
                                needsReviewCount = needsReviewCount,
                                scheduledCount = scheduledCount,
                                onSelectFilter = onSelectInboxFilter,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = uiState.activeTab == HomeTab.DELETED && !uiState.isSelectionMode
                        ) {
                            TrashFilterBar(
                                selectedFilter = uiState.deletedFilter,
                                readyForRemovalCount = trashReadyCount,
                                androidTrashCount = trashAndroidCount,
                                onSelectFilter = onSelectTrashFilter,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = uiState.activeTab == HomeTab.PENDING &&
                                uiState.preferences.viewMode == ViewMode.SWIPE &&
                                screenMaxHeight >= 600.dp &&
                                !uiState.isSelectionMode &&
                                !uiState.preferences.inboxGuideDismissed
                        ) {
                            InboxActionGuideCard(
                                onDismiss = onDismissInboxGuide,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = uiState.activeFolderFilterSourceId != null &&
                                uiState.activeTab == HomeTab.PENDING &&
                                !uiState.isSelectionMode
                        ) {
                            ActiveFolderFilterBanner(
                                folderName = uiState.activeFolderFilterName ?: "Selected folder",
                                onClearFilter = onClearFolderFilter,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = uiState.activeTab == HomeTab.DELETED &&
                                uiState.deletedInlineError != null &&
                                !uiState.isSelectionMode
                        ) {
                            uiState.deletedInlineError?.let { errorMessage ->
                                DeletedInlineErrorBanner(
                                    message = errorMessage,
                                    onDismiss = onDismissDeletedInlineError,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = uiState.activeTab == HomeTab.DELETED &&
                                uiState.undoTrashState != null &&
                                !uiState.isSelectionMode
                        ) {
                            uiState.undoTrashState?.let { undoState ->
                                DeletedUndoChip(
                                    message = undoState.message,
                                    onUndo = onUndoTrash,
                                    onDismiss = onDismissUndoTrash,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = uiState.preferences.viewMode,
                            transitionSpec = {
                                fadeIn(tween(170, easing = FastOutSlowInEasing)) togetherWith
                                    fadeOut(tween(130, easing = FastOutSlowInEasing))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            label = "home_view_mode_content"
                        ) { mode ->
                            when {
                                uiState.isScanning && mediaItems.isEmpty() -> {
                                    MediaLoadingState()
                                }
                                noAccessibleMedia && mode != ViewMode.SWIPE -> {
                                    NoAccessibleMediaState(
                                        onRequestMediaPermission = onRequestMediaPermission,
                                        onImportPhotoPicker = onImportPhotoPicker
                                    )
                                }
                                mode == ViewMode.LIST -> {
                                    MediaListContent(
                                        items = mediaItems,
                                        rawById = rawById,
                                        uiState = uiState,
                                        nowMillis = nowMillis,
                                        alternateInboxCount = alternateInboxCount,
                                        trashReadyCount = trashReadyCount,
                                        trashAndroidCount = trashAndroidCount,
                                        needsPermissionBanner = needsPermissionBanner,
                                        onRequestMediaPermission = onRequestMediaPermission,
                                        onRequestNotificationPermission = onRequestNotificationPermission,
                                        onImportPhotoPicker = onImportPhotoPicker,
                                        onSelectAll = onSelectAll,
                                        onMoveQueueToAndroidTrash = onMoveAllQueueToAndroidTrash,
                                        onDeleteAllPermanently = {
                                            deleteConfirmPrompt = PermanentDeletePrompt.All(
                                                count = activeTrashCount,
                                                filter = uiState.deletedFilter
                                            )
                                        },
                                        onScanNow = onScanNow,
                                        onTestPopup = onTestPopup,
                                        onSwitchInboxFilter = onSelectInboxFilter,
                                        onSwitchTrashFilter = onSelectTrashFilter,
                                        onDismissInboxGuide = onDismissInboxGuide,
                                        onCardClick = onCardClick,
                                        onCardLongClick = onCardLongClick,
                                        onCardSwipe = onCardSwipe,
                                        onKeepSingle = onKeepSingle,
                                        onSetTimerSingle = onSetTimerSingle,
                                        onCancelTimerSingle = onCancelTimerSingle,
                                        onStageDeleteSingle = onStageDeleteSingle,
                                        onRestoreSingle = onRestoreSingle,
                                        onMoveSingleToAndroidTrash = onMoveSingleToAndroidTrash,
                                        onPermanentDeleteSingle = { id ->
                                            deleteConfirmPrompt = PermanentDeletePrompt.Single(id)
                                        }
                                    )
                                }
                                mode == ViewMode.GRID -> {
                                    MediaGridContent(
                                        columns = gridColumnCount,
                                        items = mediaItems,
                                        rawById = rawById,
                                        uiState = uiState,
                                        nowMillis = nowMillis,
                                        alternateInboxCount = alternateInboxCount,
                                        trashReadyCount = trashReadyCount,
                                        trashAndroidCount = trashAndroidCount,
                                        needsPermissionBanner = needsPermissionBanner,
                                        onRequestMediaPermission = onRequestMediaPermission,
                                        onRequestNotificationPermission = onRequestNotificationPermission,
                                        onImportPhotoPicker = onImportPhotoPicker,
                                        onSelectAll = onSelectAll,
                                        onMoveQueueToAndroidTrash = onMoveAllQueueToAndroidTrash,
                                        onDeleteAllPermanently = {
                                            deleteConfirmPrompt = PermanentDeletePrompt.All(
                                                count = activeTrashCount,
                                                filter = uiState.deletedFilter
                                            )
                                        },
                                        onScanNow = onScanNow,
                                        onTestPopup = onTestPopup,
                                        onSwitchInboxFilter = onSelectInboxFilter,
                                        onSwitchTrashFilter = onSelectTrashFilter,
                                        onDismissInboxGuide = onDismissInboxGuide,
                                        onCardClick = onCardClick,
                                        onCardLongClick = onCardLongClick
                                    )
                                }
                                mode == ViewMode.SWIPE -> {
                                    MediaSwipeContent(
                                        items = swipeMediaItems,
                                        rawById = swipeRawById,
                                        uiState = uiState,
                                        nowMillis = nowMillis,
                                        alternateInboxCount = alternateInboxCount,
                                        trashReadyCount = trashReadyCount,
                                        trashAndroidCount = trashAndroidCount,
                                        noAccessibleMedia = noAccessibleMedia,
                                        onOpenDetail = { entity -> onCardClick(entity) },
                                        onCardSwipe = onCardSwipe,
                                        onApplyDefaultTimer = onApplyDefaultTimer,
                                        onKeepSingle = onKeepSingle,
                                        onSetTimerSingle = onSetTimerSingle,
                                        onStageDeleteSingle = onStageDeleteSingle,
                                        onRestoreSingle = onRestoreSingle,
                                        onMoveSingleToAndroidTrash = onMoveSingleToAndroidTrash,
                                        onPermanentDeleteSingle = { id ->
                                            if (!uiState.isDeletedOperationInProgress) {
                                                deleteConfirmPrompt = PermanentDeletePrompt.Single(id)
                                            }
                                        },
                                        onSwipePermanentDeleteSingle = onPermanentDeleteSingle,
                                        onUndoTrash = onUndoTrash,
                                        onRequestMediaPermission = onRequestMediaPermission,
                                        onImportPhotoPicker = onImportPhotoPicker,
                                        onScanNow = onScanNow,
                                        onSwitchToList = { onSelectViewMode(ViewMode.LIST) },
                                        onSwitchInboxFilter = onSelectInboxFilter,
                                        onSwitchTrashFilter = onSelectTrashFilter
                                    )
                                }
                            }
                        }
                    }

                    // Compact Floating Bulk Action Bar for multi-select mode
                    androidx.compose.animation.AnimatedVisibility(
                        visible = uiState.isSelectionMode,
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        if (uiState.activeTab == HomeTab.DELETED) {
                            val selectedInQueue = uiState.trashFilteredItems.any {
                                it.mediaStoreId in uiState.selectedIds &&
                                    it.lifecycleState == LifecycleState.IN_APP_TRASH
                            }
                            BulkDeletedActionBar(
                                canMoveToAndroidTrash = selectedInQueue,
                                onRestore = onBulkRestoreDeleted,
                                onMoveToAndroidTrash = onBulkMoveDeletedToAndroidTrash,
                                onDeletePermanently = {
                                    deleteConfirmPrompt = PermanentDeletePrompt.Selected(uiState.selectedIds.size)
                                }
                            )
                        } else {
                            BulkMediaActionBar(
                                onKeep = onBulkKeep,
                                onSetTimer = onBulkSetTimer,
                                onDelete = onBulkStageDelete
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSourceSelector) {
        MediaSourceSelector(
            customFolders = uiState.preferences.customFolders,
            safFolderNames = uiState.folderSources.map { it.displayName },
            onDismiss = { showSourceSelector = false },
            onImportViaPhotoPicker = onImportPhotoPicker,
            onManageFoldersInSettings = onOpenManageSources
        )
    }

    if (showInboxHelpDialog) {
        InboxHelpDialog(onDismiss = { showInboxHelpDialog = false })
    }

    deleteConfirmPrompt?.let { prompt ->
        val (title, body, confirmAction) = when (prompt) {
            is PermanentDeletePrompt.Single -> Triple(
                "Delete permanently?",
                "Android will confirm permanent removal from your device. This cannot be undone.",
                { onPermanentDeleteSingle(prompt.id) }
            )
            is PermanentDeletePrompt.Selected -> Triple(
                "Delete ${prompt.count} item${if (prompt.count == 1) "" else "s"}?",
                "Android will confirm permanent removal of the selected items. This cannot be undone.",
                onBulkPermanentDelete
            )
            is PermanentDeletePrompt.All -> Triple(
                "Delete ${prompt.count} item${if (prompt.count == 1) "" else "s"}?",
                "Android will confirm permanent removal of all ${prompt.count} item${if (prompt.count == 1) "" else "s"} in ${prompt.filter.label}. This cannot be undone.",
                onPermanentDeleteAllDeleted
            )
        }
        ShotBinConfirmDialog(
            title = title,
            body = body,
            confirmLabel = "Delete permanently",
            icon = Icons.Rounded.DeleteForever,
            destructive = true,
            onConfirm = {
                deleteConfirmPrompt = null
                confirmAction()
            },
            onDismiss = { deleteConfirmPrompt = null },
            dialogTestTag = "permanent_delete_confirm_dialog",
            confirmTestTag = "permanent_delete_confirm_button",
            dismissTestTag = "permanent_delete_cancel_button"
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxFilterBar(
    selectedFilter: InboxFilter,
    needsReviewCount: Int,
    scheduledCount: Int,
    onSelectFilter: (InboxFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        InboxFilter.NEEDS_REVIEW to "Needs review ($needsReviewCount)",
        InboxFilter.SCHEDULED to "Scheduled ($scheduledCount)"
    )
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("inbox_filter_bar")
    ) {
        options.forEachIndexed { index, (filter, label) ->
            val tag = if (filter == InboxFilter.NEEDS_REVIEW) {
                "inbox_filter_needs_review"
            } else {
                "inbox_filter_scheduled"
            }
            SegmentedButton(
                selected = selectedFilter == filter,
                onClick = { onSelectFilter(filter) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag(tag)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashFilterBar(
    selectedFilter: TrashFilter,
    readyForRemovalCount: Int,
    androidTrashCount: Int,
    onSelectFilter: (TrashFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        TrashFilter.READY_FOR_REMOVAL to "Ready for removal ($readyForRemovalCount)",
        TrashFilter.IN_ANDROID_TRASH to "Android Trash ($androidTrashCount)"
    )
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("trash_filter_bar")
    ) {
        options.forEachIndexed { index, (filter, label) ->
            val tag = if (filter == TrashFilter.READY_FOR_REMOVAL) {
                "trash_filter_ready_for_removal"
            } else {
                "trash_filter_android_trash"
            }
            SegmentedButton(
                selected = selectedFilter == filter,
                onClick = { onSelectFilter(filter) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag(tag)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun InboxActionGuideCard(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("inbox_action_guide_card"),
        shape = ShotBinTokens.CompactCardShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "How Inbox actions work",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("inbox_guide_dismiss_button")
                ) {
                    Text("Got it")
                }
            }
            GuideItemRow(
                icon = Icons.Rounded.DeleteOutline,
                action = "Delete",
                detail = "Delete moves this screenshot into ShotBin's Deleted section. It stays recoverable during ShotBin's safety period."
            )
            GuideItemRow(
                icon = Icons.Rounded.Schedule,
                action = "Timer",
                detail = "Schedules cleanup for later"
            )
            GuideItemRow(
                icon = Icons.Rounded.Bookmark,
                action = "Keep",
                detail = "Saves on your device and protects from cleanup"
            )
        }
    }
}

@Composable
private fun GuideItemRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    action: String,
    detail: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(end = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = if (detail.startsWith(action)) detail else "$action — $detail",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InboxHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("inbox_help_dialog"),
        title = { Text("How ShotBin works") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GuideItemRow(
                    icon = Icons.Rounded.DeleteOutline,
                    action = "Delete",
                    detail = "Delete moves this screenshot into ShotBin's Deleted section. It stays recoverable during ShotBin's safety period."
                )
                GuideItemRow(
                    icon = Icons.Rounded.Schedule,
                    action = "Timer",
                    detail = "Schedules cleanup for later. When the timer expires, it appears in Trash ready for removal."
                )
                GuideItemRow(
                    icon = Icons.Rounded.Bookmark,
                    action = "Keep",
                    detail = "Moves to Saved so it stays on your device and is protected from scheduled cleanup."
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("inbox_help_close_button")
            ) {
                Text("Got it")
            }
        }
    )
}

@Composable
private fun TrashSectionHeader(
    title: String,
    count: Int,
    explanation: String,
    tag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = ShotBinTokens.CompactCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                ShotBinCountPill(
                    text = count.toString(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SavedHeaderBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("saved_header_banner"),
        shape = ShotBinTokens.CompactCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "Your saved screenshots",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "These screenshots are protected from ShotBin's scheduled cleanup and stay stored locally on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActiveFolderFilterBanner(
    folderName: String,
    onClearFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_folder_filter_banner"),
        shape = ShotBinTokens.ControlShape,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = "Folder: $folderName",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onClearFilter,
                modifier = Modifier.testTag("clear_folder_filter_button")
            ) {
                Text("Show all")
            }
        }
    }
}

@Composable
private fun DeletedInlineErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("deleted_inline_error_banner"),
        shape = ShotBinTokens.ControlShape,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("deleted_inline_error_dismiss")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss error",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun DeletedUndoChip(
    message: String,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("deleted_undo_chip"),
        shape = ShotBinTokens.ControlShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Undo,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onUndo,
                modifier = Modifier.testTag("deleted_undo_action_button")
            ) {
                Text("Undo", fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("deleted_undo_dismiss_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss undo",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun MediaListContent(
    items: List<MediaItemUiModel>,
    rawById: Map<Long, ScreenshotEntity>,
    uiState: ShotBinUiState,
    nowMillis: Long,
    alternateInboxCount: Int,
    trashReadyCount: Int,
    trashAndroidCount: Int,
    needsPermissionBanner: Boolean,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    onSelectAll: () -> Unit,
    onMoveQueueToAndroidTrash: () -> Unit,
    onDeleteAllPermanently: () -> Unit,
    onScanNow: () -> Unit,
    onTestPopup: () -> Unit,
    onSwitchInboxFilter: (InboxFilter) -> Unit,
    onSwitchTrashFilter: (TrashFilter) -> Unit,
    onDismissInboxGuide: () -> Unit,
    onCardClick: (ScreenshotEntity) -> Unit,
    onCardLongClick: (ScreenshotEntity) -> Unit,
    onCardSwipe: (ScreenshotEntity, SwipeAction) -> Unit,
    onKeepSingle: (Long) -> Unit,
    onSetTimerSingle: (ScreenshotEntity) -> Unit,
    onCancelTimerSingle: (Long) -> Unit,
    onStageDeleteSingle: (Long) -> Unit,
    onRestoreSingle: (Long) -> Unit,
    onMoveSingleToAndroidTrash: (Long) -> Unit,
    onPermanentDeleteSingle: (Long) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 4.dp,
            bottom = if (uiState.isSelectionMode) 96.dp else 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_list_view")
    ) {
        if (needsPermissionBanner) {
            item(key = "permission_banner") {
                PermissionUnavailableBanner(
                    health = uiState.permissionHealth,
                    onRequestMediaPermission = onRequestMediaPermission,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onImportPhotoPicker = onImportPhotoPicker
                )
            }
        }

        if (uiState.activeTab == HomeTab.PENDING &&
            !uiState.isSelectionMode &&
            !uiState.preferences.inboxGuideDismissed
        ) {
            item(key = "inbox_action_guide_card") {
                InboxActionGuideCard(onDismiss = onDismissInboxGuide)
            }
        }

        if (uiState.activeTab == HomeTab.KEPT && items.isNotEmpty() && !uiState.isSelectionMode) {
            item(key = "saved_header_banner") {
                SavedHeaderBanner()
            }
        }

        if (uiState.activeTab == HomeTab.DELETED && items.isNotEmpty() && !uiState.isSelectionMode) {
            item(key = "deleted_queue_banner") {
                DeletedQueueBanner(
                    activeTrashFilter = uiState.deletedFilter,
                    inQueueCount = trashReadyCount,
                    inAndroidTrashCount = trashAndroidCount,
                    onSelectAll = onSelectAll,
                    onMoveQueueToAndroidTrash = onMoveQueueToAndroidTrash,
                    onDeleteAllPermanently = onDeleteAllPermanently
                )
            }
        }

        if (items.isEmpty()) {
            item(key = "empty_tab_state") {
                MediaEmptyTabState(
                    tab = uiState.activeTab,
                    onScanNow = onScanNow,
                    onImportPhotoPicker = onImportPhotoPicker,
                    onTestPopup = onTestPopup,
                    inboxFilter = uiState.inboxFilter,
                    alternateInboxCount = alternateInboxCount,
                    onSwitchInboxFilter = onSwitchInboxFilter,
                    trashFilter = uiState.deletedFilter,
                    trashReadyForRemovalCount = trashReadyCount,
                    trashAndroidCount = trashAndroidCount,
                    onSwitchTrashFilter = onSwitchTrashFilter
                )
            }
        } else {
            if (uiState.activeTab == HomeTab.DELETED) {
                item(key = "trash_active_section_header_${uiState.deletedFilter.name}") {
                    if (uiState.deletedFilter == TrashFilter.READY_FOR_REMOVAL) {
                        TrashSectionHeader(
                            title = "Ready for removal",
                            count = items.size,
                            explanation = "These screenshots are held by ShotBin for recovery. They may still be present in your Gallery until you choose a final removal action.",
                            tag = "trash_section_ready_for_removal"
                        )
                    } else {
                        TrashSectionHeader(
                            title = "In Android Trash",
                            count = items.size,
                            explanation = "These screenshots have been moved to your device's Trash.",
                            tag = "trash_section_android_trash"
                        )
                    }
                }
            }
            items(
                items = items,
                key = { it.id }
            ) { media ->
                val entity = rawById[media.id] ?: return@items
                MediaListItem(
                    item = media,
                    nowMillis = nowMillis,
                    isSelected = media.id in uiState.selectedIds,
                    isSelectionMode = uiState.isSelectionMode,
                    swipeRightAction = uiState.preferences.swipeRightAction,
                    swipeLeftAction = uiState.preferences.swipeLeftAction,
                    onClick = { onCardClick(entity) },
                    onLongClick = { onCardLongClick(entity) },
                    onSwipeAction = { action -> onCardSwipe(entity, action) },
                    onKeep = { onKeepSingle(media.id) },
                    onSetTimer = { onSetTimerSingle(entity) },
                    onCancelTimer = { onCancelTimerSingle(media.id) },
                    onDelete = { onStageDeleteSingle(media.id) },
                    onRestore = { onRestoreSingle(media.id) },
                    onMoveToAndroidTrash = { onMoveSingleToAndroidTrash(media.id) },
                    onPermanentDelete = { onPermanentDeleteSingle(media.id) }
                )
            }
        }
    }
}

@Composable
private fun MediaGridContent(
    columns: Int,
    items: List<MediaItemUiModel>,
    rawById: Map<Long, ScreenshotEntity>,
    uiState: ShotBinUiState,
    nowMillis: Long,
    alternateInboxCount: Int,
    trashReadyCount: Int,
    trashAndroidCount: Int,
    needsPermissionBanner: Boolean,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    onSelectAll: () -> Unit,
    onMoveQueueToAndroidTrash: () -> Unit,
    onDeleteAllPermanently: () -> Unit,
    onScanNow: () -> Unit,
    onTestPopup: () -> Unit,
    onSwitchInboxFilter: (InboxFilter) -> Unit,
    onSwitchTrashFilter: (TrashFilter) -> Unit,
    onDismissInboxGuide: () -> Unit,
    onCardClick: (ScreenshotEntity) -> Unit,
    onCardLongClick: (ScreenshotEntity) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(
            start = 12.dp,
            end = 12.dp,
            top = 4.dp,
            bottom = if (uiState.isSelectionMode) 96.dp else 16.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_grid_view")
    ) {
        if (needsPermissionBanner) {
            item(span = { GridItemSpan(columns) }, key = "grid_permission_banner") {
                PermissionUnavailableBanner(
                    health = uiState.permissionHealth,
                    onRequestMediaPermission = onRequestMediaPermission,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onImportPhotoPicker = onImportPhotoPicker,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }

        if (uiState.activeTab == HomeTab.PENDING &&
            !uiState.isSelectionMode &&
            !uiState.preferences.inboxGuideDismissed
        ) {
            item(span = { GridItemSpan(columns) }, key = "grid_inbox_action_guide") {
                InboxActionGuideCard(
                    onDismiss = onDismissInboxGuide,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }

        if (uiState.activeTab == HomeTab.KEPT && items.isNotEmpty() && !uiState.isSelectionMode) {
            item(span = { GridItemSpan(columns) }, key = "grid_saved_header") {
                SavedHeaderBanner(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }

        if (uiState.activeTab == HomeTab.DELETED && items.isNotEmpty() && !uiState.isSelectionMode) {
            item(span = { GridItemSpan(columns) }, key = "grid_deleted_banner") {
                DeletedQueueBanner(
                    activeTrashFilter = uiState.deletedFilter,
                    inQueueCount = trashReadyCount,
                    inAndroidTrashCount = trashAndroidCount,
                    onSelectAll = onSelectAll,
                    onMoveQueueToAndroidTrash = onMoveQueueToAndroidTrash,
                    onDeleteAllPermanently = onDeleteAllPermanently,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }

        if (items.isEmpty()) {
            item(span = { GridItemSpan(columns) }, key = "grid_empty_state") {
                MediaEmptyTabState(
                    tab = uiState.activeTab,
                    onScanNow = onScanNow,
                    onImportPhotoPicker = onImportPhotoPicker,
                    onTestPopup = onTestPopup,
                    inboxFilter = uiState.inboxFilter,
                    alternateInboxCount = alternateInboxCount,
                    onSwitchInboxFilter = onSwitchInboxFilter,
                    trashFilter = uiState.deletedFilter,
                    trashReadyForRemovalCount = trashReadyCount,
                    trashAndroidCount = trashAndroidCount,
                    onSwitchTrashFilter = onSwitchTrashFilter
                )
            }
        } else {
            if (uiState.activeTab == HomeTab.DELETED) {
                item(
                    span = { GridItemSpan(columns) },
                    key = "grid_trash_active_header_${uiState.deletedFilter.name}"
                ) {
                    if (uiState.deletedFilter == TrashFilter.READY_FOR_REMOVAL) {
                        TrashSectionHeader(
                            title = "Ready for removal",
                            count = items.size,
                            explanation = "These screenshots are held by ShotBin for recovery. They may still be present in your Gallery until you choose a final removal action.",
                            tag = "trash_section_ready_for_removal",
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    } else {
                        TrashSectionHeader(
                            title = "In Android Trash",
                            count = items.size,
                            explanation = "These screenshots have been moved to your device's Trash.",
                            tag = "trash_section_android_trash",
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            items(
                items = items,
                key = { it.id }
            ) { media ->
                val entity = rawById[media.id] ?: return@items
                MediaGridItem(
                    item = media,
                    nowMillis = nowMillis,
                    isSelected = media.id in uiState.selectedIds,
                    isSelectionMode = uiState.isSelectionMode,
                    onClick = { onCardClick(entity) },
                    onLongClick = { onCardLongClick(entity) }
                )
            }
        }
    }
}

@Composable
private fun MediaSwipeContent(
    items: List<MediaItemUiModel>,
    rawById: Map<Long, ScreenshotEntity>,
    uiState: ShotBinUiState,
    nowMillis: Long,
    alternateInboxCount: Int,
    trashReadyCount: Int,
    trashAndroidCount: Int,
    noAccessibleMedia: Boolean,
    onOpenDetail: (ScreenshotEntity) -> Unit,
    onCardSwipe: (ScreenshotEntity, SwipeAction) -> Unit,
    onApplyDefaultTimer: (Long) -> Unit,
    onKeepSingle: (Long) -> Unit,
    onSetTimerSingle: (ScreenshotEntity) -> Unit,
    onStageDeleteSingle: (Long) -> Unit,
    onRestoreSingle: (Long) -> Unit,
    onMoveSingleToAndroidTrash: (Long) -> Unit,
    onPermanentDeleteSingle: (Long) -> Unit,
    onSwipePermanentDeleteSingle: (Long) -> Unit,
    onUndoTrash: () -> Unit,
    onRequestMediaPermission: () -> Unit,
    onImportPhotoPicker: () -> Unit,
    onScanNow: () -> Unit,
    onSwitchToList: () -> Unit,
    onSwitchInboxFilter: (InboxFilter) -> Unit,
    onSwitchTrashFilter: (TrashFilter) -> Unit
) {
    val semantic = LocalShotBinColors.current
    var isGestureCommitting by remember(uiState.activeTab, uiState.inboxFilter, uiState.deletedFilter) { mutableStateOf(false) }
    var activeDeletedId by rememberSaveable(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf<Long?>(null)
    }
    var isDeletedGesturePending by remember(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf(false)
    }
    var lastDeletedTriggerWasSwipe by remember(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf(false)
    }
    var exitingDeletedCard by remember(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf<ExitingDeletedCardState?>(null)
    }
    var lastObservedDeletedMedia by remember(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf<MediaItemUiModel?>(null)
    }
    var lastObservedOutcomeId by remember(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf<Long?>(null)
    }
    var lastExitedOutcomeId by remember(uiState.activeTab, uiState.deletedFilter) {
        mutableStateOf<Long?>(null)
    }

    LaunchedEffect(uiState.deletedActionOutcome?.eventId, items) {
        val outcome = uiState.deletedActionOutcome ?: return@LaunchedEffect
        if (outcome.eventId != lastObservedOutcomeId) {
            lastObservedOutcomeId = outcome.eventId
            isDeletedGesturePending = false
        }

        if (outcome.status == DeletedActionStatus.SUCCEEDED && outcome.eventId != lastExitedOutcomeId) {
            val prev = lastObservedDeletedMedia
            if (prev != null &&
                prev.id in outcome.mediaIds &&
                items.none { it.id == prev.id }
            ) {
                lastExitedOutcomeId = outcome.eventId
                exitingDeletedCard = ExitingDeletedCardState(
                    item = prev,
                    action = outcome.action,
                    startedFromSwipe = lastDeletedTriggerWasSwipe
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("home_swipe_view"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (noAccessibleMedia) {
            NoAccessibleMediaState(
                onRequestMediaPermission = onRequestMediaPermission,
                onImportPhotoPicker = onImportPhotoPicker
            )
            return
        }

        if (items.isEmpty()) {
            val exiting = exitingDeletedCard
            if (uiState.activeTab == HomeTab.DELETED && exiting != null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    SwipeModeEmptyState(
                        tab = uiState.activeTab,
                        onScanNow = onScanNow,
                        onSwitchToList = onSwitchToList,
                        trashFilter = uiState.deletedFilter,
                        trashReadyForRemovalCount = trashReadyCount,
                        trashAndroidCount = trashAndroidCount,
                        onSwitchTrashFilter = onSwitchTrashFilter
                    )
                    DeletedSwipeExitingCard(
                        item = exiting.item,
                        action = exiting.action,
                        nowMillis = nowMillis,
                        startedFromSwipe = exiting.startedFromSwipe,
                        onAnimationFinished = { exitingDeletedCard = null }
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    SwipeModeEmptyState(
                        tab = uiState.activeTab,
                        onScanNow = onScanNow,
                        onSwitchToList = onSwitchToList,
                        inboxFilter = uiState.inboxFilter,
                        alternateInboxCount = alternateInboxCount,
                        onSwitchInboxFilter = onSwitchInboxFilter,
                        trashFilter = uiState.deletedFilter,
                        trashReadyForRemovalCount = trashReadyCount,
                        trashAndroidCount = trashAndroidCount,
                        onSwitchTrashFilter = onSwitchTrashFilter
                    )
                }
            }
            return
        }

        AnimatedVisibility(
            visible = uiState.swipeConfirmation != null && uiState.activeTab != HomeTab.DELETED,
            enter = fadeIn(tween(150)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically { -it / 2 }
        ) {
            uiState.swipeConfirmation?.let { feedback ->
                Surface(
                    shape = ShotBinTokens.PillShape,
                    color = semantic.timerContainer,
                    contentColor = semantic.onTimerContainer,
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .testTag("swipe_confirmation_feedback")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = feedback.message,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        if (uiState.activeTab == HomeTab.DELETED) {
            val resolvedIndex = activeDeletedId?.let { targetId ->
                items.indexOfFirst { it.id == targetId }
            }?.takeIf { it >= 0 } ?: 0
            val currentMedia = items[resolvedIndex]
            val nextMedia = items.getOrNull(resolvedIndex + 1)
            val currentEntity = rawById[currentMedia.id] ?: return

            LaunchedEffect(currentMedia.id) {
                activeDeletedId = currentMedia.id
                lastObservedDeletedMedia = currentMedia
                if (!uiState.isDeletedOperationInProgress) {
                    isDeletedGesturePending = false
                }
            }

            val deletedActionsLocked = uiState.isDeletedOperationInProgress || isDeletedGesturePending

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                DeletedSwipeDeckCard(
                    item = currentMedia,
                    nextItem = nextMedia,
                    currentIndex = resolvedIndex,
                    totalCount = items.size,
                    nowMillis = nowMillis,
                    operationInProgress = uiState.isDeletedOperationInProgress,
                    actionOutcome = uiState.deletedActionOutcome,
                    showDirectionHints = false,
                    handleExitAnimationInternally = false,
                    onPendingGestureChange = { isDeletedGesturePending = it },
                    onSwipeRestore = { swipedModel ->
                        lastDeletedTriggerWasSwipe = true
                        onRestoreSingle(swipedModel.id)
                    },
                    onSwipeMoveToAndroidTrash = { swipedModel ->
                        lastDeletedTriggerWasSwipe = true
                        onMoveSingleToAndroidTrash(swipedModel.id)
                    },
                    onSwipePermanentDelete = { swipedModel ->
                        lastDeletedTriggerWasSwipe = true
                        onSwipePermanentDeleteSingle(swipedModel.id)
                    },
                    onOpenDetail = { onOpenDetail(currentEntity) },
                    modifier = Modifier.fillMaxSize()
                )

                val exiting = exitingDeletedCard
                if (exiting != null && exiting.item.id != currentMedia.id) {
                    DeletedSwipeExitingCard(
                        item = exiting.item,
                        action = exiting.action,
                        nowMillis = nowMillis,
                        startedFromSwipe = exiting.startedFromSwipe,
                        onAnimationFinished = { exitingDeletedCard = null }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            MediaActionBar(
                isAlreadyKept = false,
                hasActiveTimer = false,
                isDeletedItem = true,
                isInShotBinQueue = currentMedia.isInShotBinQueue,
                canUndoTrash = false,
                actionsEnabled = !deletedActionsLocked,
                showDirectionHints = true,
                onKeep = {},
                onStartTimer = {},
                onDelete = {},
                onRestore = {
                    lastDeletedTriggerWasSwipe = false
                    onRestoreSingle(currentMedia.id)
                },
                onMoveToAndroidTrash = {
                    lastDeletedTriggerWasSwipe = false
                    onMoveSingleToAndroidTrash(currentMedia.id)
                },
                onPermanentDelete = {
                    lastDeletedTriggerWasSwipe = false
                    onPermanentDeleteSingle(currentMedia.id)
                },
                onUndo = onUndoTrash,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        } else {
            val currentMedia = items.first()
            val nextMedia = items.getOrNull(1)
            val currentEntity = rawById[currentMedia.id] ?: return

            LaunchedEffect(currentMedia.id) {
                isGestureCommitting = false
            }

            MediaSwipeCard(
                item = currentMedia,
                nextItem = nextMedia,
                currentIndex = 0,
                totalCount = items.size,
                nowMillis = nowMillis,
                swipeLeftAction = uiState.preferences.swipeLeftAction,
                swipeRightAction = uiState.preferences.swipeRightAction,
                defaultTimerMillis = uiState.preferences.defaultTimerMillis,
                gesturesEnabled = !currentMedia.isDeletedItem,
                interactionLocked = isGestureCommitting ||
                    uiState.isDeletedOperationInProgress ||
                    uiState.timerPickerTargetIds.isNotEmpty(),
                deleteResetEventId = uiState.inboxDeleteResetEventId,
                showDirectionHints = false,
                onCommitStateChange = { isGestureCommitting = it },
                onOpenDetail = { onOpenDetail(currentEntity) },
                onApplyDefaultTimer = { swipedModel ->
                    onApplyDefaultTimer(swipedModel.id)
                },
                onExecuteSwipeAction = { swipedModel, action ->
                    val targetEntity = rawById[swipedModel.id] ?: currentEntity
                    onCardSwipe(targetEntity, action)
                },
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.height(6.dp))

            MediaActionBar(
                isAlreadyKept = currentMedia.lifecycleState == LifecycleState.KEPT,
                hasActiveTimer = currentMedia.lifecycleState == LifecycleState.TIMED,
                isDeletedItem = false,
                isInShotBinQueue = currentMedia.isInShotBinQueue,
                canUndoTrash = false,
                swipeLeftAction = uiState.preferences.swipeLeftAction,
                swipeRightAction = uiState.preferences.swipeRightAction,
                defaultTimerMillis = uiState.preferences.defaultTimerMillis,
                actionsEnabled = !isGestureCommitting,
                showDirectionHints = true,
                onKeep = { onKeepSingle(currentMedia.id) },
                onStartTimer = { onSetTimerSingle(currentEntity) },
                onDelete = { onStageDeleteSingle(currentMedia.id) },
                onRestore = { onRestoreSingle(currentMedia.id) },
                onMoveToAndroidTrash = { onMoveSingleToAndroidTrash(currentMedia.id) },
                onPermanentDelete = { onPermanentDeleteSingle(currentMedia.id) },
                onUndo = onUndoTrash,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolbarIconWithTooltip(
    tooltip: String,
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true,
    icon: @Composable () -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState()
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(48.dp)
                .testTag(testTag)
        ) {
            icon()
        }
    }
}

private data class ExitingDeletedCardState(
    val item: MediaItemUiModel,
    val action: DeletedActionType,
    val startedFromSwipe: Boolean
)

private fun tabIcon(tab: HomeTab, selected: Boolean) = when (tab) {
    HomeTab.PENDING -> if (selected) Icons.Rounded.Inbox else Icons.Outlined.Inbox
    HomeTab.DELETED -> if (selected) Icons.Rounded.Delete else Icons.Outlined.Delete
    HomeTab.KEPT -> if (selected) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder
}
