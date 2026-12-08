package com.ishaan.shotbin

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.local.ShotBinDatabase
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.RoomDeletionEventLogger
import com.ishaan.shotbin.domain.RoomScreenshotStore
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.platform.DecisionQueueCoordinator
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.OverlayAttachResult
import com.ishaan.shotbin.platform.OverlayPopupController
import com.ishaan.shotbin.platform.OverlayPopupDisplayOptions
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinEffect
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.components.BulkDeletedActionBar
import com.ishaan.shotbin.ui.components.BulkMediaActionBar
import com.ishaan.shotbin.ui.components.DeletedQueueBanner
import com.ishaan.shotbin.ui.components.MediaActionBar
import com.ishaan.shotbin.ui.components.TimerPickerBottomSheet
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.screens.OnboardingScreen
import com.ishaan.shotbin.ui.screens.SettingsScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomTimerAndActionButtonConsistencyRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: ShotBinApplication
    private lateinit var container: ShotBinContainer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        container = app.container
        resetSingletonState()
    }

    @After
    fun tearDown() {
        resetSingletonState()
    }

    private fun resetSingletonState() {
        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables()
            container.preferencesRepository.setDefaultTimerMillis(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
            container.preferencesRepository.setViewMode(ViewMode.SWIPE)
            container.preferencesRepository.setSwipeLeftAction(SwipeAction.DELETE)
            container.preferencesRepository.setSwipeRightAction(SwipeAction.KEEP)
            container.preferencesRepository.setOnboardingCompleted(true)
        }
    }

    private fun seedPending(id: Long, offsetMs: Long = 0L) {
        runBlocking(Dispatchers.IO) {
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = id,
                    contentUri = "shotbin://sample/$id",
                    displayName = "Shot_$id.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 250_000L,
                    dateAddedMillis = 1_780_000_000_000L + offsetMs
                )
            )
        }
    }

    // -------------------------------------------------------------------------
    // PART 1: Custom Timer -> Global Default Persistence Tests
    // -------------------------------------------------------------------------

    @Test
    fun `preset selection keeps existing default whereas custom confirmation persists new global default`() {
        val confirmations = mutableListOf<Pair<Long, Boolean>>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                TimerPickerBottomSheet(
                    title = "Schedule timer",
                    subtitle = "Choose duration",
                    initialDurationMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
                    onDismiss = {},
                    onConfirmDuration = { millis, isCustom -> confirmations.add(millis to isCustom) }
                )
            }
        }

        // Standard preset 1h -> isCustomSelection = false
        composeRule.onNodeWithTag("timer_preset_1h").performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(TimerPresets.ONE_HOUR_MILLIS to false), confirmations)

        // Switch to Custom and dial 10m -> isCustomSelection = true
        composeRule.onNodeWithTag("timer_preset_custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_hours_minus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf(
                TimerPresets.ONE_HOUR_MILLIS to false,
                (10L * 60_000L) to true
            ),
            confirmations
        )
    }

    @Test
    fun `confirming custom 1h explicitly inside Custom mode still marks isCustomSelection true`() {
        val confirmations = mutableListOf<Pair<Long, Boolean>>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                TimerPickerBottomSheet(
                    title = "Schedule timer",
                    subtitle = "Choose duration",
                    initialDurationMillis = TimerPresets.ONE_HOUR_MILLIS,
                    onDismiss = {},
                    onConfirmDuration = { millis, isCustom -> confirmations.add(millis to isCustom) }
                )
            }
        }

        composeRule.onNodeWithTag("timer_preset_custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(TimerPresets.ONE_HOUR_MILLIS to true), confirmations)
    }

    @Test
    fun `applying custom timer persists new global default immediately for Swipe down and across restarts`() {
        seedPending(9901L, offsetMs = 1_000L)
        seedPending(9902L, offsetMs = 2_000L)

        val viewModel = ShotBinViewModel(container)
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.selectTab(HomeTab.PENDING)
        var latestState = ShotBinUiState()

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            latestState = state
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Column {
                    HomeScreen(
                        uiState = state,
                        snackbarHostState = remember { SnackbarHostState() },
                        onSelectTab = viewModel::selectTab,
                        onSelectViewMode = viewModel::setViewMode,
                        onOpenSettings = {},
                        onScanNow = viewModel::scanNow,
                        onImportPhotoPicker = {},
                        onRequestMediaPermission = {},
                        onRequestNotificationPermission = {},
                        onCardClick = {},
                        onCardLongClick = {},
                        onCardSwipe = viewModel::handleCardSwipe,
                        onApplyDefaultTimer = viewModel::applyDefaultTimer,
                        onKeepSingle = viewModel::markKept,
                        onSetTimerSingle = {
                            viewModel.openTimerPickerFor(
                                ids = listOf(it.mediaStoreId),
                                initialDurationMillis = it.timerDurationMillis ?: state.preferences.defaultTimerMillis
                            )
                        },
                        onStageDeleteSingle = { viewModel.stageForDeletion(listOf(it)) },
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
                        onSelectInboxFilter = viewModel::selectInboxFilter,
                        onDismissInboxGuide = viewModel::dismissInboxGuide,
                        onTestPopup = {}
                    )

                    if (state.timerPickerTargetIds.isNotEmpty()) {
                        TimerPickerBottomSheet(
                            title = "Schedule timer",
                            subtitle = "Choose duration",
                            initialDurationMillis = state.timerPickerInitialMillis,
                            onDismiss = viewModel::closeTimerPicker,
                            onConfirmDuration = { durationMillis, isCustomSelection ->
                                viewModel.applyTimer(state.timerPickerTargetIds, durationMillis, isCustomSelection)
                            }
                        )
                    }
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.inboxNeedsReviewItems.size == 2 &&
                latestState.preferences.defaultTimerMillis == TimerPresets.TWENTY_FOUR_HOURS_MILLIS
        }

        // Verify preset 1h does NOT change global default
        val firstCardId = latestState.swipeItemsForTab(HomeTab.PENDING).first().mediaStoreId
        viewModel.applyTimer(listOf(firstCardId), TimerPresets.ONE_HOUR_MILLIS, isCustomSelection = false)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxScheduledItems.any { it.mediaStoreId == firstCardId }
        }
        assertEquals(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, latestState.preferences.defaultTimerMillis)

        // Now apply Custom Timer 10m via UI TimerPickerBottomSheet on remaining card 9901
        val secondCardId = latestState.swipeItemsForTab(HomeTab.PENDING).first().mediaStoreId
        composeRule.onNodeWithTag("swipe_action_timer").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latestState.timerPickerTargetIds == listOf(secondCardId)
        }
        composeRule.onNodeWithTag("timer_preset_custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_days_minus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performScrollTo().performClick()

        val tenMinMillis = 10L * 60_000L
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.timerPickerTargetIds.isEmpty() &&
                latestState.preferences.defaultTimerMillis == tenMinMillis &&
                latestState.inboxScheduledItems.any { it.mediaStoreId == secondCardId }
        }

        // Scheduled item promoted via custom selection becomes global default (not a per-item override)
        val scheduledSecond = runBlocking { container.database.screenshotDao().getById(secondCardId)!! }
        assertEquals(tenMinMillis, scheduledSecond.timerDurationMillis)
        assertFalse(scheduledSecond.isCustomTimerOverride)

        // Seed another screenshot: Swipe hint down reflects "10m" immediately, and swipeDown applies 10m!
        seedPending(9903L, offsetMs = 3_000L)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 9903L }
        }
        composeRule.onNodeWithTag("swipe_hint_down").assertIsDisplayed()
        composeRule.onNodeWithText("10m").assertIsDisplayed()

        composeRule.onNodeWithTag("media_swipe_card_9903").performTouchInput { swipeDown() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxScheduledItems.any { it.mediaStoreId == 9903L }
        }
        val swipedThird = runBlocking { container.database.screenshotDao().getById(9903L)!! }
        assertEquals(tenMinMillis, swipedThird.timerDurationMillis)
        assertFalse(swipedThird.isCustomTimerOverride)

        // Simulate app restart via fresh ViewModel + PreferencesRepository read
        val restartedViewModel = ShotBinViewModel(container)
        val persistedPrefs = runBlocking { container.preferencesRepository.preferencesFlow.first() }
        assertEquals(tenMinMillis, persistedPrefs.defaultTimerMillis)
        assertEquals(tenMinMillis, runBlocking {
            val freshRepo = PreferencesRepository(app as Application)
            freshRepo.preferencesFlow.first().defaultTimerMillis
        })
        assertTrue(restartedViewModel.uiState.value.preferences.defaultTimerMillis > 0L)
    }

    @Test
    fun `invalid zero duration, failed assignment, and partial bulk assignment handle default persistence safely`() {
        val trashedId = 9910L
        val validId = 9911L
        seedPending(trashedId)
        seedPending(validId, offsetMs = 1_000L)
        runBlocking(Dispatchers.IO) {
            container.lifecycleEngine.moveToInAppTrash(trashedId)
        }

        val viewModel = ShotBinViewModel(container)
        val emittedMessages = mutableListOf<String>()
        var latestState = ShotBinUiState()

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            latestState = state
            LaunchedEffect(viewModel) {
                viewModel.effects.collect { effect ->
                    if (effect is ShotBinEffect.ShowMessage) emittedMessages.add(effect.message)
                }
            }
            ShotBinTheme {
                Box(Modifier.fillMaxWidth())
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded
        }

        // 1. Invalid <60s duration is ignored
        viewModel.applyTimer(listOf(validId), durationMillis = 10_000L, isCustomSelection = true)
        composeRule.waitForIdle()
        assertEquals(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, latestState.preferences.defaultTimerMillis)

        // 2. Failed assignment (trashed item cannot be timed) must NOT update global default
        val customFifteenMin = 15L * 60_000L
        viewModel.applyTimer(listOf(trashedId), durationMillis = customFifteenMin, isCustomSelection = true)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            emittedMessages.isNotEmpty()
        }
        assertEquals(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, latestState.preferences.defaultTimerMillis)

        // 3. Partial bulk assignment [validId, trashedId] persists custom default for validId and reports partial count
        emittedMessages.clear()
        val customTwentyMin = 20L * 60_000L
        viewModel.applyTimer(listOf(validId, trashedId), durationMillis = customTwentyMin, isCustomSelection = true)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferences.defaultTimerMillis == customTwentyMin &&
                emittedMessages.any { it.contains("1 of 2") }
        }
        val validEntity = runBlocking { container.database.screenshotDao().getById(validId)!! }
        assertEquals(LifecycleState.TIMED, validEntity.lifecycleState)
        assertEquals(customTwentyMin, validEntity.timerDurationMillis)
    }

    @Test
    fun `overlay coordinator custom timer selection persists global default when assigned and skips when missing`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(app, ShotBinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        var capturedCallbacks: OverlayPopupController.Callbacks? = null
        val fakeOverlay = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                capturedCallbacks = callbacks
                return super.showForScreenshotAndAwaitAttach(entity, options, callbacks)
            }
        }
        val engine = ScreenshotLifecycleEngine(
            store = RoomScreenshotStore(db.screenshotDao()),
            scheduler = object : ExpiryScheduler {
                override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) = Unit
                override fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long) = Unit
                override fun cancelForItem(mediaStoreId: Long) = Unit
            },
            notificationCleaner = object : NotificationCleaner {
                override fun dismissNotification(mediaStoreId: Long) = Unit
            },
            eventLogger = RoomDeletionEventLogger(db.deletionEventDao())
        )
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = engine,
            preferencesRepository = container.preferencesRepository,
            overlayController = fakeOverlay,
            notificationManager = ShotBinNotificationManager(app),
            diagnostics = DetectionDiagnostics(),
            scope = scope
        )

        try {
            val tracked = (engine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 5501L,
                    contentUri = "shotbin://5501",
                    displayName = "OverlayShot.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 100_000L,
                    dateAddedMillis = 1_780_000_000_000L
                ),
                queueForDecisionPopup = true
            ) as DetectionResult.NewlyTracked).entity

            coordinator.enqueueFreshScreenshots(listOf(tracked))
            advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()

            val customDuration = 35L * 60_000L
            // Missing ID -> must NOT persist custom default (returns early without claiming item if rejected cleanly? No, claimDecisionOnce is per-callback, so test missing first with fresh presentation)
            val missingCallbacks = capturedCallbacks!!
            missingCallbacks.onSelectTimer(mediaStoreId = 999999L, durationMillis = customDuration, isCustomSelection = true)
            advanceUntilIdle()
            assertEquals(
                TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
                container.preferencesRepository.preferencesFlow.first().defaultTimerMillis
            )

            // Re-present tracked item 5502 to get a fresh unclaimed callback
            fakeOverlay.dismissIfShowing(5501L)
            shadowOf(Looper.getMainLooper()).idle()
            engine.markKept(5501L)
            capturedCallbacks = null

            val tracked2 = (engine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 5502L,
                    contentUri = "shotbin://5502",
                    displayName = "OverlayShot2.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 100_000L,
                    dateAddedMillis = 1_780_000_001_000L
                ),
                queueForDecisionPopup = true
            ) as DetectionResult.NewlyTracked).entity
            coordinator.enqueueFreshScreenshots(listOf(tracked2))
            var waitSteps = 0
            while (waitSteps < 100 && capturedCallbacks == null) {
                advanceUntilIdle()
                shadowOf(Looper.getMainLooper()).idle()
                if (capturedCallbacks != null) break
                Thread.sleep(10L)
                waitSteps++
            }

            capturedCallbacks!!.onSelectTimer(mediaStoreId = 5502L, durationMillis = customDuration, isCustomSelection = true)
            var prefSteps = 0
            while (prefSteps < 100 && db.screenshotDao().getById(5502L)?.lifecycleState != LifecycleState.TIMED) {
                advanceUntilIdle()
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10L)
                prefSteps++
            }
            var defaultSteps = 0
            while (defaultSteps < 100 && container.preferencesRepository.preferencesFlow.first().defaultTimerMillis != customDuration) {
                advanceUntilIdle()
                Thread.sleep(10L)
                defaultSteps++
            }
            assertEquals(customDuration, container.preferencesRepository.preferencesFlow.first().defaultTimerMillis)
            val savedEntity = db.screenshotDao().getById(5502L)!!
            assertEquals(LifecycleState.TIMED, savedEntity.lifecycleState)
            assertEquals(customDuration, savedEntity.timerDurationMillis)
            assertFalse(savedEntity.isCustomTimerOverride)
        } finally {
            fakeOverlay.dismissIfShowing()
            shadowOf(Looper.getMainLooper()).idle()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `settings and onboarding default timer pickers continue updating default cleanly`() {
        val latestDefault = mutableStateOf(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                SettingsScreen(
                    preferences = UserPreferences(defaultTimerMillis = latestDefault.value),
                    permissionHealth = PermissionHealth(
                        mediaAccessLevel = MediaAccessLevel.FULL,
                        notificationsGranted = true,
                        overlayGranted = true
                    ),
                    onNavigateBack = {},
                    onSetDefaultTimer = { latestDefault.value = it },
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

        // Direct preset chip updates default cleanly
        composeRule.onNodeWithTag("settings_default_7d").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(TimerPresets.SEVEN_DAYS_MILLIS, latestDefault.value)

        // Custom default timer sheet updates default cleanly
        composeRule.onNodeWithTag("settings_default_custom").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timer_preset_1h").performScrollTo().performClick()
        composeRule.onNodeWithTag("timer_preset_custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_hours_minus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(5L * 60_000L, latestDefault.value)
    }

    @Test
    fun `onboarding custom default timer callback continues updating preference cleanly`() {
        val selectedDefault = mutableStateOf(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                OnboardingScreen(
                    preferences = UserPreferences(defaultTimerMillis = selectedDefault.value),
                    permissionHealth = PermissionHealth(
                        mediaAccessLevel = MediaAccessLevel.FULL,
                        notificationsGranted = true,
                        overlayGranted = true
                    ),
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onOpenOverlaySettings = {},
                    onSelectDefaultTimer = { selectedDefault.value = it },
                    onSelectDeletionMode = {},
                    onFinishOnboarding = {}
                )
            }
        }

        composeRule.onNodeWithTag("onboarding_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("onboarding_skip_permissions_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("onboarding_timer_custom").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timer_preset_1h").performScrollTo().performClick()
        composeRule.onNodeWithTag("timer_preset_custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_hours_minus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_mins_plus").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(15L * 60_000L, selectedDefault.value)
    }

    // -------------------------------------------------------------------------
    // PART 2: Inbox & Trash Action-Button Standardization Tests
    // -------------------------------------------------------------------------

    @Test
    fun `inbox and trash single-item and bulk action bars share consistent 48dp height and balanced width`() {
        composeRule.setContent {
            ShotBinTheme(themePreset = ThemePreset.LAVENDER_PULSE, themeMode = ThemeMode.LIGHT) {
                Column(modifier = Modifier.width(360.dp).padding(16.dp)) {
                    MediaActionBar(
                        isAlreadyKept = false,
                        hasActiveTimer = false,
                        isDeletedItem = false,
                        isInShotBinQueue = false,
                        canUndoTrash = false,
                        onKeep = {},
                        onStartTimer = {},
                        onDelete = {},
                        onRestore = {},
                        onMoveToAndroidTrash = {},
                        onPermanentDelete = {},
                        onUndo = {}
                    )
                    Spacer(Modifier.height(12.dp))
                    BulkMediaActionBar(
                        onKeep = {},
                        onSetTimer = {},
                        onDelete = {}
                    )
                    Spacer(Modifier.height(12.dp))
                    BulkDeletedActionBar(
                        canMoveToAndroidTrash = true,
                        onRestore = {},
                        onMoveToAndroidTrash = {},
                        onDeletePermanently = {}
                    )
                }
            }
        }

        val inboxDelete = composeRule.onNodeWithTag("swipe_action_delete").getUnclippedBoundsInRoot()
        val inboxTimer = composeRule.onNodeWithTag("swipe_action_timer").getUnclippedBoundsInRoot()
        val inboxKeep = composeRule.onNodeWithTag("swipe_action_keep").getUnclippedBoundsInRoot()

        assertEquals(48f, (inboxDelete.bottom - inboxDelete.top).value, 1f)
        assertEquals(48f, (inboxTimer.bottom - inboxTimer.top).value, 1f)
        assertEquals(48f, (inboxKeep.bottom - inboxKeep.top).value, 1f)
        assertTrue(abs((inboxDelete.right - inboxDelete.left).value - (inboxTimer.right - inboxTimer.left).value) <= 2f)
        assertTrue(abs((inboxTimer.right - inboxTimer.left).value - (inboxKeep.right - inboxKeep.left).value) <= 2f)
        assertTrue(inboxDelete.right <= inboxTimer.left && inboxTimer.right <= inboxKeep.left)

        val bulkKeep = composeRule.onNodeWithTag("bulk_keep_button").getUnclippedBoundsInRoot()
        val bulkTimer = composeRule.onNodeWithTag("bulk_timer_button").getUnclippedBoundsInRoot()
        val bulkDelete = composeRule.onNodeWithTag("bulk_delete_button").getUnclippedBoundsInRoot()
        assertEquals(48f, (bulkKeep.bottom - bulkKeep.top).value, 1f)
        assertEquals(48f, (bulkTimer.bottom - bulkTimer.top).value, 1f)
        assertEquals(48f, (bulkDelete.bottom - bulkDelete.top).value, 1f)
        assertTrue(abs((bulkKeep.right - bulkKeep.left).value - (bulkTimer.right - bulkTimer.left).value) <= 2f)

        val trashRestore = composeRule.onNodeWithTag("bulk_deleted_restore").getUnclippedBoundsInRoot()
        val trashMove = composeRule.onNodeWithTag("bulk_deleted_android_trash").getUnclippedBoundsInRoot()
        val trashPermDelete = composeRule.onNodeWithTag("bulk_deleted_permanent_delete").getUnclippedBoundsInRoot()
        assertEquals(48f, (trashRestore.bottom - trashRestore.top).value, 1f)
        assertEquals(48f, (trashMove.bottom - trashMove.top).value, 1f)
        assertEquals(48f, (trashPermDelete.bottom - trashPermDelete.top).value, 1f)
        assertTrue(abs((trashRestore.right - trashRestore.left).value - (trashMove.right - trashMove.left).value) <= 2f)
        assertTrue(abs((trashMove.right - trashMove.left).value - (trashPermDelete.right - trashPermDelete.left).value) <= 2f)
    }

    @Test
    fun `trash action bar handles 3-action queue and 2-action android trash states cleanly`() {
        val inQueue = mutableStateOf(true)
        val bulkTrashEnabled = mutableStateOf(true)

        composeRule.setContent {
            ShotBinTheme(themePreset = ThemePreset.OCEAN_MIST, themeMode = ThemeMode.DARK) {
                Column(modifier = Modifier.width(320.dp).padding(16.dp)) {
                    MediaActionBar(
                        isAlreadyKept = false,
                        hasActiveTimer = false,
                        isDeletedItem = true,
                        isInShotBinQueue = inQueue.value,
                        canUndoTrash = false,
                        onKeep = {},
                        onStartTimer = {},
                        onDelete = {},
                        onRestore = {},
                        onMoveToAndroidTrash = {},
                        onPermanentDelete = {},
                        onUndo = {}
                    )
                    Spacer(Modifier.height(8.dp))
                    BulkDeletedActionBar(
                        canMoveToAndroidTrash = bulkTrashEnabled.value,
                        onRestore = {},
                        onMoveToAndroidTrash = {},
                        onDeletePermanently = {}
                    )
                    Spacer(Modifier.height(8.dp))
                    DeletedQueueBanner(
                        inQueueCount = if (inQueue.value) 2 else 0,
                        inAndroidTrashCount = 1,
                        onMoveQueueToAndroidTrash = {},
                        onDeleteAllPermanently = {},
                        onSelectAll = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("swipe_action_permanent_delete").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("swipe_action_android_trash").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("swipe_action_restore").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("bulk_deleted_android_trash").assertIsEnabled()
        composeRule.onNodeWithTag("deleted_move_all_android_trash").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("deleted_purge_all_button").assertHeightIsAtLeast(48.dp)

        // Verify zero overlap on narrow 320.dp screen
        val d = composeRule.onNodeWithTag("swipe_action_permanent_delete").getUnclippedBoundsInRoot()
        val t = composeRule.onNodeWithTag("swipe_action_android_trash").getUnclippedBoundsInRoot()
        val r = composeRule.onNodeWithTag("swipe_action_restore").getUnclippedBoundsInRoot()
        assertTrue(d.left >= 15.dp && d.right <= t.left && t.right <= r.left && r.right <= 305.dp)

        // Switch to 2-action Android Trash state & disabled bulk Trash action
        inQueue.value = false
        bulkTrashEnabled.value = false
        composeRule.waitForIdle()

        val d2 = composeRule.onNodeWithTag("swipe_action_permanent_delete").getUnclippedBoundsInRoot()
        val r2 = composeRule.onNodeWithTag("swipe_action_restore").getUnclippedBoundsInRoot()
        assertTrue(d2.right <= r2.left)
        assertTrue(abs((d2.right - d2.left).value - (r2.right - r2.left).value) <= 2f)
        composeRule.onNodeWithTag("bulk_deleted_android_trash").assertIsNotEnabled()
    }

    @Test
    fun `disabled Kept and NONE states use unified tonal disabled treatment in Dark theme`() {
        composeRule.setContent {
            ShotBinTheme(themePreset = ThemePreset.PEACH_EMBER, themeMode = ThemeMode.DARK) {
                MediaActionBar(
                    isAlreadyKept = true,
                    hasActiveTimer = true,
                    isDeletedItem = false,
                    isInShotBinQueue = false,
                    canUndoTrash = false,
                    swipeLeftAction = SwipeAction.NONE,
                    swipeRightAction = SwipeAction.KEEP,
                    onKeep = {},
                    onStartTimer = {},
                    onDelete = {},
                    onRestore = {},
                    onMoveToAndroidTrash = {},
                    onPermanentDelete = {},
                    onUndo = {}
                )
            }
        }

        composeRule.onNodeWithTag("swipe_action_left_none")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertHeightIsAtLeast(48.dp)
            .assertTextEquals("Off")
        composeRule.onNodeWithTag("swipe_action_timer")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertHeightIsAtLeast(48.dp)
            .assertTextEquals("Edit Timer")
        composeRule.onNodeWithTag("swipe_action_keep")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertHeightIsAtLeast(48.dp)
            .assertTextEquals("Saved")
        composeRule.onAllNodesWithText("Off").assertCountEquals(2)
    }
}
