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
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeViewModesRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItems(): List<ScreenshotEntity> = listOf(
        ScreenshotEntity(
            mediaStoreId = 1L,
            contentUri = "shotbin://sample/1",
            displayName = "Screenshot_20261205_extremely_long_filename_to_verify_clean_truncation_behavior_across_all_views.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = 1_700_000_000_000L,
            detectedAtMillis = 1_700_000_000_000L,
            lifecycleState = LifecycleState.TIMED,
            timerDurationMillis = 3_600_000L,
            expiresAtMillis = System.currentTimeMillis() + 300_000L
        ),
        ScreenshotEntity(
            mediaStoreId = 2L,
            contentUri = "shotbin://sample/2",
            displayName = "Screenshot_20261205_second.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = 1_700_000_000_000L,
            detectedAtMillis = 1_700_000_000_000L,
            lifecycleState = LifecycleState.PENDING_DECISION
        )
    )

    @Test
    fun `switching between List Grid and Swipe preserves items and renders each mode`() {
        val items = sampleItems()
        var activeMode by mutableStateOf(ViewMode.LIST)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeScreen(
                    uiState = ShotBinUiState(
                        pending = items,
                        activeTab = HomeTab.PENDING,
                        preferences = UserPreferences(viewMode = activeMode),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = snackbar,
                    onSelectTab = {},
                    onSelectViewMode = { activeMode = it },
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
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_list_view").assertIsDisplayed()
        // Default Inbox filter shows Needs review (id=2); Scheduled holds TIMED item (id=1)
        composeRule.onNodeWithTag("media_list_item_2").assertIsDisplayed()

        // Verify exact 3 bottom nav tabs: Inbox, Trash, Saved (no Expired)
        composeRule.onNodeWithTag("tab_pending").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_deleted").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_kept").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_expired").assertDoesNotExist()

        // Switch to 3-column Grid View
        composeRule.onNodeWithTag("view_mode_grid").performClick()
        composeRule.waitForIdle()
        assertEquals(ViewMode.GRID, activeMode)
        composeRule.onNodeWithTag("home_grid_view").assertIsDisplayed()
        composeRule.onNodeWithTag("media_grid_item_2").assertIsDisplayed()

        // Switch to Polaroid Swipe View
        composeRule.onNodeWithTag("view_mode_swipe").performClick()
        composeRule.waitForIdle()
        assertEquals(ViewMode.SWIPE, activeMode)
        composeRule.onNodeWithTag("home_swipe_view").assertIsDisplayed()
        composeRule.onNodeWithTag("media_swipe_card_2").assertIsDisplayed()
        composeRule.onNodeWithText("1 of 1").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_keep").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_timer").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_delete").assertIsDisplayed()

        // Underlying items remain untouched
        assertEquals(LifecycleState.TIMED, items[0].lifecycleState)
        assertEquals(LifecycleState.PENDING_DECISION, items[1].lifecycleState)
    }

    @Test
    fun `empty swipe state and empty deleted bin render cleanly in light theme`() {
        var activeTab by mutableStateOf(HomeTab.PENDING)
        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeScreen(
                    uiState = ShotBinUiState(
                        pending = emptyList(),
                        deleted = emptyList(),
                        activeTab = activeTab,
                        preferences = UserPreferences(viewMode = ViewMode.SWIPE),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = false
                        )
                    ),
                    snackbarHostState = snackbar,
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
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("swipe_mode_empty_state").assertIsDisplayed()

        composeRule.onNodeWithTag("tab_deleted").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your Trash is empty").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Screenshots you delete from Inbox or whose cleanup timers expire appear here for recovery or final removal."
        ).assertIsDisplayed()
    }
}
