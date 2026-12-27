package com.ishaan.shotbin

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.platform.ScreenshotMonitoringService
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.platform.updates.UpdateNotificationManager
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.ShotBinEffect
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.components.ForegroundDecisionPopupHost
import com.ishaan.shotbin.ui.components.ScreenshotDetailBottomSheet
import com.ishaan.shotbin.ui.components.TimerPickerBottomSheet
import com.ishaan.shotbin.ui.components.UpdateAvailableDialog
import com.ishaan.shotbin.ui.screens.AboutScreen
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.screens.ManageSourcesScreen
import com.ishaan.shotbin.ui.screens.OnboardingScreen
import com.ishaan.shotbin.ui.screens.SettingsScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import com.ishaan.shotbin.ui.theme.resolveIsDarkTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: ShotBinViewModel by viewModels {
        ShotBinViewModel.Factory((application as ShotBinApplication).container)
    }

    private val pendingWorkspaceDeepLink = MutableStateFlow(false)
    private val pendingUpdateDeepLink = MutableStateFlow(false)

    companion object {
        const val ROUTE_ONBOARDING = "onboarding"
        const val ROUTE_HOME = "home"
        const val ROUTE_WORKSPACE = "workspace"
        const val ROUTE_MANAGE_SOURCES = "manage_sources"
        const val ROUTE_SETTINGS = "settings"
        const val ROUTE_ABOUT = "about"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLinkIntent(intent)

        // Hold first draw on the system splash screen until DataStore theme preferences resolve,
        // preventing any flash of the fallback theme before the user's saved theme is applied.
        val contentView = findViewById<android.view.View>(android.R.id.content)
        contentView.viewTreeObserver.addOnPreDrawListener(
            object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    return if (viewModel.uiState.value.preferencesLoaded) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        true
                    } else {
                        false
                    }
                }
            }
        )

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val shouldOpenWorkspace by pendingWorkspaceDeepLink.collectAsStateWithLifecycle()
            val shouldOpenUpdateDetails by pendingUpdateDeepLink.collectAsStateWithLifecycle()
            val navController = rememberNavController()
            val snackbarHostState = remember { SnackbarHostState() }

            // Android 14+ media permission launcher (requests both full & visual user selected awareness)
            val mediaPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) {
                viewModel.refreshPermissionHealth()
                viewModel.scanNow()
            }

            // Android 13+ notification permission launcher
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                viewModel.refreshPermissionHealth()
            }

            // Android 14+ Trash / Permanent Delete / Undo-Untrash IntentSender launcher
            val deletionConsentLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                viewModel.onDeletionConsentResult(result.resultCode == Activity.RESULT_OK)
            }

            // Zero-permission Android Photo Picker manual fallback
            val photoPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                if (uri != null) {
                    viewModel.importFromPhotoPicker(uri)
                }
            }

            // SAF OpenDocumentTree launcher triggered from Home Dashboard ("Choose Folder")
            val homeFolderPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { treeUri ->
                if (treeUri != null) {
                    viewModel.onSafFolderSelected(treeUri)
                }
            }

            // SAF OpenDocumentTree launcher triggered from Manage Sources (add / reconnect)
            val manageSourcesFolderPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { treeUri ->
                if (treeUri != null) {
                    viewModel.onSafFolderAddedFromManager(treeUri)
                }
            }

            val requestMediaPermissions: () -> Unit = {
                mediaPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                    )
                )
            }

            val requestNotificationPermission: () -> Unit = {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            val openOverlaySettings: () -> Unit = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    "package:$packageName".toUri()
                )
                runCatching { startActivity(intent) }
            }

            val launchPhotoPicker: () -> Unit = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }

            LaunchedEffect(Unit) {
                viewModel.effects.collect { effect ->
                    when (effect) {
                        is ShotBinEffect.LaunchDeletionConsent -> {
                            val senderRequest = IntentSenderRequest.Builder(
                                effect.request.pendingIntent.intentSender
                            ).build()
                            deletionConsentLauncher.launch(senderRequest)
                        }
                        is ShotBinEffect.ShowMessage -> {
                            snackbarHostState.showSnackbar(
                                message = effect.message,
                                duration = SnackbarDuration.Short
                            )
                        }
                        is ShotBinEffect.OpenExternalUrl -> {
                            if (AppLinks.isTrustedGitHubWebUrl(effect.url)) {
                                val browserIntent = Intent(Intent.ACTION_VIEW, effect.url.toUri())
                                try {
                                    startActivity(browserIntent)
                                } catch (_: android.content.ActivityNotFoundException) {
                                    snackbarHostState.showSnackbar(
                                        message = "No browser app found to open this link.",
                                        duration = SnackbarDuration.Short
                                    )
                                } catch (_: Exception) {
                                    snackbarHostState.showSnackbar(
                                        message = "Unable to open the release page.",
                                        duration = SnackbarDuration.Short
                                    )
                                }
                            }
                        }
                        ShotBinEffect.ShareApp -> {
                            val shareText = "I've been using ShotBin to manage screenshots automatically. Check it out!\n\nhttps://github.com/Ishaanj2007/ShotBin/releases/latest"
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            val chooser = Intent.createChooser(sendIntent, "Share ShotBin")
                            try {
                                startActivity(chooser)
                            } catch (_: android.content.ActivityNotFoundException) {
                                snackbarHostState.showSnackbar(
                                    message = "No app available to share ShotBin.",
                                    duration = SnackbarDuration.Short
                                )
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(
                                    message = "Unable to open the share sheet.",
                                    duration = SnackbarDuration.Short
                                )
                            }
                        }
                        is ShotBinEffect.LaunchApkInstaller -> {
                            val installer = (application as ShotBinApplication).container.apkInstaller
                            val intent = installer.createInstallIntent(File(effect.apkFilePath))
                            if (intent == null) {
                                snackbarHostState.showSnackbar(
                                    message = "Downloaded update file is no longer available. Please download again.",
                                    duration = SnackbarDuration.Short
                                )
                            } else {
                                try {
                                    startActivity(intent)
                                    viewModel.onInstallerHandedOff(effect.apkFilePath)
                                } catch (_: android.content.ActivityNotFoundException) {
                                    snackbarHostState.showSnackbar(
                                        message = "Android package installer is unavailable on this device.",
                                        duration = SnackbarDuration.Short
                                    )
                                } catch (_: SecurityException) {
                                    snackbarHostState.showSnackbar(
                                        message = "Installation permission is required to launch the installer.",
                                        duration = SnackbarDuration.Short
                                    )
                                } catch (_: Exception) {
                                    snackbarHostState.showSnackbar(
                                        message = "Could not start Android's package installer.",
                                        duration = SnackbarDuration.Short
                                    )
                                }
                            }
                        }
                        ShotBinEffect.OpenUnknownSourcesSettings -> {
                            val installer = (application as ShotBinApplication).container.apkInstaller
                            try {
                                startActivity(installer.createUnknownSourcesSettingsIntent())
                            } catch (_: android.content.ActivityNotFoundException) {
                                snackbarHostState.showSnackbar(
                                    message = "Could not open Install unknown apps settings on this device.",
                                    duration = SnackbarDuration.Short
                                )
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(
                                    message = "Unable to open installation permission settings.",
                                    duration = SnackbarDuration.Short
                                )
                            }
                        }
                    }
                }
            }

            // Navigate to Workspace only when an explicit notification/overlay deep link arrived
            LaunchedEffect(uiState.preferencesLoaded, uiState.preferences.onboardingCompleted, shouldOpenWorkspace) {
                if (uiState.preferencesLoaded && uiState.preferences.onboardingCompleted && shouldOpenWorkspace) {
                    pendingWorkspaceDeepLink.value = false
                    viewModel.clearActiveFolderFilter()
                    if (navController.currentDestination?.route != ROUTE_WORKSPACE) {
                        navController.navigate(ROUTE_WORKSPACE) {
                            launchSingleTop = true
                        }
                    }
                }
            }

            // Navigate to About & open update details when tapping the ShotBin Updates notification
            LaunchedEffect(uiState.preferencesLoaded, uiState.preferences.onboardingCompleted, shouldOpenUpdateDetails) {
                if (uiState.preferencesLoaded && uiState.preferences.onboardingCompleted && shouldOpenUpdateDetails) {
                    pendingUpdateDeepLink.value = false
                    if (navController.currentDestination?.route != ROUTE_ABOUT) {
                        navController.navigate(ROUTE_ABOUT) {
                            launchSingleTop = true
                        }
                    }
                    viewModel.openUpdateDetailsDialog()
                }
            }

            if (!uiState.preferencesLoaded) {
                return@setContent
            }

            val isDarkTheme = resolveIsDarkTheme(uiState.preferences.themeMode)
            DisposableEffect(uiState.preferences.themeMode, isDarkTheme) {
                val uiModeManager = getSystemService(android.app.UiModeManager::class.java)
                val targetNightMode = when (uiState.preferences.themeMode) {
                    com.ishaan.shotbin.data.preferences.ThemeMode.LIGHT -> android.app.UiModeManager.MODE_NIGHT_NO
                    com.ishaan.shotbin.data.preferences.ThemeMode.DARK -> android.app.UiModeManager.MODE_NIGHT_YES
                    com.ishaan.shotbin.data.preferences.ThemeMode.SYSTEM -> android.app.UiModeManager.MODE_NIGHT_AUTO
                }
                if (uiModeManager != null) {
                    runCatching { uiModeManager.setApplicationNightMode(targetNightMode) }
                }
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            ShotBinTheme(
                themePreset = uiState.preferences.themePreset,
                themeMode = uiState.preferences.themeMode
            ) {
                val startDestination = if (uiState.preferences.onboardingCompleted) {
                    ROUTE_HOME
                } else {
                    ROUTE_ONBOARDING
                }

                NavHost(
                        navController = navController,
                        startDestination = startDestination,
                        enterTransition = {
                            fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)) +
                                slideInHorizontally(
                                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                                    initialOffsetX = { it / 12 }
                                )
                        },
                        exitTransition = {
                            fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing))
                        },
                        popEnterTransition = {
                            fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing))
                        },
                        popExitTransition = {
                            fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing)) +
                                slideOutHorizontally(
                                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                                    targetOffsetX = { it / 12 }
                                )
                        }
                    ) {
                        composable(ROUTE_ONBOARDING) {
                            OnboardingScreen(
                                preferences = uiState.preferences,
                                permissionHealth = uiState.permissionHealth,
                                onRequestMediaPermission = requestMediaPermissions,
                                onRequestNotificationPermission = requestNotificationPermission,
                                onOpenOverlaySettings = openOverlaySettings,
                                onSelectDefaultTimer = viewModel::setDefaultTimer,
                                onSelectDeletionMode = viewModel::setDeletionMode,
                                onFinishOnboarding = {
                                    viewModel.completeOnboarding()
                                    navController.navigate(ROUTE_HOME) {
                                        popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(ROUTE_HOME) {
                            HomeDashboardScreen(
                                uiState = uiState,
                                snackbarHostState = snackbarHostState,
                                onCleanScreenshots = {
                                    viewModel.prepareCleanScreenshotsSession()
                                    navController.navigate(ROUTE_WORKSPACE) {
                                        launchSingleTop = true
                                    }
                                },
                                onChooseFolder = {
                                    homeFolderPickerLauncher.launch(null)
                                },
                                onOpenManageSources = {
                                    navController.navigate(ROUTE_MANAGE_SOURCES) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenSettings = {
                                    navController.navigate(ROUTE_SETTINGS) {
                                        launchSingleTop = true
                                    }
                                },
                                onScanNow = viewModel::scanNow,
                                onSelectAnalyticsPeriod = viewModel::setAnalyticsPeriod,
                                onSelectAnalyticsMetric = viewModel::setAnalyticsMetric,
                                onConfirmCleanFolderNow = {
                                    if (viewModel.confirmCleanNewFolderNow()) {
                                        navController.navigate(ROUTE_WORKSPACE) {
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                onDismissFolderDialog = viewModel::dismissPendingFolderConfirmation,
                                onRequestMediaPermission = requestMediaPermissions,
                                onImportPhotoPicker = launchPhotoPicker
                            )
                        }

                        composable(ROUTE_WORKSPACE) {
                            HomeScreen(
                                uiState = uiState,
                                snackbarHostState = snackbarHostState,
                                onSelectTab = viewModel::selectTab,
                                onSelectInboxFilter = viewModel::selectInboxFilter,
                                onSelectTrashFilter = viewModel::selectTrashFilter,
                                onDismissInboxGuide = viewModel::dismissInboxGuide,
                                onDismissSectionGuide = viewModel::dismissSectionGuide,
                                onSelectViewMode = viewModel::setViewMode,
                                onOpenSettings = {
                                    navController.navigate(ROUTE_SETTINGS) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenManageSources = {
                                    navController.navigate(ROUTE_MANAGE_SOURCES) {
                                        launchSingleTop = true
                                    }
                                },
                                onNavigateHome = {
                                    viewModel.clearActiveFolderFilter()
                                    if (!navController.popBackStack(ROUTE_HOME, inclusive = false)) {
                                        navController.navigate(ROUTE_HOME) {
                                            popUpTo(ROUTE_HOME) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                onClearFolderFilter = viewModel::clearActiveFolderFilter,
                                onScanNow = viewModel::scanNow,
                                onImportPhotoPicker = launchPhotoPicker,
                                onRequestMediaPermission = requestMediaPermissions,
                                onRequestNotificationPermission = requestNotificationPermission,
                                onCardClick = { item ->
                                    if (uiState.isSelectionMode) {
                                        viewModel.toggleSelection(item.mediaStoreId)
                                    } else {
                                        viewModel.openDetailSheet(item.mediaStoreId)
                                    }
                                },
                                onCardLongClick = { item ->
                                    viewModel.toggleSelection(item.mediaStoreId)
                                },
                                onCardSwipe = viewModel::handleCardSwipe,
                                onApplyDefaultTimer = viewModel::applyDefaultTimer,
                                onKeepSingle = viewModel::markKept,
                                onSetTimerSingle = { item ->
                                    viewModel.openTimerPickerFor(
                                        ids = listOf(item.mediaStoreId),
                                        initialDurationMillis = item.timerDurationMillis
                                            ?: uiState.preferences.defaultTimerMillis
                                    )
                                },
                                onCancelTimerSingle = viewModel::cancelTimer,
                                onStageDeleteSingle = { id ->
                                    viewModel.stageForDeletion(listOf(id))
                                },
                                onRestoreSingle = { id ->
                                    viewModel.restoreFromDeleted(listOf(id))
                                },
                                onMoveSingleToAndroidTrash = { id ->
                                    viewModel.moveDeletedToAndroidTrash(listOf(id))
                                },
                                onPermanentDeleteSingle = { id ->
                                    viewModel.permanentlyDeleteFromDeleted(listOf(id))
                                },
                                onUndoTrash = viewModel::triggerUndoFromTrash,
                                onDismissUndoTrash = viewModel::dismissUndoTrash,
                                onSelectAll = viewModel::selectAllInActiveTab,
                                onClearSelection = viewModel::clearSelection,
                                onBulkKeep = viewModel::markSelectedKept,
                                onBulkSetTimer = {
                                    viewModel.openTimerPickerFor(uiState.selectedIds.toList())
                                },
                                onBulkStageDelete = viewModel::stageSelectedForDeletion,
                                onBulkRestoreDeleted = viewModel::restoreSelectedFromDeleted,
                                onDismissDeletedInlineError = viewModel::clearDeletedInlineError,
                                onBulkMoveDeletedToAndroidTrash = viewModel::moveSelectedDeletedToAndroidTrash,
                                onBulkPermanentDelete = viewModel::permanentlyDeleteSelectedFromDeleted,
                                onMoveAllQueueToAndroidTrash = viewModel::moveAllInQueueToAndroidTrash,
                                onPermanentDeleteAllDeleted = viewModel::permanentlyDeleteAllDeleted,
                                onTestPopup = viewModel::triggerPreviewPopup
                            )
                        }

                        composable(ROUTE_MANAGE_SOURCES) {
                            ManageSourcesScreen(
                                folderSources = uiState.folderSources,
                                legacyCustomFolders = uiState.preferences.customFolders,
                                defaultScreenshotCount = uiState.defaultScreenshotCount,
                                permissionHealth = uiState.permissionHealth,
                                onNavigateBack = { navController.popBackStack() },
                                onAddSafFolder = {
                                    manageSourcesFolderPickerLauncher.launch(null)
                                },
                                onReconnectFolder = {
                                    manageSourcesFolderPickerLauncher.launch(null)
                                },
                                onRemoveSafFolder = viewModel::removeFolderSource,
                                onRemoveLegacyCustomFolder = viewModel::removeCustomFolder,
                                onRequestMediaPermission = requestMediaPermissions
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            val sharedOverlayTheme by (application as ShotBinApplication)
                                .container.overlayThemeProvider.themeConfig.collectAsStateWithLifecycle()
                            SettingsScreen(
                                preferences = uiState.preferences,
                                permissionHealth = uiState.permissionHealth,
                                folderSources = uiState.folderSources,
                                updateState = uiState.updateState,
                                onNavigateBack = { navController.popBackStack() },
                                onSetDefaultTimer = viewModel::setDefaultTimer,
                                onSetDeletionMode = viewModel::setDeletionMode,
                                onSetItemsDeletedCountingRule = viewModel::setItemsDeletedCountingRule,
                                onSetSwipeRight = viewModel::setSwipeRightAction,
                                onSetSwipeLeft = viewModel::setSwipeLeftAction,
                                onSetThemePreset = viewModel::setThemePreset,
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetOverlayLayoutStyle = viewModel::setOverlayLayoutStyle,
                                overlayThemeConfig = sharedOverlayTheme,
                                onSetDynamicColor = viewModel::setUseDynamicColor,
                                onAddCustomFolder = viewModel::addCustomFolder,
                                onRemoveCustomFolder = viewModel::removeCustomFolder,
                                onOpenManageSources = {
                                    navController.navigate(ROUTE_MANAGE_SOURCES) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenAbout = {
                                    navController.navigate(ROUTE_ABOUT) {
                                        launchSingleTop = true
                                    }
                                },
                                onSetAnonymousCrashDiag = viewModel::setAnonymousCrashDiagnostics,
                                onRequestMediaPermission = requestMediaPermissions,
                                onRequestNotificationPermission = requestNotificationPermission,
                                onOpenOverlaySettings = openOverlaySettings,
                                onTestPopup = viewModel::triggerPreviewPopup,
                                onScanNow = viewModel::scanNow,
                                detectionDiagnostics = uiState.detectionDiagnostics,
                                pendingDecisionQueueCount = uiState.pendingDecisionQueueCount,
                                onResetPopupPosition = viewModel::resetPopupPosition,
                                onClearDetectionDiagnostics = viewModel::clearDetectionDiagnostics,
                                customPathState = uiState.customPathState,
                                onClearCustomPathFeedback = viewModel::clearCustomPathFeedback,
                                onSelectTimerPreset = viewModel::selectTimerPreset,
                                onSaveCustomTimerPreset = { editingId, name, t1, t2, t3 ->
                                    viewModel.saveCustomTimerPreset(
                                        editingId = editingId,
                                        name = name,
                                        timer1Millis = t1,
                                        timer2Millis = t2,
                                        timer3Millis = t3,
                                        selectAsDefault = true
                                    )
                                },
                                onDeleteCustomTimerPreset = viewModel::deleteCustomTimerPreset
                            )
                        }

                        composable(ROUTE_ABOUT) {
                            AboutScreen(
                                updateState = uiState.updateState,
                                onNavigateBack = { navController.popBackStack() },
                                onCheckForUpdates = viewModel::checkForUpdatesManually,
                                onViewUpdateDetails = viewModel::openUpdateDetailsDialog,
                                onOpenExternalUrl = viewModel::openExternalGitHubUrl
                            )
                        }
                    }

                    // Screenshot Detail Bottom Sheet
                    uiState.detailSheetItem?.let { detailItem ->
                        ScreenshotDetailBottomSheet(
                            item = detailItem,
                            deletedItems = uiState.deleted,
                            onSelectItem = viewModel::openDetailSheet,
                            onDismiss = viewModel::closeDetailSheet,
                            onKeep = { viewModel.markKept(detailItem.mediaStoreId) },
                            onChangeTimer = {
                                viewModel.closeDetailSheet()
                                viewModel.openTimerPickerFor(
                                    ids = listOf(detailItem.mediaStoreId),
                                    initialDurationMillis = detailItem.timerDurationMillis
                                        ?: uiState.preferences.defaultTimerMillis
                                )
                            },
                            onCancelTimer = {
                                viewModel.cancelTimer(detailItem.mediaStoreId)
                            },
                            onStageDelete = {
                                viewModel.stageForDeletion(listOf(detailItem.mediaStoreId))
                            },
                            onRestoreFromDeleted = {
                                viewModel.restoreFromDeleted(listOf(detailItem.mediaStoreId))
                            },
                            onMoveToAndroidTrash = {
                                viewModel.moveDeletedToAndroidTrash(listOf(detailItem.mediaStoreId))
                            },
                            onPermanentDelete = {
                                viewModel.permanentlyDeleteFromDeleted(listOf(detailItem.mediaStoreId))
                            }
                        )
                    }

                    // Timer Picker Sheet (Single or Bulk)
                    if (uiState.timerPickerTargetIds.isNotEmpty()) {
                        val count = uiState.timerPickerTargetIds.size
                        TimerPickerBottomSheet(
                            title = if (count == 1) "Schedule cleanup timer" else "Schedule timer for $count screenshots",
                            subtitle = "Screenshots stay in Inbox until the timer expires, then appear in Trash ready for removal.",
                            initialDurationMillis = uiState.timerPickerInitialMillis,
                            activeCombination = uiState.preferences.activeTimerCombination,
                            onDismiss = viewModel::closeTimerPicker,
                            onConfirmDuration = { durationMillis, isCustomSelection ->
                                viewModel.applyTimer(
                                    ids = uiState.timerPickerTargetIds,
                                    durationMillis = durationMillis,
                                    isCustomSelection = isCustomSelection
                                )
                            }
                        )
                    }

                    // Dedicated In-App GitHub Update Dialog (separate from screenshot overlay popup)
                    val availableUpdate = uiState.updateState.availableUpdate
                    if (uiState.updateState.showUpdateDialog && availableUpdate != null) {
                        UpdateAvailableDialog(
                            update = availableUpdate,
                            installedVersion = BuildConfig.VERSION_NAME,
                            downloadState = uiState.updateState.downloadState,
                            directApkInstallSupported = uiState.updateState.directApkInstallSupported,
                            onDownloadUpdate = viewModel::startUpdateDownload,
                            onCancelDownload = viewModel::cancelUpdateDownload,
                            onOpenUnknownSourcesSettings = viewModel::requestUnknownSourcesSettings,
                            onRetryInstall = viewModel::retryPendingApkInstall,
                            onViewReleaseNotes = {
                                viewModel.openExternalGitHubUrl(availableUpdate.releaseUrl)
                            },
                            onDismissLater = viewModel::dismissUpdateDialog
                        )
                    }

                    // Priority 1 Foreground Activity Popup Host (no TYPE_APPLICATION_OVERLAY over ShotBin itself)
                    val appContainer = (application as ShotBinApplication).container
                    val foregroundPopup by appContainer.popupDeliveryCoordinator.foregroundPopupState.collectAsStateWithLifecycle()

                    // Once-per-process community support dialog (never over onboarding, update, or decision popups)
                    val showCommunityPrompt by viewModel.showCommunityPrompt.collectAsStateWithLifecycle()
                    LaunchedEffect(
                        uiState.preferencesLoaded,
                        uiState.preferences.onboardingCompleted,
                        uiState.updateState.showUpdateDialog,
                        foregroundPopup
                    ) {
                        if (uiState.preferencesLoaded &&
                            uiState.preferences.onboardingCompleted &&
                            !uiState.updateState.showUpdateDialog &&
                            foregroundPopup == null
                        ) {
                            viewModel.maybeShowCommunityPrompt()
                        }
                    }

                    if (showCommunityPrompt &&
                        !uiState.updateState.showUpdateDialog &&
                        foregroundPopup == null &&
                        uiState.detailSheetItem == null &&
                        uiState.timerPickerTargetIds.isEmpty()
                    ) {
                        com.ishaan.shotbin.ui.components.CommunityEngagementDialog(
                            onStarOnGitHub = viewModel::onCommunityPromptStarClick,
                            onShareWithFriends = viewModel::onCommunityPromptShareClick,
                            onDontShowAgain = viewModel::dismissCommunityPromptPermanently,
                            onDismissSession = viewModel::dismissCommunityPromptForSession
                        )
                    }
                    foregroundPopup?.let { popupState ->
                        ForegroundDecisionPopupHost(
                            state = popupState,
                            onKeep = appContainer.decisionQueueCoordinator::onForegroundPopupKeep,
                            onDelete = appContainer.decisionQueueCoordinator::onForegroundPopupDelete,
                            onSelectTimer = appContainer.decisionQueueCoordinator::onForegroundPopupTimer,
                            onTimeout = appContainer.decisionQueueCoordinator::onForegroundPopupTimeout,
                            onManualDismiss = appContainer.decisionQueueCoordinator::onForegroundPopupManualDismiss,
                            onVisible = appContainer.decisionQueueCoordinator::onForegroundPopupVisible
                        )
                    }
                }
            }
        }

    override fun onStart() {
        super.onStart()
        ScreenshotMonitoringService.startIfNotRunning(this)
    }

    override fun onResume() {
        super.onResume()
        (application as ShotBinApplication).container.popupDeliveryCoordinator.setForegroundResumed(true)
        viewModel.onAppForeground()
        viewModel.onReturnFromInstallPermissionSettings()
        viewModel.checkForUpdatesOnForeground()
    }

    override fun onPause() {
        (application as ShotBinApplication).container.popupDeliveryCoordinator.setForegroundResumed(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE_DETAILS, false)) {
            intent.removeExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE_DETAILS)
            pendingUpdateDeepLink.value = true
            return
        }
        var openWorkspace = false
        when (intent.getStringExtra(ShotBinNotificationManager.EXTRA_OPEN_TAB)?.lowercase()) {
            ShotBinNotificationManager.TAB_PENDING, "inbox" -> {
                viewModel.selectTab(HomeTab.PENDING)
                openWorkspace = true
            }
            ShotBinNotificationManager.TAB_DELETED, "trash" -> {
                viewModel.selectTab(HomeTab.DELETED)
                openWorkspace = true
            }
            ShotBinNotificationManager.TAB_KEPT, "saved" -> {
                viewModel.selectTab(HomeTab.KEPT)
                openWorkspace = true
            }
        }
        val timerId = intent.getLongExtra(ShotBinNotificationManager.EXTRA_OPEN_TIMER_ID, -1L)
        if (timerId != -1L) {
            viewModel.openTimerPickerFor(listOf(timerId))
            intent.removeExtra(ShotBinNotificationManager.EXTRA_OPEN_TIMER_ID)
            openWorkspace = true
        }
        val deleteId = intent.getLongExtra(ShotBinNotificationManager.EXTRA_REQUEST_DELETE_ID, -1L)
        if (deleteId != -1L) {
            viewModel.stageForDeletion(listOf(deleteId))
            intent.removeExtra(ShotBinNotificationManager.EXTRA_REQUEST_DELETE_ID)
            openWorkspace = true
        }
        if (openWorkspace) {
            pendingWorkspaceDeepLink.value = true
        }
    }
}
