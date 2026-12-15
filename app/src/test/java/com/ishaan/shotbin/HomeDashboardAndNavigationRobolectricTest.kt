package com.ishaan.shotbin

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.DeletionEventEntity
import com.ishaan.shotbin.data.local.DeletionEventType
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.ItemsDeletedCountingRule
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.AnalyticsCalculator
import com.ishaan.shotbin.domain.AnalyticsMetric
import com.ishaan.shotbin.domain.AnalyticsPeriod
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.FolderSourceUiModel
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.PendingFolderConfirmation
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.screens.ManageSourcesScreen
import com.ishaan.shotbin.ui.screens.SettingsScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeDashboardAndNavigationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `home dashboard hides bottom bar shows empty journey message and invokes hero and folder actions`() {
        var heroClicked = false
        var chooseFolderClicked = false
        var manageSourcesClicked = false
        var settingsClicked = false
        var selectedPeriod by mutableStateOf(AnalyticsPeriod.ALL_TIME)
        var selectedMetric by mutableStateOf(AnalyticsMetric.ITEMS_DELETED)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeDashboardScreen(
                    uiState = ShotBinUiState(
                        preferencesLoaded = true,
                        analyticsPeriod = selectedPeriod,
                        analyticsMetric = selectedMetric,
                        analyticsSnapshot = AnalyticsCalculator.calculate(
                            events = emptyList(),
                            period = selectedPeriod,
                            countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH
                        )
                    ),
                    snackbarHostState = snackbar,
                    onCleanScreenshots = { heroClicked = true },
                    onChooseFolder = { chooseFolderClicked = true },
                    onOpenManageSources = { manageSourcesClicked = true },
                    onOpenSettings = { settingsClicked = true },
                    onScanNow = {},
                    onSelectAnalyticsPeriod = { selectedPeriod = it },
                    onSelectAnalyticsMetric = { selectedMetric = it },
                    onConfirmCleanFolderNow = {},
                    onDismissFolderDialog = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Home dashboard must NOT show the 3-tab bottom bar
        composeRule.onNodeWithTag("home_dashboard_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_pending").assertDoesNotExist()
        composeRule.onNodeWithTag("tab_deleted").assertDoesNotExist()
        composeRule.onNodeWithTag("tab_kept").assertDoesNotExist()

        // Hero card and folder actions
        composeRule.onNodeWithTag("home_clean_screenshots_hero").assertIsDisplayed().performClick()
        assertTrue(heroClicked)

        composeRule.onNodeWithTag("home_choose_folder_button").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(chooseFolderClicked)

        composeRule.onNodeWithTag("home_manage_sources_button").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(manageSourcesClicked)

        composeRule.onNodeWithTag("dashboard_settings_button").performScrollTo().performClick()
        assertTrue(settingsClicked)

        // Period dropdown & Connected Button Group metric toggle
        composeRule.onNodeWithTag("analytics_period_dropdown").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("period_option_today").performClick()
        composeRule.waitForIdle()
        assertEquals(AnalyticsPeriod.TODAY, selectedPeriod)

        composeRule.onNodeWithTag("metric_btn_storage_reclaimed").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AnalyticsMetric.STORAGE_RECLAIMED, selectedMetric)

        // Empty analytics chart displays calm honest message
        composeRule.onNodeWithTag("analytics_chart_empty_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Your cleanup journey starts here.").assertIsDisplayed()
    }

    @Test
    fun `home dashboard renders real analytics stats and folder confirmation dialog in dark theme`() {
        val now = System.currentTimeMillis()
        val events = listOf(
            DeletionEventEntity(
                id = 1L,
                mediaStoreId = 10L,
                sourceId = DEFAULT_SCREENSHOT_SOURCE_ID,
                eventType = DeletionEventType.PERMANENTLY_DELETED,
                bytesReclaimed = 2L * 1024L * 1024L,
                occurredAtMillis = now - 60_000L
            )
        )
        var cleanNowTapped = false
        var laterTapped = false

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeDashboardScreen(
                    uiState = ShotBinUiState(
                        preferencesLoaded = true,
                        analyticsPeriod = AnalyticsPeriod.ALL_TIME,
                        analyticsMetric = AnalyticsMetric.ITEMS_DELETED,
                        analyticsSnapshot = AnalyticsCalculator.calculate(
                            events = events,
                            period = AnalyticsPeriod.ALL_TIME,
                            countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH,
                            nowMillis = now
                        ),
                        pendingFolderConfirmation = PendingFolderConfirmation(
                            sourceId = "saf_receipts",
                            displayName = "Receipts",
                            relativePathHint = "Pictures/Receipts/",
                            discoveredCount = 5,
                            hasAccess = true
                        )
                    ),
                    snackbarHostState = snackbar,
                    onCleanScreenshots = {},
                    onChooseFolder = {},
                    onOpenManageSources = {},
                    onOpenSettings = {},
                    onScanNow = {},
                    onSelectAnalyticsPeriod = {},
                    onSelectAnalyticsMetric = {},
                    onConfirmCleanFolderNow = { cleanNowTapped = true },
                    onDismissFolderDialog = { laterTapped = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_selected_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Folder added: Receipts").assertIsDisplayed()
        composeRule.onNodeWithTag("folder_dialog_clean_now").performClick()
        assertTrue(cleanNowTapped)
        composeRule.onNodeWithTag("folder_dialog_later").performClick()
        assertTrue(laterTapped)
    }

    @Test
    fun `workspace ShotBin logo returns home and active folder filter banner clears filter`() {
        var navigatedHome = false
        var clearedFilter = false

        val filteredItem = ScreenshotEntity(
            mediaStoreId = 501L,
            contentUri = "shotbin://receipt/501",
            displayName = "Receipt_501.png",
            relativePath = "Pictures/Receipts/",
            dateAddedMillis = 1_700_000_000_000L,
            detectedAtMillis = 1_700_000_000_000L,
            lifecycleState = LifecycleState.PENDING_DECISION,
            sourceId = "saf_receipts"
        )

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeScreen(
                    uiState = ShotBinUiState(
                        pending = listOf(filteredItem),
                        activeTab = HomeTab.PENDING,
                        activeFolderFilterSourceId = "saf_receipts",
                        activeFolderFilterName = "Receipts",
                        preferences = UserPreferences(viewMode = ViewMode.SWIPE),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = snackbar,
                    onSelectTab = {},
                    onSelectViewMode = {},
                    onOpenSettings = {},
                    onScanNow = {},
                    onImportPhotoPicker = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onCardClick = {},
                    onCardLongClick = {},
                    onCardSwipe = { _, _ -> },
                    onKeepSingle = {},
                    onSetTimerSingle = {},
                    onStageDeleteSingle = {},
                    onRestoreSingle = {},
                    onMoveSingleToAndroidTrash = {},
                    onPermanentDeleteSingle = {},
                    onUndoTrash = {},
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = {},
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {},
                    onNavigateHome = { navigatedHome = true },
                    onClearFolderFilter = { clearedFilter = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("workspace_brand_home_button").assertIsDisplayed().performClick()
        assertTrue(navigatedHome)

        composeRule.onNodeWithTag("active_folder_filter_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Folder: Receipts").assertIsDisplayed()
        composeRule.onNodeWithTag("clear_folder_filter_button").performClick()
        assertTrue(clearedFilter)
    }

    @Test
    fun `manage sources screen displays connected and revoked folders with reconnect and safe remove`() {
        var reconnectClicked = false
        var removedSourceId: String? = null

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                ManageSourcesScreen(
                    folderSources = listOf(
                        FolderSourceUiModel(
                            sourceId = "saf_memes",
                            treeUri = "content://tree/memes",
                            displayName = "Memes",
                            relativePathHint = "Pictures/Memes/",
                            hasAccess = true,
                            trackedItemCount = 12
                        ),
                        FolderSourceUiModel(
                            sourceId = "saf_old",
                            treeUri = "content://tree/old",
                            displayName = "OldFolder",
                            relativePathHint = "Downloads/OldFolder/",
                            hasAccess = false,
                            trackedItemCount = 3
                        )
                    ),
                    legacyCustomFolders = emptySet(),
                    defaultScreenshotCount = 4,
                    permissionHealth = PermissionHealth(
                        mediaAccessLevel = MediaAccessLevel.FULL,
                        notificationsGranted = true,
                        overlayGranted = false
                    ),
                    onNavigateBack = {},
                    onAddSafFolder = {},
                    onReconnectFolder = { reconnectClicked = true },
                    onRemoveSafFolder = { removedSourceId = it },
                    onRemoveLegacyCustomFolder = {},
                    onRequestMediaPermission = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("manage_sources_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Memes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("OldFolder").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Access revoked").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("reconnect_folder_source_saf_old").performScrollTo().performClick()
        assertTrue(reconnectClicked)

        composeRule.onNodeWithTag("remove_folder_source_saf_memes").performScrollTo().performClick()
        assertEquals("saf_memes", removedSourceId)
    }

    @Test
    fun `settings screen exposes Items Deleted counting rule and Manage Sources shortcut`() {
        var selectedRule by mutableStateOf(ItemsDeletedCountingRule.ON_ANDROID_TRASH)
        var openedSources = false

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                SettingsScreen(
                    preferences = UserPreferences(itemsDeletedCountingRule = selectedRule),
                    permissionHealth = PermissionHealth(
                        mediaAccessLevel = MediaAccessLevel.FULL,
                        notificationsGranted = true,
                        overlayGranted = false
                    ),
                    onNavigateBack = {},
                    onSetDefaultTimer = {},
                    onSetDeletionMode = {},
                    onSetSwipeRight = {},
                    onSetSwipeLeft = {},
                    onSetThemeMode = {},
                    onSetDynamicColor = {},
                    onAddCustomFolder = {},
                    onRemoveCustomFolder = {},
                    onSetAnonymousCrashDiag = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onOpenOverlaySettings = {},
                    onTestPopup = {},
                    onScanNow = {},
                    onSetItemsDeletedCountingRule = { selectedRule = it },
                    onOpenManageSources = { openedSources = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("counting_rule_on_permanent_delete").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ItemsDeletedCountingRule.ON_PERMANENT_DELETE, selectedRule)

        composeRule.onNodeWithTag("settings_manage_sources_button").performScrollTo().performClick()
        assertTrue(openedSources)
    }

    @Test
    fun `action guide info card renders and dismisses independently across Inbox, Saved, and Trash`() {
        var inboxDismissed = mutableStateOf(false)
        var savedDismissed = mutableStateOf(false)
        var trashDismissed = mutableStateOf(false)
        var tab = mutableStateOf(HomeTab.PENDING)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                com.ishaan.shotbin.ui.screens.HomeScreen(
                    uiState = ShotBinUiState(
                        activeTab = tab.value,
                        preferences = UserPreferences(
                            inboxGuideDismissed = inboxDismissed.value,
                            savedGuideDismissed = savedDismissed.value,
                            trashGuideDismissed = trashDismissed.value
                        ),
                        preferencesLoaded = true
                    ),
                    snackbarHostState = androidx.compose.material3.SnackbarHostState(),
                    onSelectTab = { tab.value = it },
                    onSelectViewMode = {},
                    onOpenSettings = {},
                    onScanNow = {},
                    onImportPhotoPicker = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onCardClick = {},
                    onCardLongClick = {},
                    onCardSwipe = { _, _ -> },
                    onKeepSingle = {},
                    onSetTimerSingle = {},
                    onStageDeleteSingle = {},
                    onRestoreSingle = {},
                    onMoveSingleToAndroidTrash = {},
                    onPermanentDeleteSingle = {},
                    onUndoTrash = {},
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = {},
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {},
                    onDismissSectionGuide = { dismissedTab ->
                        when (dismissedTab) {
                            HomeTab.PENDING -> inboxDismissed.value = true
                            HomeTab.KEPT -> savedDismissed.value = true
                            HomeTab.DELETED -> trashDismissed.value = true
                        }
                    }
                )
            }
        }

        // Dismiss Inbox only -> Saved and Trash remain visible
        composeRule.onNodeWithTag("inbox_action_guide_card").assertIsDisplayed()
        composeRule.onNodeWithTag("inbox_guide_dismiss_button").performClick()
        composeRule.waitForIdle()
        assertTrue(inboxDismissed.value)
        composeRule.onNodeWithTag("inbox_action_guide_card").assertDoesNotExist()

        tab.value = HomeTab.KEPT
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inbox_action_guide_card").assertIsDisplayed()
        composeRule.onNodeWithTag("inbox_guide_dismiss_button").performClick()
        composeRule.waitForIdle()
        assertTrue(savedDismissed.value)

        tab.value = HomeTab.DELETED
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inbox_action_guide_card").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace_header_back_arrow").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace_brand_home_button").assertIsDisplayed()
    }
}
