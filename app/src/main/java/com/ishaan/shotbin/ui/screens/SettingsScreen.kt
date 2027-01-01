package com.ishaan.shotbin.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.BuildConfig
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.ItemsDeletedCountingRule
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.domain.CustomPathValidationResult
import com.ishaan.shotbin.domain.FolderMatcher
import com.ishaan.shotbin.platform.DetectionDiagnosticEvent
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.CustomPathFeedbackKind
import com.ishaan.shotbin.ui.CustomPathUiState
import com.ishaan.shotbin.ui.FolderSourceUiModel
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.UpdateUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.ishaan.shotbin.ui.components.ConnectedGroupOption
import com.ishaan.shotbin.ui.components.ExpressiveConnectedButtonGroup
import com.ishaan.shotbin.ui.components.OverlayLayoutSelector
import com.ishaan.shotbin.ui.components.ShotBinCountPill
import com.ishaan.shotbin.ui.components.ShotBinInsetDivider
import com.ishaan.shotbin.ui.components.ShotBinSectionHeader
import com.ishaan.shotbin.ui.components.ShotBinSurfaceCard
import com.ishaan.shotbin.ui.components.ShotBinTokens
import com.ishaan.shotbin.ui.components.ThemeGalleryGrid
import com.ishaan.shotbin.ui.components.TimerPickerBottomSheet
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.OverlayThemeConfig
import com.ishaan.shotbin.ui.theme.TimerMonoStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    permissionHealth: PermissionHealth,
    onNavigateBack: () -> Unit,
    onSetDefaultTimer: (Long) -> Unit,
    onSetDeletionMode: (DeletionMode) -> Unit,
    onSetSwipeRight: (SwipeAction) -> Unit,
    onSetSwipeLeft: (SwipeAction) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetOverlayLayoutStyle: (OverlayLayoutStyle) -> Unit = {},
    onSetPopupTimeoutBehaviour: (PopupTimeoutBehaviour) -> Unit = {},
    overlayThemeConfig: OverlayThemeConfig? = null,
    onSetDynamicColor: (Boolean) -> Unit = {},
    onAddCustomFolder: (String) -> Unit,
    onRemoveCustomFolder: (String) -> Unit,
    onSetAnonymousCrashDiag: (Boolean) -> Unit,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onTestPopup: () -> Unit,
    onScanNow: () -> Unit,
    folderSources: List<FolderSourceUiModel> = emptyList(),
    onSetItemsDeletedCountingRule: (ItemsDeletedCountingRule) -> Unit = {},
    onOpenManageSources: () -> Unit = {},
    onSetThemePreset: (ThemePreset) -> Unit = { preset ->
        onSetDynamicColor(preset == ThemePreset.MATERIAL_YOU)
    },
    updateState: UpdateUiState = UpdateUiState(),
    onOpenAbout: () -> Unit = {},
    detectionDiagnostics: List<DetectionDiagnosticEvent> = emptyList(),
    pendingDecisionQueueCount: Int = 0,
    onResetPopupPosition: () -> Unit = {},
    onClearDetectionDiagnostics: () -> Unit = {},
    customPathState: CustomPathUiState = CustomPathUiState(),
    onClearCustomPathFeedback: () -> Unit = {},
    onSelectTimerPreset: (TimerPresets.TimerCombinationPreset) -> Unit = {},
    onSaveCustomTimerPreset: (editingId: String?, name: String, timer1Millis: Long, timer2Millis: Long, timer3Millis: Long) -> Unit = { _, _, _, _, _ -> },
    onDeleteCustomTimerPreset: (String) -> Unit = {}
) {
    var showDefaultTimerSheet by remember { mutableStateOf(false) }
    var editingCustomPreset by remember { mutableStateOf<TimerPresets.TimerCombinationPreset?>(null) }
    var showCreateCustomPresetDialog by remember { mutableStateOf(false) }
    var showAddFolderInput by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var customFolderDraft by remember { mutableStateOf("") }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    // Clear draft ONLY after persistence actually succeeded
    LaunchedEffect(customPathState.lastSavedEventId) {
        if (customPathState.lastSavedEventId > 0L) {
            customFolderDraft = ""
        }
    }

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .testTag("settings_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Navigate back"
                        )
                    }
                },
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ShotBinTokens.ScreenHorizontalPadding, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // SECTION 1: Overlay Layout (moved to top for quick discovery)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(
                        title = "Overlay layout",
                        trailing = {
                            ShotBinCountPill(
                                text = preferences.overlayLayoutStyle.displayName,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    )
                    Text(
                        text = "Choose how the screenshot prompt looks. Changes apply to the next newly captured screenshot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    OverlayLayoutSelector(
                        selectedStyle = preferences.overlayLayoutStyle,
                        themeConfig = overlayThemeConfig,
                        onSelectStyle = onSetOverlayLayoutStyle
                    )
                    ShotBinSurfaceCard {
                        PermissionListItem(
                            icon = Icons.Rounded.Layers,
                            title = "Overlay popup",
                            status = if (permissionHealth.overlayGranted) "Enabled" else "Optional (off)",
                            granted = permissionHealth.overlayGranted,
                            actionLabel = "Configure",
                            onClick = onOpenOverlaySettings
                        )
                        ShotBinInsetDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(ShotBinTokens.CardPadding),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = onTestPopup,
                                shape = ShotBinTokens.ControlShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_test_popup_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Preview ${preferences.overlayLayoutStyle.displayName}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (preferences.hasSavedPopupPosition || preferences.hasSavedQuickRingPosition) {
                            ShotBinInsetDivider()
                            ListItem(
                                modifier = Modifier
                                    .clickable(onClick = onResetPopupPosition)
                                    .testTag("settings_reset_popup_position"),
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Rounded.CenterFocusStrong,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                headlineContent = {
                                    Text("Reset popup position", style = MaterialTheme.typography.titleSmall)
                                },
                                supportingContent = {
                                    Text(
                                        text = "Return the floating popup and Quick Ring to their default positions.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            )
                        }
                    }
                }

                // SECTION 2: Appearance (collapsible dropdown, consumes existing theme system directly)
                var appearanceExpanded by rememberSaveable { mutableStateOf(false) }
                val chevronRotation by animateFloatAsState(
                    targetValue = if (appearanceExpanded) 180f else 0f,
                    label = "appearanceChevronRotation"
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Appearance")
                    ShotBinSurfaceCard {
                        ListItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { appearanceExpanded = !appearanceExpanded }
                                .testTag("settings_appearance_toggle"),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = "Appearance & themes",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "${preferences.themeMode.label} · ${preferences.themePreset.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (appearanceExpanded) "Collapse appearance" else "Expand appearance",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.rotate(chevronRotation)
                                )
                            }
                        )
                        AnimatedVisibility(visible = appearanceExpanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ShotBinInsetDivider()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(ShotBinTokens.CardPadding),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Mode",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        ExpressiveConnectedButtonGroup(
                                            options = ThemeMode.entries.map { mode ->
                                                ConnectedGroupOption(
                                                    value = mode,
                                                    label = mode.label,
                                                    testTag = "theme_${mode.name.lowercase()}"
                                                )
                                            },
                                            selectedValue = preferences.themeMode,
                                            onSelect = onSetThemeMode
                                        )
                                    }

                                    ShotBinInsetDivider(modifier = Modifier.padding(horizontal = 0.dp))

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "Color theme",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        ThemeGalleryGrid(
                                            selectedPreset = preferences.themePreset,
                                            themeMode = preferences.themeMode,
                                            onSelectPreset = onSetThemePreset
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // SECTION 2: Media sources
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Media sources")
                    Text(
                        text = "Choose which folders ShotBin watches for new screenshots.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    ShotBinSurfaceCard {
                        val lostAccessCount = folderSources.count { !it.hasAccess }
                        ListItem(
                            modifier = Modifier
                                .clickable(onClick = onOpenManageSources)
                                .testTag("settings_manage_sources_button"),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = if (lostAccessCount > 0) {
                                        Icons.Rounded.WarningAmber
                                    } else {
                                        Icons.Rounded.FolderCopy
                                    },
                                    contentDescription = null,
                                    tint = if (lostAccessCount > 0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            },
                            headlineContent = {
                                Text("Manage sources", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                val summary = when {
                                    lostAccessCount > 0 ->
                                        "${folderSources.size} connected via Android picker · $lostAccessCount need reconnect"
                                    folderSources.isEmpty() ->
                                        "Choose folders via Android picker (SAF) to grant direct folder access"
                                    else ->
                                        "Default Screenshots + ${folderSources.size} connected folder(s)"
                                }
                                Text(
                                    text = summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (lostAccessCount > 0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Open Manage Sources",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        )

                        ShotBinInsetDivider()

                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            headlineContent = {
                                Text("Default Screenshots", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                Text(
                                    text = FolderMatcher.defaultScreenshotPathHints.take(3).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Active",
                                    tint = LocalShotBinColors.current.kept,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        )

                        ShotBinInsetDivider()

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                    Column {
                                        Text(
                                            text = "Custom path filters",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "Match additional screenshot folders using their Android storage path (includes nested subfolders). Uses MediaStore access rather than folder permissions; camera photos stay excluded unless added.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                FilledTonalButton(
                                    onClick = {
                                        showAddFolderInput = !showAddFolderInput
                                        if (!showAddFolderInput) {
                                            onClearCustomPathFeedback()
                                        }
                                    },
                                    shape = ShotBinTokens.ControlShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("toggle_add_folder_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CreateNewFolder,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (showAddFolderInput) "Done" else "Add")
                                }
                            }

                            if (preferences.customFolders.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    preferences.customFolders.sorted().forEach { folder ->
                                        InputChip(
                                            selected = true,
                                            onClick = { onRemoveCustomFolder(folder) },
                                            label = { Text(folder) },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Remove $folder",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            modifier = Modifier.testTag(
                                                "custom_folder_chip_${FolderMatcher.normalizePath(folder)}"
                                            )
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = showAddFolderInput) {
                                val validation = remember(customFolderDraft) {
                                    FolderMatcher.validateCustomPath(customFolderDraft)
                                }
                                val isDuplicateDraft = remember(customFolderDraft, preferences.customFolders) {
                                    if (validation is CustomPathValidationResult.Valid) {
                                        preferences.customFolders.any {
                                            FolderMatcher.normalizePath(it) == validation.normalizedKey
                                        }
                                    } else {
                                        false
                                    }
                                }
                                val canSubmit = validation is CustomPathValidationResult.Valid &&
                                    !customPathState.isSaving
                                val inlineValidationError = when {
                                    customFolderDraft.isBlank() -> null
                                    validation is CustomPathValidationResult.Invalid -> validation.reason
                                    isDuplicateDraft -> "Folder path already exists"
                                    else -> null
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = customFolderDraft,
                                            onValueChange = { next ->
                                                customFolderDraft = next
                                                if (customPathState.feedbackMessage != null) {
                                                    onClearCustomPathFeedback()
                                                }
                                            },
                                            placeholder = { Text("e.g. Pictures/CustomShots") },
                                            singleLine = true,
                                            isError = inlineValidationError != null ||
                                                customPathState.feedbackKind == CustomPathFeedbackKind.ERROR,
                                            enabled = !customPathState.isSaving,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(
                                                onDone = {
                                                    if (canSubmit) {
                                                        onAddCustomFolder(customFolderDraft)
                                                    }
                                                }
                                            ),
                                            shape = ShotBinTokens.ControlShape,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("custom_folder_input")
                                        )
                                        Button(
                                            onClick = {
                                                if (canSubmit) {
                                                    onAddCustomFolder(customFolderDraft)
                                                }
                                            },
                                            enabled = canSubmit,
                                            shape = ShotBinTokens.ControlShape,
                                            modifier = Modifier
                                                .height(52.dp)
                                                .testTag("add_custom_folder_button")
                                        ) {
                                            if (customPathState.isSaving) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .testTag("add_custom_folder_loading"),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Add, contentDescription = "Save folder path")
                                            }
                                        }
                                    }

                                    val statusText = customPathState.feedbackMessage ?: inlineValidationError
                                    val statusColor = when {
                                        customPathState.feedbackMessage != null -> when (customPathState.feedbackKind) {
                                            CustomPathFeedbackKind.SUCCESS -> LocalShotBinColors.current.kept
                                            CustomPathFeedbackKind.INFO -> MaterialTheme.colorScheme.primary
                                            CustomPathFeedbackKind.WARNING -> MaterialTheme.colorScheme.tertiary
                                            CustomPathFeedbackKind.ERROR -> MaterialTheme.colorScheme.error
                                            CustomPathFeedbackKind.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        inlineValidationError != null -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }

                                    if (statusText != null) {
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = statusColor,
                                            modifier = Modifier.testTag("custom_path_feedback_text")
                                        )
                                    } else {
                                        Text(
                                            text = "Enter a relative path like Pictures/MyScreenshots or DCIM/Captures. For direct folder access, use Manage sources above.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // SECTION 3: Cleanup behaviour (collapsible dropdowns: timers/popup, deletion/gestures)
                var cleanupExpanded by rememberSaveable { mutableStateOf(false) }
                val cleanupChevronRotation by animateFloatAsState(
                    targetValue = if (cleanupExpanded) 180f else 0f,
                    label = "cleanupChevronRotation"
                )
                var deletionExpanded by rememberSaveable { mutableStateOf(false) }
                val deletionChevronRotation by animateFloatAsState(
                    targetValue = if (deletionExpanded) 180f else 0f,
                    label = "deletionChevronRotation"
                )
                val activeCombination = preferences.activeTimerCombination
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Cleanup behaviour")
                    ShotBinSurfaceCard {
                        ListItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { cleanupExpanded = !cleanupExpanded }
                                .testTag("settings_cleanup_toggle"),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = "Timers & popup",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "${activeCombination.name} · ${TimerPresets.formatDuration(preferences.defaultTimerMillis)} · ${preferences.popupTimeoutBehaviour.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (cleanupExpanded) "Collapse timers and popup" else "Expand timers and popup",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.rotate(cleanupChevronRotation)
                                )
                            }
                        )
                        AnimatedVisibility(visible = cleanupExpanded) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                ShotBinInsetDivider()
                                // Global default timer
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(ShotBinTokens.CardPadding),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Timer preset combination",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "Choose three expiry durations available when managing screenshots.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                            // Built-in & custom 3-duration combination cards
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TimerPresets.allCombinations(preferences.customTimerPresets).forEach { combination ->
                                    val isSelected = activeCombination.id == combination.id
                                    androidx.compose.material3.Surface(
                                        shape = ShotBinTokens.CompactCardShape,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        },
                                        border = androidx.compose.foundation.BorderStroke(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectTimerPreset(combination) }
                                            .testTag("settings_preset_combo_${combination.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = combination.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (isSelected) {
                                                        ShotBinCountPill(
                                                            text = "Active",
                                                            containerColor = MaterialTheme.colorScheme.primary,
                                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                                        )
                                                    }
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    combination.durations.forEach { d ->
                                                        ShotBinCountPill(
                                                            text = TimerPresets.formatDuration(d),
                                                            containerColor = LocalShotBinColors.current.timerContainer,
                                                            contentColor = LocalShotBinColors.current.onTimerContainer
                                                        )
                                                    }
                                                }
                                            }
                                            if (combination.isCustom) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    IconButton(
                                                        onClick = {
                                                            editingCustomPreset = combination
                                                            showCreateCustomPresetDialog = true
                                                        },
                                                        modifier = Modifier.testTag("settings_edit_custom_preset_${combination.id}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Edit,
                                                            contentDescription = "Edit ${combination.name}"
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = { onDeleteCustomTimerPreset(combination.id) },
                                                        modifier = Modifier.testTag("settings_delete_custom_preset_${combination.id}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Delete ${combination.name}"
                                                        )
                                                    }
                                                }
                                            } else if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = "${combination.name} active",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    editingCustomPreset = null
                                    showCreateCustomPresetDialog = true
                                },
                                shape = ShotBinTokens.ControlShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_add_custom_preset")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add custom 3-timer preset")
                            }

                            ShotBinInsetDivider()

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Quick swipe-down timer",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Applied immediately when you swipe down on a screenshot.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TimerPresets.presetsForCombination(activeCombination).forEach { preset ->
                                    FilterChip(
                                        selected = preferences.defaultTimerMillis == preset.durationMillis,
                                        onClick = { onSetDefaultTimer(preset.durationMillis) },
                                        label = {
                                            Text(
                                                text = preset.label,
                                                style = TimerMonoStyle,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("settings_default_${preset.label}")
                                    )
                                }
                                val isAdHocCustom = activeCombination.durations.none {
                                    it == preferences.defaultTimerMillis
                                }
                                FilterChip(
                                    selected = isAdHocCustom,
                                    onClick = { showDefaultTimerSheet = true },
                                    label = {
                                        Text(
                                            text = "Custom",
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("settings_default_custom")
                                )
                            }

                            ShotBinInsetDivider()

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Popup Timeout Behaviour",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Choose what happens when you don't respond within 5 seconds.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                PopupTimeoutBehaviour.entries.forEach { behaviour ->
                                    val isSelected = preferences.popupTimeoutBehaviour == behaviour
                                    val detailText = when (behaviour) {
                                        PopupTimeoutBehaviour.KEEP ->
                                            "No action = Keep. Your screenshot stays safe."
                                        PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER ->
                                            "No action = Apply your default timer (${TimerPresets.formatDuration(preferences.defaultTimerMillis)})."
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(ShotBinTokens.ControlShape)
                                            .clickable { onSetPopupTimeoutBehaviour(behaviour) }
                                            .padding(horizontal = 4.dp, vertical = 6.dp)
                                            .testTag("settings_timeout_${behaviour.storedValue.lowercase()}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = null
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = behaviour.label,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = detailText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "Explicitly dismissing the popup or interrupting the overlay keeps screenshots safe.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                                }
                            }
                        }

                        ShotBinInsetDivider()

                        // Deletion mode, swipe actions, counting rule (collapsible)
                        val deletionModeSummary = if (preferences.deletionMode == DeletionMode.MOVE_TO_TRASH) {
                            "Android Trash"
                        } else {
                            "Permanent"
                        }
                        ListItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { deletionExpanded = !deletionExpanded }
                                .testTag("settings_deletion_toggle"),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = "Deletion & swipe actions",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "$deletionModeSummary · ${preferences.swipeRightAction.label} / ${preferences.swipeLeftAction.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (deletionExpanded) "Collapse deletion and swipe actions" else "Expand deletion and swipe actions",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.rotate(deletionChevronRotation)
                                )
                            }
                        )
                        AnimatedVisibility(visible = deletionExpanded) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                ShotBinInsetDivider()
                                // Deletion mode
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(ShotBinTokens.CardPadding),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                            Text(
                                text = "Android deletion mode",
                                style = MaterialTheme.typography.titleSmall
                            )
                            ExpressiveConnectedButtonGroup(
                                options = listOf(
                                    ConnectedGroupOption(
                                        value = DeletionMode.MOVE_TO_TRASH,
                                        label = "Android Trash",
                                        testTag = "settings_mode_trash"
                                    ),
                                    ConnectedGroupOption(
                                        value = DeletionMode.PERMANENT_DELETE,
                                        label = "Permanent",
                                        testTag = "settings_mode_permanent"
                                    )
                                ),
                                selectedValue = preferences.deletionMode,
                                onSelect = onSetDeletionMode
                            )
                            Text(
                                text = if (preferences.deletionMode == DeletionMode.MOVE_TO_TRASH) {
                                    "Cleared Trash items move to your device's Trash after Android confirmation."
                                } else {
                                    "Cleared Trash items request permanent deletion via Android."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        ShotBinInsetDivider()

                        // Swipe gestures
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(ShotBinTokens.CardPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Swipe right action",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    SwipeAction.entries.forEach { action ->
                                        FilterChip(
                                            selected = preferences.swipeRightAction == action,
                                            onClick = { onSetSwipeRight(action) },
                                            label = { Text(action.label) },
                                            modifier = Modifier.testTag("swipe_right_${action.name.lowercase()}")
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Swipe left action",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    SwipeAction.entries.forEach { action ->
                                        FilterChip(
                                            selected = preferences.swipeLeftAction == action,
                                            onClick = { onSetSwipeLeft(action) },
                                            label = { Text(action.label) },
                                            modifier = Modifier.testTag("swipe_left_${action.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }

                        ShotBinInsetDivider()

                        // Analytics counting rule
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 10.dp)
                        ) {
                            Text(
                                text = "Items Deleted counting rule",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = ShotBinTokens.CardPadding)
                            )
                            ItemsDeletedCountingRule.entries.forEach { rule ->
                                val selected = preferences.itemsDeletedCountingRule == rule
                                val tag = when (rule) {
                                    ItemsDeletedCountingRule.ON_ANDROID_TRASH -> "counting_rule_on_android_trash"
                                    ItemsDeletedCountingRule.ON_PERMANENT_DELETE -> "counting_rule_on_permanent_delete"
                                }
                                ListItem(
                                    modifier = Modifier
                                        .clickable(role = Role.RadioButton) {
                                            onSetItemsDeletedCountingRule(rule)
                                        }
                                        .testTag(tag),
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    leadingContent = {
                                        RadioButton(
                                            selected = selected,
                                            onClick = null
                                        )
                                    },
                                    headlineContent = {
                                        Text(
                                            text = rule.label,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            text = rule.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                )
                            }
                            Text(
                                text = "Storage Reclaimed always counts confirmed permanent deletions only.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = ShotBinTokens.CardPadding)
                            )
                        }
                            }
                        }
                    }
                }

                // SECTION 3: Behaviour (Media access, Scan now, Detection diagnostics)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Screenshot detection & diagnostics")
                    Text(
                        text = "Manage photo access for automatic detection, run a manual scan, or inspect recent detection events.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    ShotBinSurfaceCard {
                        PermissionListItem(
                            icon = Icons.Rounded.PhotoLibrary,
                            title = "Media access",
                            status = when (permissionHealth.mediaAccessLevel) {
                                MediaAccessLevel.FULL -> "Full access granted — automatic detection active"
                                MediaAccessLevel.PARTIAL -> "Limited access — new screenshots may not be detected automatically"
                                MediaAccessLevel.DENIED -> "Denied — automatic detection is off"
                            },
                            granted = permissionHealth.mediaAccessLevel == MediaAccessLevel.FULL,
                            actionLabel = when (permissionHealth.mediaAccessLevel) {
                                MediaAccessLevel.FULL -> "Granted"
                                MediaAccessLevel.PARTIAL -> "Full access"
                                MediaAccessLevel.DENIED -> "Grant"
                            },
                            onClick = onRequestMediaPermission
                        )
                        ShotBinInsetDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(ShotBinTokens.CardPadding),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onScanNow,
                                shape = ShotBinTokens.ControlShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_scan_now_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Scan now", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        ShotBinInsetDivider()
                        ListItem(
                            modifier = Modifier
                                .clickable { showDiagnosticsDialog = true }
                                .testTag("settings_detection_diagnostics_button"),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.BugReport,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            headlineContent = {
                                Text("Detection diagnostics", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                Text(
                                    text = "Access: ${permissionHealth.mediaAccessLevel.name.lowercase()} · Queue: $pendingDecisionQueueCount · ${detectionDiagnostics.size} event(s)",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Inspect detection diagnostics",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        )
                    }
                }

                // SECTION 4: Notifications
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Notifications")
                    Text(
                        text = "Used for background monitoring status, fallback screenshot prompts, and update alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    ShotBinSurfaceCard {
                        PermissionListItem(
                            icon = Icons.Rounded.Notifications,
                            title = "Notifications",
                            status = if (permissionHealth.notificationsGranted) {
                                "Allowed — monitoring status, fallback prompts & update alerts"
                            } else {
                                "Disabled — enable to receive fallback prompts & update alerts"
                            },
                            granted = permissionHealth.notificationsGranted,
                            actionLabel = if (permissionHealth.notificationsGranted) "Allowed" else "Enable",
                            onClick = onRequestNotificationPermission
                        )
                    }
                }

                // SECTION 5: About & Updates
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(
                        title = "About & updates",
                        trailing = {
                            ShotBinCountPill(
                                text = "v${BuildConfig.VERSION_NAME}",
                                containerColor = if (updateState.availableUpdate != null) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (updateState.availableUpdate != null) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    )
                    Text(
                        text = "App version, release updates, developer links, and privacy options.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    ShotBinSurfaceCard {
                        // Clickable About ShotBin entry (dynamic BuildConfig version + live update badge)
                        val availableUpdate = updateState.availableUpdate
                        ListItem(
                            modifier = Modifier
                                .clickable(onClick = onOpenAbout)
                                .testTag("settings_about_button"),
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            headlineContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("About ShotBin", style = MaterialTheme.typography.titleSmall)
                                    if (availableUpdate != null) {
                                        ShotBinCountPill(
                                            text = "v${availableUpdate.normalizedVersion}",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.testTag("settings_update_badge")
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                Text(
                                    text = if (availableUpdate != null) {
                                        "Update available · Installed v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                                    } else {
                                        "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · Developer, updates, license & privacy"
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Open About ShotBin",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        )
                        ShotBinInsetDivider()
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = {
                                Text("Anonymous crash reports", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                Text(
                                    text = "Opt-in only. Never includes images or filenames.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = preferences.anonymousCrashDiagnosticsEnabled,
                                    onCheckedChange = onSetAnonymousCrashDiag,
                                    modifier = Modifier.testTag("anon_crash_diag_switch")
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showDefaultTimerSheet) {
        TimerPickerBottomSheet(
            title = "Global default timer",
            subtitle = "Used whenever you swipe down on a screenshot.",
            initialDurationMillis = preferences.defaultTimerMillis,
            activeCombination = preferences.activeTimerCombination,
            onDismiss = { showDefaultTimerSheet = false },
            onConfirmDuration = { millis, _ ->
                onSetDefaultTimer(millis)
                showDefaultTimerSheet = false
            }
        )
    }

    if (showCreateCustomPresetDialog) {
        CustomTimerPresetDialog(
            initialPreset = editingCustomPreset,
            existingCustomPresets = preferences.customTimerPresets,
            onDismiss = {
                showCreateCustomPresetDialog = false
                editingCustomPreset = null
            },
            onSave = { name, t1, t2, t3 ->
                onSaveCustomTimerPreset(editingCustomPreset?.id, name, t1, t2, t3)
                showCreateCustomPresetDialog = false
                editingCustomPreset = null
            }
        )
    }

    if (showDiagnosticsDialog) {
        DetectionDiagnosticsDialog(
            permissionHealth = permissionHealth,
            pendingDecisionQueueCount = pendingDecisionQueueCount,
            events = detectionDiagnostics,
            onClear = onClearDetectionDiagnostics,
            onDismiss = { showDiagnosticsDialog = false }
        )
    }
}

@Composable
private fun DetectionDiagnosticsDialog(
    permissionHealth: PermissionHealth,
    pendingDecisionQueueCount: Int,
    events: List<DetectionDiagnosticEvent>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("detection_diagnostics_dialog"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = ShotBinTokens.HeroShape,
        title = {
            Text(
                text = "Detection diagnostics",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Media: ${permissionHealth.mediaAccessLevel} · Overlay: ${if (permissionHealth.overlayGranted) "On" else "Off"} · Queue: $pendingDecisionQueueCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Structured events only (no filenames, URIs, or image bytes).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (events.isEmpty()) {
                    Text(
                        text = "No detection events recorded in this session yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    events.takeLast(30).asReversed().forEach { event ->
                        val timeText = timeFormatter.format(Date(event.timestampMillis))
                        Text(
                            text = "[$timeText] ${event.type.name}: ${event.detail}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (event.isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("diagnostics_close_button")
            ) {
                Text("Close")
            }
        },
        dismissButton = {
            if (events.isNotEmpty()) {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("diagnostics_clear_button")
                ) {
                    Text("Clear")
                }
            }
        }
    )
}

private enum class DurationInputUnit(val label: String, val unitMillis: Long) {
    MINUTES("Min", TimerPresets.MIN_DURATION_MILLIS),
    HOURS("Hr", TimerPresets.ONE_HOUR_MILLIS),
    DAYS("Day", TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
}

private fun decomposeDuration(durationMillis: Long): Pair<Int, DurationInputUnit> {
    val mins = (durationMillis / TimerPresets.MIN_DURATION_MILLIS).coerceAtLeast(1L)
    return when {
        mins >= 48L * 60L && mins % (60L * 24L) == 0L -> (mins / (60L * 24L)).toInt() to DurationInputUnit.DAYS
        mins % 60L == 0L -> (mins / 60L).toInt() to DurationInputUnit.HOURS
        else -> mins.toInt() to DurationInputUnit.MINUTES
    }
}

@Composable
private fun CustomTimerPresetDialog(
    initialPreset: TimerPresets.TimerCombinationPreset?,
    existingCustomPresets: List<TimerPresets.TimerCombinationPreset>,
    onDismiss: () -> Unit,
    onSave: (name: String, timer1Millis: Long, timer2Millis: Long, timer3Millis: Long) -> Unit
) {
    var nameDraft by remember(initialPreset?.id) { mutableStateOf(initialPreset?.name ?: "") }
    var shortMillis by remember(initialPreset?.id) {
        mutableStateOf(initialPreset?.timer1Millis ?: TimerPresets.FIFTEEN_MINUTES_MILLIS)
    }
    var mediumMillis by remember(initialPreset?.id) {
        mutableStateOf(initialPreset?.timer2Millis ?: TimerPresets.ONE_HOUR_MILLIS)
    }
    var longMillis by remember(initialPreset?.id) {
        mutableStateOf(initialPreset?.timer3Millis ?: TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
    }

    val sortedDurations = listOf(shortMillis, mediumMillis, longMillis).sorted()
    val validation = TimerPresets.validateCustomCombination(
        name = nameDraft,
        timer1Millis = sortedDurations[0],
        timer2Millis = sortedDurations[1],
        timer3Millis = sortedDurations[2],
        existingCustomPresets = existingCustomPresets,
        editingId = initialPreset?.id
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initialPreset == null) "Create timer combination" else "Edit timer combination")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { if (it.length <= TimerPresets.MAX_PRESET_NAME_LENGTH + 4) nameDraft = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                    placeholder = { Text("e.g. My Preset") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_preset_name_input")
                )
                DurationUnitInputRow(
                    label = "Short duration",
                    durationMillis = shortMillis,
                    tagPrefix = "short",
                    onChanged = { shortMillis = it }
                )
                DurationUnitInputRow(
                    label = "Medium duration",
                    durationMillis = mediumMillis,
                    tagPrefix = "medium",
                    onChanged = { mediumMillis = it }
                )
                DurationUnitInputRow(
                    label = "Long duration",
                    durationMillis = longMillis,
                    tagPrefix = "long",
                    onChanged = { longMillis = it }
                )

                val previewDurations = sortedDurations.joinToString(" · ") {
                    if (it >= TimerPresets.MIN_DURATION_MILLIS) TimerPresets.formatDuration(it) else "—"
                }
                Text(
                    text = "${nameDraft.trim().ifBlank { "Preview" }}: $previewDurations",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("custom_preset_preview")
                )

                if (validation is TimerPresets.CustomValidationResult.Invalid &&
                    (nameDraft.isNotEmpty() || sortedDurations.distinct().size < 3 || sortedDurations.any { it <= 0L })
                ) {
                    Text(
                        text = validation.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("custom_preset_validation_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (validation is TimerPresets.CustomValidationResult.Valid) {
                        onSave(
                            validation.normalizedName,
                            validation.timer1Millis,
                            validation.timer2Millis,
                            validation.timer3Millis
                        )
                    }
                },
                enabled = validation is TimerPresets.CustomValidationResult.Valid,
                modifier = Modifier.testTag("save_custom_preset_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun DurationUnitInputRow(
    label: String,
    durationMillis: Long,
    tagPrefix: String,
    onChanged: (Long) -> Unit
) {
    val (initialVal, initialUnit) = remember(durationMillis) { decomposeDuration(durationMillis) }
    var amountText by remember(tagPrefix) { mutableStateOf(initialVal.toString()) }
    var unit by remember(tagPrefix) { mutableStateOf(initialUnit) }

    fun propagate(rawText: String, nextUnit: DurationInputUnit) {
        val digitsOnly = rawText.filter { it.isDigit() }.take(4)
        amountText = digitsOnly
        unit = nextUnit
        val parsed = digitsOnly.toLongOrNull() ?: 0L
        onChanged(parsed * nextUnit.unitMillis)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = amountText,
                onValueChange = { propagate(it, unit) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .width(84.dp)
                    .testTag("custom_preset_${tagPrefix}_value")
            )
            DurationInputUnit.entries.forEach { option ->
                FilterChip(
                    selected = unit == option,
                    onClick = { propagate(amountText, option) },
                    label = { Text(option.label, maxLines = 1) },
                    modifier = Modifier.testTag("custom_preset_${tagPrefix}_unit_${option.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
private fun PermissionListItem(
    icon: ImageVector,
    title: String,
    status: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    val semantic = LocalShotBinColors.current
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) semantic.kept else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        headlineContent = {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
        },
        supportingContent = {
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) semantic.kept else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingContent = {
            if (granted) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "$title granted",
                    tint = semantic.kept,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                OutlinedButton(
                    onClick = onClick,
                    shape = ShotBinTokens.ControlShape,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    )
}
