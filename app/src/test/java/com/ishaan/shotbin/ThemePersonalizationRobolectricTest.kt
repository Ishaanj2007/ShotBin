package com.ishaan.shotbin

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.ItemsDeletedCountingRule
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.AnalyticsCalculator
import com.ishaan.shotbin.domain.AnalyticsPeriod
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.screens.ManageSourcesScreen
import com.ishaan.shotbin.ui.screens.SettingsScreen
import com.ishaan.shotbin.ui.theme.CuratedThemes
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemePersonalizationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `settings theme gallery renders all 7 presets and switches themes and modes instantaneously without apply button`() {
        var activePreset by mutableStateOf(ThemePreset.LAVENDER_PULSE)
        var activeMode by mutableStateOf(ThemeMode.LIGHT)
        var observedScheme: ColorScheme? = null

        composeRule.setContent {
            ShotBinTheme(
                themePreset = activePreset,
                themeMode = activeMode,
                animateTransitions = false
            ) {
                observedScheme = MaterialTheme.colorScheme
                SettingsScreen(
                    preferences = UserPreferences(
                        themePreset = activePreset,
                        themeMode = activeMode
                    ),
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
                    onSetThemeMode = { activeMode = it },
                    onSetThemePreset = { activePreset = it },
                    onSetDynamicColor = {},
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

        // Default theme is Lavender Pulse Light
        assertEquals(CuratedThemes.LavenderPulseLight.primary, observedScheme?.primary)
        assertEquals(CuratedThemes.LavenderPulseLight.background, observedScheme?.background)

        // All 7 cards exist in the 2-column gallery
        composeRule.onNodeWithTag("theme_gallery_grid").performScrollTo().assertIsDisplayed()
        ThemePreset.entries.forEach { preset ->
            composeRule.onNodeWithTag("theme_card_${preset.name.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
        }

        // Lavender Pulse starts selected with checkmark badge
        composeRule.onNodeWithTag("theme_card_lavender_pulse").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("theme_selected_badge_lavender_pulse", useUnmergedTree = true)
            .assertIsDisplayed()

        // No Apply button exists (instant switching)
        composeRule.onNodeWithText("Apply").assertDoesNotExist()

        // Tapping each curated theme immediately updates active ColorScheme
        val curatedToTest = listOf(
            ThemePreset.OCEAN_MIST to CuratedThemes.OceanMistLight,
            ThemePreset.PEACH_EMBER to CuratedThemes.PeachEmberLight,
            ThemePreset.SAKURA_BLOOM to CuratedThemes.SakuraBloomLight,
            ThemePreset.MINT_GROVE to CuratedThemes.MintGroveLight,
            ThemePreset.SOLAR_CITRUS to CuratedThemes.SolarCitrusLight
        )
        curatedToTest.forEach { (preset, expectedLightScheme) ->
            composeRule.onNodeWithTag("theme_card_${preset.name.lowercase()}")
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
            assertEquals(preset, activePreset)
            assertEquals(expectedLightScheme.primary, observedScheme?.primary)
            assertEquals(expectedLightScheme.background, observedScheme?.background)
        }

        // Switching Appearance Mode to Dark keeps Solar Citrus selected and applies Dark scheme
        composeRule.onNodeWithTag("theme_dark").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, activeMode)
        assertEquals(ThemePreset.SOLAR_CITRUS, activePreset)
        assertEquals(CuratedThemes.SolarCitrusDark.primary, observedScheme?.primary)
        assertEquals(CuratedThemes.SolarCitrusDark.background, observedScheme?.background)

        // Selecting Material You updates active preset without crashing
        composeRule.onNodeWithTag("theme_card_material_you").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ThemePreset.MATERIAL_YOU, activePreset)
        assertNotNull(observedScheme)

        // Switching Appearance Mode to System preserves Material You
        composeRule.onNodeWithTag("theme_system").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.SYSTEM, activeMode)
        assertEquals(ThemePreset.MATERIAL_YOU, activePreset)
    }

    @Test
    fun `home dashboard workspace and manage sources render cleanly across curated themes in light and dark modes`() {
        var activePreset by mutableStateOf(ThemePreset.MINT_GROVE)
        var activeMode by mutableStateOf(ThemeMode.LIGHT)
        var screenIndex by mutableStateOf(0)
        var observedPrimary: androidx.compose.ui.graphics.Color? = null

        val samplePending = listOf(
            ScreenshotEntity(
                mediaStoreId = 101L,
                contentUri = "shotbin://shot/101",
                displayName = "Screenshot_101.png",
                relativePath = "Pictures/Screenshots/",
                dateAddedMillis = 1_700_000_000_000L,
                detectedAtMillis = 1_700_000_000_000L,
                lifecycleState = LifecycleState.PENDING_DECISION,
                sourceId = DEFAULT_SCREENSHOT_SOURCE_ID
            )
        )

        composeRule.setContent {
            ShotBinTheme(
                themePreset = activePreset,
                themeMode = activeMode,
                animateTransitions = false
            ) {
                observedPrimary = MaterialTheme.colorScheme.primary
                val snackbar = remember { SnackbarHostState() }
                when (screenIndex) {
                    0 -> HomeDashboardScreen(
                        uiState = ShotBinUiState(
                            pending = samplePending,
                            preferences = UserPreferences(themePreset = activePreset, themeMode = activeMode),
                            preferencesLoaded = true,
                            analyticsSnapshot = AnalyticsCalculator.calculate(
                                events = emptyList(),
                                period = AnalyticsPeriod.ALL_TIME,
                                countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH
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
                        onConfirmCleanFolderNow = {},
                        onDismissFolderDialog = {}
                    )
                    1 -> HomeScreen(
                        uiState = ShotBinUiState(
                            pending = samplePending,
                            activeTab = HomeTab.PENDING,
                            preferences = UserPreferences(
                                themePreset = activePreset,
                                themeMode = activeMode,
                                viewMode = ViewMode.SWIPE
                            ),
                            preferencesLoaded = true,
                            permissionHealth = PermissionHealth(
                                mediaAccessLevel = MediaAccessLevel.FULL,
                                notificationsGranted = true,
                                overlayGranted = false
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
                        onNavigateHome = {},
                        onClearFolderFilter = {}
                    )
                    else -> ManageSourcesScreen(
                        folderSources = emptyList(),
                        legacyCustomFolders = emptySet(),
                        defaultScreenshotCount = 1,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = false
                        ),
                        onNavigateBack = {},
                        onAddSafFolder = {},
                        onReconnectFolder = {},
                        onRemoveSafFolder = {},
                        onRemoveLegacyCustomFolder = {},
                        onRequestMediaPermission = {}
                    )
                }
            }
        }

        // Screen 0: HomeDashboard in Mint Grove Light
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_dashboard_screen").assertIsDisplayed()
        assertEquals(CuratedThemes.MintGroveLight.primary, observedPrimary)

        // Screen 1: Workspace (Pending Swipe) in Sakura Bloom Dark
        composeRule.runOnIdle {
            activePreset = ThemePreset.SAKURA_BLOOM
            activeMode = ThemeMode.DARK
            screenIndex = 1
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_pending").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_deleted").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_kept").assertIsDisplayed()
        assertEquals(CuratedThemes.SakuraBloomDark.primary, observedPrimary)

        // Screen 2: ManageSources in Ocean Mist Dark
        composeRule.runOnIdle {
            activePreset = ThemePreset.OCEAN_MIST
            activeMode = ThemeMode.DARK
            screenIndex = 2
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("manage_sources_screen").assertIsDisplayed()
        assertEquals(CuratedThemes.OceanMistDark.primary, observedPrimary)
    }
}
