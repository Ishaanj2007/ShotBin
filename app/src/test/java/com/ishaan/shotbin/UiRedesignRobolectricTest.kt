package com.ishaan.shotbin

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.screens.SettingsScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UiRedesignRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `home dashboard renders compact header hero folder actions and analytics without bottom nav`() {
        var scanClicked = false
        var heroClicked = false
        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.LAVENDER_PULSE,
                themeMode = ThemeMode.LIGHT,
                animateTransitions = false
            ) {
                HomeDashboardScreen(
                    uiState = ShotBinUiState(
                        preferencesLoaded = true,
                        pending = listOf(sampleItem(1L, LifecycleState.TIMED))
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onCleanScreenshots = { heroClicked = true },
                    onChooseFolder = {},
                    onOpenManageSources = {},
                    onOpenSettings = {},
                    onScanNow = { scanClicked = true },
                    onSelectAnalyticsPeriod = {},
                    onSelectAnalyticsMetric = {},
                    onConfirmCleanFolderNow = {},
                    onDismissFolderDialog = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_brand_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_scan_button").assertIsDisplayed().performClick()
        assertTrue(scanClicked)

        composeRule.onNodeWithTag("home_clean_screenshots_hero").assertIsDisplayed().performClick()
        assertTrue(heroClicked)

        composeRule.onNodeWithTag("home_choose_folder_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_manage_sources_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("stat_card_items_deleted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("stat_card_storage_reclaimed").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("tab_pending").assertDoesNotExist()
    }

    @Test
    fun `workspace top bar reflects active tab title count pill and home navigation`() {
        var activeTab by mutableStateOf(HomeTab.PENDING)
        var homeClicks = 0

        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.entries[1],
                themeMode = ThemeMode.DARK,
                animateTransitions = false
            ) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        preferencesLoaded = true,
                        preferences = UserPreferences(viewMode = ViewMode.LIST),
                        activeTab = activeTab,
                        pending = listOf(
                            sampleItem(1L, LifecycleState.TIMED),
                            sampleItem(2L, LifecycleState.PENDING_DECISION)
                        ),
                        deleted = listOf(sampleItem(3L, LifecycleState.IN_APP_TRASH)),
                        kept = emptyList(),
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = false
                        )
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = { activeTab = it },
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
                    onNavigateHome = { homeClicks++ }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("workspace_destination_title").assertTextEquals("Inbox")
        composeRule.onNodeWithTag("workspace_destination_count").assertTextEquals("2")

        composeRule.onNodeWithTag("tab_deleted").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("workspace_destination_title").assertTextEquals("Trash")
        composeRule.onNodeWithTag("workspace_destination_count").assertTextEquals("1")

        composeRule.onNodeWithTag("tab_kept").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("workspace_destination_title").assertTextEquals("Saved")
        composeRule.onNodeWithTag("workspace_destination_count").assertDoesNotExist()

        composeRule.onNodeWithTag("workspace_brand_home_button").performClick()
        assertEquals(1, homeClicks)
    }

    @Test
    fun `deleted tab permanent clear opens themed confirmation dialog before deleting`() {
        var permanentDeleteAllCalled = false

        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.entries[2],
                themeMode = ThemeMode.DARK,
                animateTransitions = false
            ) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        preferencesLoaded = true,
                        preferences = UserPreferences(viewMode = ViewMode.LIST),
                        activeTab = HomeTab.DELETED,
                        deleted = listOf(sampleItem(10L, LifecycleState.IN_APP_TRASH)),
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = false
                        )
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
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
                    onPermanentDeleteAllDeleted = { permanentDeleteAllCalled = true },
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_purge_all_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertIsDisplayed()
        assertFalse(permanentDeleteAllCalled)

        // Dismiss cancels safely
        composeRule.onNodeWithTag("permanent_delete_cancel_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertDoesNotExist()
        assertFalse(permanentDeleteAllCalled)

        // Confirm invokes callback
        composeRule.onNodeWithTag("deleted_purge_all_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_button").performClick()
        composeRule.waitForIdle()
        assertTrue(permanentDeleteAllCalled)
    }

    @Test
    fun `settings screen shows four organized sections with appearance first and no apply button`() {
        val preset = ThemePreset.entries[3]
        composeRule.setContent {
            ShotBinTheme(
                themePreset = preset,
                themeMode = ThemeMode.LIGHT,
                animateTransitions = false
            ) {
                SettingsScreen(
                    preferences = UserPreferences(themePreset = preset),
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
                    onAddCustomFolder = {},
                    onRemoveCustomFolder = {},
                    onSetAnonymousCrashDiag = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onOpenOverlaySettings = {},
                    onTestPopup = {},
                    onScanNow = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_gallery_grid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Media sources").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cleanup behaviour").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Permissions & about").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Apply").assertDoesNotExist()
    }

    private fun sampleItem(id: Long, state: LifecycleState): ScreenshotEntity {
        val now = System.currentTimeMillis()
        return ScreenshotEntity(
            mediaStoreId = id,
            contentUri = "content://media/external/images/media/$id",
            displayName = "Screenshot_$id.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = now - 60_000L,
            detectedAtMillis = now - 30_000L,
            sizeBytes = 250_000L,
            lifecycleState = state,
            expiresAtMillis = if (state == LifecycleState.TIMED) now + 3_600_000L else null,
            trashedAtMillis = if (state == LifecycleState.IN_APP_TRASH) now - 5_000L else null
        )
    }
}
