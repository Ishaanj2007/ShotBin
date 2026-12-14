package com.ishaan.shotbin.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.TimerMonoStyle
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerPickerBottomSheet(
    title: String,
    subtitle: String,
    initialDurationMillis: Long,
    onDismiss: () -> Unit,
    onConfirmDuration: (durationMillis: Long, isCustomSelection: Boolean) -> Unit,
    customPresets: List<TimerPresets.TimerPresetItem> = emptyList()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialTotalMin = (initialDurationMillis / TimerPresets.MIN_DURATION_MILLIS).coerceAtLeast(1L)
    val isStandardPreset = TimerPresets.allPresets(customPresets).any { it.durationMillis == initialDurationMillis }

    var selectedDurationMillis by remember { mutableStateOf<Long?>(initialDurationMillis) }
    var showCustomPicker by remember { mutableStateOf(!isStandardPreset) }
    var isCustomSelection by remember { mutableStateOf(!isStandardPreset) }
    var customDays by remember { mutableIntStateOf((initialTotalMin / (60 * 24)).toInt()) }
    var customHours by remember { mutableIntStateOf(((initialTotalMin % (60 * 24)) / 60).toInt()) }
    var customMinutes by remember { mutableIntStateOf((initialTotalMin % 60).toInt()) }

    fun recomputeCustomMillis() {
        isCustomSelection = true
        val totalMinutes = (customDays * 24L * 60L) + (customHours * 60L) + customMinutes.toLong()
        selectedDurationMillis = if (totalMinutes > 0L) totalMinutes * TimerPresets.MIN_DURATION_MILLIS else null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = ShotBinTokens.HeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = ShotBinTokens.ScreenHorizontalPadding)
                .padding(bottom = 20.dp)
                .testTag("timer_picker_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TimerPresets.standardPresets.forEach { preset ->
                    val selected = !showCustomPicker && selectedDurationMillis == preset.durationMillis
                    FilterChip(
                        selected = selected,
                        onClick = {
                            showCustomPicker = false
                            isCustomSelection = false
                            selectedDurationMillis = preset.durationMillis
                            val presetTotalMin = (preset.durationMillis / TimerPresets.MIN_DURATION_MILLIS).coerceAtLeast(1L)
                            customDays = (presetTotalMin / (60 * 24)).toInt()
                            customHours = ((presetTotalMin % (60 * 24)) / 60).toInt()
                            customMinutes = (presetTotalMin % 60).toInt()
                        },
                        label = {
                            Text(
                                text = preset.label,
                                style = TimerMonoStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("timer_preset_${preset.label}")
                    )
                }
                customPresets.forEach { preset ->
                    val selected = !showCustomPicker && selectedDurationMillis == preset.durationMillis
                    FilterChip(
                        selected = selected,
                        onClick = {
                            showCustomPicker = false
                            isCustomSelection = false
                            selectedDurationMillis = preset.durationMillis
                            val presetTotalMin = (preset.durationMillis / TimerPresets.MIN_DURATION_MILLIS).coerceAtLeast(1L)
                            customDays = (presetTotalMin / (60 * 24)).toInt()
                            customHours = ((presetTotalMin % (60 * 24)) / 60).toInt()
                            customMinutes = (presetTotalMin % 60).toInt()
                        },
                        label = {
                            Text(
                                text = "${preset.name} (${preset.shortLabel})",
                                style = TimerMonoStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("timer_preset_${preset.id}")
                    )
                }
                FilterChip(
                    selected = showCustomPicker,
                    onClick = {
                        showCustomPicker = true
                        recomputeCustomMillis()
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Custom",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("timer_preset_custom")
                )
            }

            AnimatedVisibility(visible = showCustomPicker) {
                Surface(
                    shape = ShotBinTokens.CompactCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Custom duration",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DurationStepperColumn(
                                label = "Days",
                                value = customDays,
                                onDecrement = {
                                    if (customDays > 0) {
                                        customDays--
                                        recomputeCustomMillis()
                                    }
                                },
                                onIncrement = {
                                    if (customDays < TimerPresets.MAX_CUSTOM_DAYS) {
                                        customDays++
                                        recomputeCustomMillis()
                                    }
                                },
                                testTagPrefix = "custom_days",
                                modifier = Modifier.weight(1f)
                            )
                            DurationStepperColumn(
                                label = "Hours",
                                value = customHours,
                                onDecrement = {
                                    if (customHours > 0) {
                                        customHours--
                                        recomputeCustomMillis()
                                    }
                                },
                                onIncrement = {
                                    if (customHours < TimerPresets.MAX_CUSTOM_HOURS) {
                                        customHours++
                                        recomputeCustomMillis()
                                    }
                                },
                                testTagPrefix = "custom_hours",
                                modifier = Modifier.weight(1f)
                            )
                            DurationStepperColumn(
                                label = "Mins",
                                value = customMinutes,
                                onDecrement = {
                                    if (customMinutes >= TimerPresets.CUSTOM_MINUTE_STEP) {
                                        customMinutes -= TimerPresets.CUSTOM_MINUTE_STEP
                                    } else if (customMinutes > 0) {
                                        customMinutes = 0
                                    }
                                    recomputeCustomMillis()
                                },
                                onIncrement = {
                                    customMinutes = (customMinutes + TimerPresets.CUSTOM_MINUTE_STEP)
                                        .coerceAtMost(TimerPresets.MAX_CUSTOM_MINUTES)
                                    recomputeCustomMillis()
                                },
                                testTagPrefix = "custom_mins",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            val currentSelected = selectedDurationMillis
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = if (currentSelected != null) {
                    LocalShotBinColors.current.timerContainer.copy(alpha = 0.78f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = if (currentSelected != null) {
                                LocalShotBinColors.current.onTimerContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (currentSelected != null) "Expires after" else "Duration cleared",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (currentSelected != null) {
                                LocalShotBinColors.current.onTimerContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = currentSelected?.let { TimerPresets.formatDuration(it) } ?: "Not set",
                            style = TimerMonoStyle,
                            color = if (currentSelected != null) {
                                LocalShotBinColors.current.onTimerContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.testTag("timer_selected_summary")
                        )
                        if (currentSelected != null) {
                            TextButton(
                                onClick = {
                                    selectedDurationMillis = null
                                    showCustomPicker = false
                                    isCustomSelection = false
                                    customDays = 0
                                    customHours = 0
                                    customMinutes = 0
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .testTag("clear_timer_button")
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .weight(0.9f)
                        .heightIn(min = 48.dp)
                        .testTag("cancel_timer_button")
                ) {
                    Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                Button(
                    onClick = {
                        currentSelected?.let { duration ->
                            onConfirmDuration(duration, isCustomSelection)
                        }
                    },
                    enabled = currentSelected != null,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("confirm_timer_button")
                ) {
                    Text(
                        text = if (currentSelected != null) {
                            "Apply ${TimerPresets.formatDuration(currentSelected)}"
                        } else {
                            "Select duration"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DurationStepperColumn(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = ShotBinTokens.ControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(
                onClick = onIncrement,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .testTag("${testTagPrefix}_plus")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Increase $label",
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = value.toString().padStart(2, '0'),
                style = TimerMonoStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize),
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(
                onClick = onDecrement,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .testTag("${testTagPrefix}_minus")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Decrease $label",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenshotDetailBottomSheet(
    item: ScreenshotEntity,
    deletedItems: List<ScreenshotEntity> = emptyList(),
    onSelectItem: (Long) -> Unit = {},
    onDismiss: () -> Unit,
    onKeep: () -> Unit,
    onChangeTimer: () -> Unit,
    onCancelTimer: () -> Unit = {},
    onStageDelete: () -> Unit,
    onRestoreFromDeleted: () -> Unit,
    onMoveToAndroidTrash: () -> Unit,
    onPermanentDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val semantic = LocalShotBinColors.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val swipeNavThresholdPx = with(density) { 72.dp.toPx() }

    val mediaModel = remember(item) { item.toMediaUiModel() }
    val dateFormatter = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val nowMillis = remember(item) { System.currentTimeMillis() }

    val deletedIndex = remember(item.mediaStoreId, deletedItems) {
        if (mediaModel.isDeletedItem) {
            deletedItems.indexOfFirst { it.mediaStoreId == item.mediaStoreId }
        } else {
            -1
        }
    }
    val canSwipeDeleted = mediaModel.isDeletedItem && deletedIndex >= 0 && deletedItems.size > 1

    val currentDeletedIndex by rememberUpdatedState(deletedIndex)
    val currentDeletedItems by rememberUpdatedState(deletedItems)
    val currentOnSelectItem by rememberUpdatedState(onSelectItem)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = ShotBinTokens.HeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = ShotBinTokens.ScreenHorizontalPadding)
                .padding(bottom = 20.dp)
                .testTag("screenshot_detail_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Adaptive media preview (supports horizontal Deleted item navigation when inspecting Deleted)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (canSwipeDeleted) {
                            Modifier.pointerInput(item.mediaStoreId, deletedItems.size) {
                                val touchSlop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var rawX = 0f
                                    var rawY = 0f
                                    var horizontalLocked = false

                                    val finished = drag(down.id) { change ->
                                        val delta = change.positionChange()
                                        rawX += delta.x
                                        rawY += delta.y
                                        if (!horizontalLocked && hypot(rawX, rawY) > touchSlop) {
                                            if (abs(rawX) >= abs(rawY) * 1.15f) {
                                                horizontalLocked = true
                                            } else {
                                                return@drag
                                            }
                                        }
                                        if (horizontalLocked) {
                                            change.consume()
                                        }
                                    }

                                    if (finished && horizontalLocked) {
                                        val idx = currentDeletedIndex
                                        val list = currentDeletedItems
                                        if (rawX <= -swipeNavThresholdPx && idx in 0 until list.lastIndex) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            currentOnSelectItem(list[idx + 1].mediaStoreId)
                                        } else if (rawX >= swipeNavThresholdPx && idx > 0) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            currentOnSelectItem(list[idx - 1].mediaStoreId)
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = deletedIndex to mediaModel,
                    transitionSpec = {
                        val forward = targetState.first >= initialState.first
                        if (canSwipeDeleted && targetState.first != initialState.first) {
                            if (forward) {
                                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 4 } +
                                    fadeIn(tween(170))) togetherWith
                                    (slideOutHorizontally(tween(170)) { -it / 4 } + fadeOut(tween(140)))
                            } else {
                                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 4 } +
                                    fadeIn(tween(170))) togetherWith
                                    (slideOutHorizontally(tween(170)) { it / 4 } + fadeOut(tween(140)))
                            }
                        } else {
                            fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                        }
                    },
                    label = "detailPreviewTransition"
                ) { (_, activeModel) ->
                    AdaptiveMediaPreview(
                        contentUri = activeModel.contentUri,
                        contentDescription = activeModel.displayName,
                        shape = ShotBinTokens.CompactCardShape,
                        fillAvailableSpace = false,
                        minHeight = 200.dp,
                        maxHeight = 400.dp,
                        previewTag = "detail_media_preview",
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (canSwipeDeleted) {
                    ShotBinCountPill(
                        text = "${deletedIndex + 1} of ${deletedItems.size}",
                        containerColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                        contentColor = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .testTag("detail_deleted_position_indicator")
                    )
                }
            }

            if (mediaModel.isDeletedItem) {
                // §6 Clean Deleted item detail hierarchy:
                // 3. Filename -> 4. Status + retention -> 5. Capture date & source path -> 6. Restore + Trash -> 7. Delete permanently
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = mediaModel.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("detail_filename")
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MediaStatusChip(
                            item = mediaModel,
                            nowMillis = nowMillis,
                            modifier = Modifier.testTag("detail_status_badge")
                        )
                        val retentionNote = if (mediaModel.isInShotBinQueue) {
                            formatRetentionRemaining(mediaModel.purgeAtMillis, nowMillis)
                        } else {
                            "Managed by device Trash"
                        }
                        Text(
                            text = retentionNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = semantic.expired,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("detail_retention_info")
                        )
                    }

                    Text(
                        text = if (mediaModel.isInShotBinQueue) {
                            "These screenshots are held by ShotBin for recovery. They may still be present in your Gallery until you choose a final removal action."
                        } else {
                            "These screenshots have been moved to your device's Trash."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "${dateFormatter.format(Date(mediaModel.dateAddedMillis))} · ${mediaModel.sourcePath.trimEnd('/')}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("detail_metadata_line")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShotBinActionButton(
                        text = "Restore",
                        icon = Icons.Rounded.RestoreFromTrash,
                        tone = ShotBinActionTone.POSITIVE,
                        onClick = onRestoreFromDeleted,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detail_restore_button")
                    )

                    if (mediaModel.isInShotBinQueue) {
                        ShotBinActionButton(
                            text = "Android Trash",
                            icon = Icons.Rounded.DeleteOutline,
                            tone = ShotBinActionTone.NEUTRAL,
                            onClick = onMoveToAndroidTrash,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_android_trash_button")
                        )
                    }
                }

                ShotBinActionButton(
                    text = "Delete permanently",
                    icon = Icons.Rounded.DeleteForever,
                    tone = ShotBinActionTone.DESTRUCTIVE,
                    onClick = onPermanentDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_permanent_delete_button")
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    MediaStatusChip(
                        item = mediaModel,
                        nowMillis = nowMillis
                    )
                    Text(
                        text = mediaModel.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("detail_filename")
                    )
                    Text(
                        text = "${mediaModel.sourcePath} · ${dateFormatter.format(Date(mediaModel.dateAddedMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (mediaModel.expiresAtMillis != null && mediaModel.lifecycleState == LifecycleState.TIMED) {
                        Text(
                            text = "Scheduled cleanup: ${dateFormatter.format(Date(mediaModel.expiresAtMillis))}",
                            style = MaterialTheme.typography.labelMedium,
                            color = semantic.timer
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (mediaModel.lifecycleState != LifecycleState.KEPT) {
                        ShotBinActionButton(
                            text = "Keep",
                            icon = Icons.Rounded.CheckCircle,
                            tone = ShotBinActionTone.POSITIVE,
                            onClick = onKeep,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_keep_button")
                        )
                    }

                    ShotBinActionButton(
                        text = if (mediaModel.lifecycleState == LifecycleState.TIMED) "Change timer" else "Start timer",
                        icon = Icons.Rounded.Schedule,
                        tone = ShotBinActionTone.TIMER,
                        onClick = onChangeTimer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detail_timer_button")
                    )
                }

                if (mediaModel.lifecycleState == LifecycleState.TIMED) {
                    ShotBinActionButton(
                        text = "Cancel timer",
                        icon = Icons.Rounded.TimerOff,
                        tone = ShotBinActionTone.NEUTRAL,
                        onClick = onCancelTimer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_cancel_timer_button")
                    )
                }

                ShotBinActionButton(
                    text = "Delete",
                    icon = Icons.Rounded.DeleteOutline,
                    tone = ShotBinActionTone.DESTRUCTIVE,
                    onClick = onStageDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_delete_button")
                )
            }
        }
    }
}
