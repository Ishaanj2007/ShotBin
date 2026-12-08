package com.ishaan.shotbin.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.domain.AnalyticsCalculator
import com.ishaan.shotbin.domain.AnalyticsMetric
import com.ishaan.shotbin.domain.AnalyticsPeriod
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.PendingFolderConfirmation
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.components.AnalyticsBarChart
import com.ishaan.shotbin.ui.components.ConnectedGroupOption
import com.ishaan.shotbin.ui.components.ExpressiveConnectedButtonGroup
import com.ishaan.shotbin.ui.components.ShotBinCountPill
import com.ishaan.shotbin.ui.components.ShotBinPressableCard
import com.ishaan.shotbin.ui.components.ShotBinSectionHeader
import com.ishaan.shotbin.ui.components.ShotBinTokens
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.StatNumberStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Compact, action-oriented Material 3 Expressive Home Dashboard.
 *
 * Exact vertical order:
 * 1. Compact ShotBin header (tappable brand identity)
 * 2. Clean Screenshots hero action (opens Pending in Polaroid Swipe Mode)
 * 3. Choose Folder & Manage Sources secondary actions
 * 4. Analytics header + period dropdown + two compact statistic cards
 * 5. Metric Connected ButtonGroup + rounded bar chart
 *
 * Bottom navigation stays intentionally hidden on Home.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDashboardScreen(
    uiState: ShotBinUiState,
    snackbarHostState: SnackbarHostState,
    onCleanScreenshots: () -> Unit,
    onChooseFolder: () -> Unit,
    onOpenManageSources: () -> Unit,
    onOpenSettings: () -> Unit,
    onScanNow: () -> Unit,
    onSelectAnalyticsPeriod: (AnalyticsPeriod) -> Unit,
    onSelectAnalyticsMetric: (AnalyticsMetric) -> Unit,
    onConfirmCleanFolderNow: () -> Unit,
    onDismissFolderDialog: () -> Unit,
    onRequestMediaPermission: () -> Unit = {},
    onImportPhotoPicker: () -> Unit = {}
) {
    val haptics = LocalHapticFeedback.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val lostAccessCount = uiState.folderSources.count { !it.hasAccess }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = ShotBinTokens.ScreenHorizontalPadding, vertical = 8.dp)
                .testTag("home_dashboard_screen"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(ShotBinTokens.SectionSpacing)
            ) {
                // 1. Compact ShotBin Header
                HomeDashboardHeader(
                    isScanning = uiState.isScanning,
                    onBrandTap = {
                        scope.launch { scrollState.animateScrollTo(0) }
                    },
                    onScanNow = onScanNow,
                    onOpenSettings = onOpenSettings
                )

                // 2. Review Screenshots Hero Card
                CleanScreenshotsHeroCard(
                    needsReviewCount = uiState.inboxNeedsReviewItems.size,
                    scheduledCount = uiState.inboxScheduledItems.size,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onCleanScreenshots()
                    }
                )

                // 3. Choose Folder & Manage Sources
                FolderActionsRow(
                    connectedSourceCount = uiState.folderSources.size,
                    lostAccessCount = lostAccessCount,
                    onChooseFolder = onChooseFolder,
                    onOpenManageSources = onOpenManageSources
                )

                // 3b. Accurate Android 14+ Partial / Denied Media Access notice
                if (uiState.permissionHealth.mediaAccessLevel != MediaAccessLevel.FULL) {
                    DashboardMediaAccessNoticeCard(
                        accessLevel = uiState.permissionHealth.mediaAccessLevel,
                        onGrantFullAccess = onRequestMediaPermission,
                        onImportPhotoPicker = onImportPhotoPicker
                    )
                }

                // 3c. Unobtrusive in-app recovery cue when both overlay & notifications were off
                if (uiState.inAppRecoveryPendingCount > 0) {
                    DashboardInAppRecoveryCard(
                        count = uiState.inAppRecoveryPendingCount,
                        onReviewPending = onCleanScreenshots
                    )
                }

                // 4 & 5. Analytics Stat Cards + Chart
                AnalyticsDashboardSection(
                    uiState = uiState,
                    onSelectPeriod = onSelectAnalyticsPeriod,
                    onSelectMetric = onSelectAnalyticsMetric
                )

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    uiState.pendingFolderConfirmation?.let { confirmation ->
        FolderSelectedConfirmationDialog(
            confirmation = confirmation,
            onCleanNow = onConfirmCleanFolderNow,
            onLater = onDismissFolderDialog
        )
    }
}

@Composable
private fun HomeDashboardHeader(
    isScanning: Boolean,
    onBrandTap: () -> Unit,
    onScanNow: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_dashboard_header"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(ShotBinTokens.ControlShape)
                .clickable(onClick = onBrandTap)
                .heightIn(min = 48.dp)
                .padding(end = 8.dp)
                .semantics {
                    contentDescription = "ShotBin Home"
                    role = Role.Button
                }
                .testTag("home_brand_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AutoDelete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "ShotBin",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1
                )
                Text(
                    text = "Timed Screenshot Remover",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onScanNow,
                enabled = !isScanning,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("dashboard_scan_button")
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Scan media",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("dashboard_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CleanScreenshotsHeroCard(
    needsReviewCount: Int,
    scheduledCount: Int,
    onClick: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    val badgeLabel = when {
        needsReviewCount > 0 && scheduledCount > 0 ->
            "$needsReviewCount to review · $scheduledCount scheduled"
        needsReviewCount > 0 ->
            "$needsReviewCount to review"
        scheduledCount > 0 ->
            "$scheduledCount scheduled"
        else -> "All caught up"
    }

    ShotBinPressableCard(
        onClick = onClick,
        shape = ShotBinTokens.HeroShape,
        containerColor = primaryColor,
        contentColor = onPrimaryColor,
        pressedScale = 0.98f,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_clean_screenshots_hero")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = ShotBinTokens.ControlShape,
                    color = onPrimaryColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Style,
                            contentDescription = null,
                            tint = onPrimaryColor,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                ShotBinCountPill(
                    text = badgeLabel,
                    containerColor = onPrimaryColor.copy(alpha = 0.18f),
                    contentColor = onPrimaryColor,
                    modifier = Modifier.testTag("home_hero_status_badge")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Review your screenshots",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = onPrimaryColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Choose what to delete, save, or schedule for later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = onPrimaryColor.copy(alpha = 0.9f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = ShotBinTokens.PillShape,
                    color = onPrimaryColor,
                    contentColor = primaryColor,
                    modifier = Modifier.testTag("home_hero_open_inbox_cta")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Open Inbox",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderActionsRow(
    connectedSourceCount: Int,
    lostAccessCount: Int,
    onChooseFolder: () -> Unit,
    onOpenManageSources: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_folder_actions_row"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShotBinPressableCard(
            onClick = onChooseFolder,
            shape = ShotBinTokens.CompactCardShape,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .testTag("home_choose_folder_button")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Choose Folder",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        ShotBinPressableCard(
            onClick = onOpenManageSources,
            shape = ShotBinTokens.CompactCardShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .testTag("home_manage_sources_button")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (lostAccessCount > 0) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = "Folder access issue",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.FolderCopy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = if (connectedSourceCount > 0) {
                        "Sources ($connectedSourceCount)"
                    } else {
                        "Manage Sources"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DashboardMediaAccessNoticeCard(
    accessLevel: MediaAccessLevel,
    onGrantFullAccess: () -> Unit,
    onImportPhotoPicker: () -> Unit
) {
    val isPartial = accessLevel == MediaAccessLevel.PARTIAL
    val title = if (isPartial) {
        "Limited photo access"
    } else {
        "Automatic screenshot detection is off"
    }
    val body = if (isPartial) {
        "Selected-photo access cannot guarantee automatic detection of new screenshots. Allow full photo access, or continue with Choose Folder and Photo Picker."
    } else {
        "Allow photo access to detect new screenshots automatically, or use Choose Folder and Photo Picker."
    }

    Surface(
        shape = ShotBinTokens.CompactCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_media_access_notice")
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
                    imageVector = Icons.Rounded.WarningAmber,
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
                    onClick = onGrantFullAccess,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("home_grant_full_access_button")
                ) {
                    Text(if (isPartial) "Grant full access" else "Grant access")
                }
                OutlinedButton(
                    onClick = onImportPhotoPicker,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("home_photo_picker_button")
                ) {
                    Text("Photo Picker")
                }
            }
        }
    }
}

@Composable
private fun AnalyticsDashboardSection(
    uiState: ShotBinUiState,
    onSelectPeriod: (AnalyticsPeriod) -> Unit,
    onSelectMetric: (AnalyticsMetric) -> Unit
) {
    val semantic = LocalShotBinColors.current
    var periodMenuExpanded by remember { mutableStateOf(false) }
    val snapshot = uiState.analyticsSnapshot

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_analytics_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Compact section header + inline Period Dropdown
        ShotBinSectionHeader(
            title = "Cleanup analytics",
            trailing = {
                Box {
                    Surface(
                        onClick = { periodMenuExpanded = true },
                        shape = ShotBinTokens.ControlShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("analytics_period_dropdown")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = uiState.analyticsPeriod.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Select analytics period",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = periodMenuExpanded,
                        onDismissRequest = { periodMenuExpanded = false }
                    ) {
                        AnalyticsPeriod.entries.forEach { period ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = period.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (period == uiState.analyticsPeriod) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                },
                                onClick = {
                                    periodMenuExpanded = false
                                    onSelectPeriod(period)
                                },
                                modifier = Modifier.testTag("period_option_${period.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        )

        // 4. Two Compact Statistic Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedCountStatCard(
                title = "Items Deleted",
                targetCount = snapshot.totalItemsDeleted,
                icon = Icons.Rounded.AutoDelete,
                accentContainer = semantic.timerContainer,
                accentContent = semantic.onTimerContainer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_card_items_deleted")
            )

            AnimatedStorageStatCard(
                title = "Storage Reclaimed",
                targetBytes = snapshot.totalBytesReclaimed,
                icon = Icons.Rounded.DataUsage,
                accentContainer = semantic.keptContainer,
                accentContent = semantic.onKeptContainer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_card_storage_reclaimed")
            )
        }

        // Metric Toggle ButtonGroup
        val metricOptions = remember {
            listOf(
                ConnectedGroupOption(
                    value = AnalyticsMetric.ITEMS_DELETED,
                    label = AnalyticsMetric.ITEMS_DELETED.label,
                    selectedIcon = Icons.Rounded.AutoDelete,
                    unselectedIcon = Icons.Outlined.AutoDelete,
                    testTag = "metric_btn_items_deleted"
                ),
                ConnectedGroupOption(
                    value = AnalyticsMetric.STORAGE_RECLAIMED,
                    label = AnalyticsMetric.STORAGE_RECLAIMED.label,
                    selectedIcon = Icons.Rounded.DataUsage,
                    unselectedIcon = Icons.Outlined.DataUsage,
                    testTag = "metric_btn_storage_reclaimed"
                )
            )
        }
        ExpressiveConnectedButtonGroup(
            options = metricOptions,
            selectedValue = uiState.analyticsMetric,
            onSelect = onSelectMetric,
            modifier = Modifier.testTag("analytics_metric_button_group")
        )

        // 5. Rounded Bar Chart
        AnalyticsBarChart(
            snapshot = snapshot,
            metric = uiState.analyticsMetric
        )
    }
}

@Composable
private fun AnimatedCountStatCard(
    title: String,
    targetCount: Int,
    icon: ImageVector,
    accentContainer: Color,
    accentContent: Color,
    modifier: Modifier = Modifier
) {
    val animated = remember { Animatable(targetCount.toFloat()) }
    LaunchedEffect(targetCount) {
        animated.animateTo(
            targetValue = targetCount.toFloat(),
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
        )
    }
    val displayText = AnalyticsCalculator.formatCompactCount(animated.value.roundToInt())

    StatCardFrame(
        title = title,
        valueText = displayText,
        icon = icon,
        accentContainer = accentContainer,
        accentContent = accentContent,
        modifier = modifier
    )
}

@Composable
private fun AnimatedStorageStatCard(
    title: String,
    targetBytes: Long,
    icon: ImageVector,
    accentContainer: Color,
    accentContent: Color,
    modifier: Modifier = Modifier
) {
    val animated = remember { Animatable(targetBytes.toFloat()) }
    LaunchedEffect(targetBytes) {
        animated.animateTo(
            targetValue = targetBytes.toFloat(),
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
        )
    }
    val displayText = AnalyticsCalculator.formatStorageSize(animated.value.roundToLong())

    StatCardFrame(
        title = title,
        valueText = displayText,
        icon = icon,
        accentContainer = accentContainer,
        accentContent = accentContent,
        modifier = modifier
    )
}

@Composable
private fun StatCardFrame(
    title: String,
    valueText: String,
    icon: ImageVector,
    accentContainer: Color,
    accentContent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = ShotBinTokens.CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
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
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accentContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentContent,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = valueText,
                style = StatNumberStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DashboardInAppRecoveryCard(
    count: Int,
    onReviewPending: () -> Unit
) {
    val noun = if (count == 1) "screenshot" else "screenshots"
    Surface(
        shape = ShotBinTokens.CardShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_in_app_recovery_notice")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "$count new $noun in Inbox",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "Floating popups and notifications are off — review anytime here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            FilledTonalButton(
                onClick = onReviewPending,
                shape = ShotBinTokens.ControlShape,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("home_in_app_recovery_review_button")
            ) {
                Text("Review")
            }
        }
    }
}

@Composable
private fun FolderSelectedConfirmationDialog(
    confirmation: PendingFolderConfirmation,
    onCleanNow: () -> Unit,
    onLater: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onLater,
        modifier = Modifier.testTag("folder_selected_dialog"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = ShotBinTokens.HeroShape,
        icon = {
            Icon(
                imageVector = Icons.Rounded.CreateNewFolder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Folder added: ${confirmation.displayName}",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            val summary = when {
                !confirmation.hasAccess ->
                    "Folder saved without persistent permission. Reconnect anytime in Manage Sources."
                confirmation.discoveredCount == 0 ->
                    "Monitoring ${confirmation.relativePathHint}. Open Polaroid Swipe now or later?"
                else ->
                    "Found ${confirmation.discoveredCount} image${if (confirmation.discoveredCount == 1) "" else "s"} in ${confirmation.relativePathHint}. Review now in Polaroid Swipe?"
            }
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onCleanNow,
                shape = ShotBinTokens.ControlShape,
                modifier = Modifier.testTag("folder_dialog_clean_now")
            ) {
                Text("Review now")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onLater,
                modifier = Modifier.testTag("folder_dialog_later")
            ) {
                Text("Later")
            }
        }
    )
}
