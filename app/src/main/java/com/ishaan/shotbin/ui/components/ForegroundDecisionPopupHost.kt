package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.platform.ForegroundPopupState
import kotlinx.coroutines.delay

/**
 * Lifecycle-aware in-app Compose popup host used when ShotBin is in the RESUMED foreground state.
 * Starts the 5-second auto-Keep countdown only after the card is actually laid out and visible.
 */
@Composable
fun ForegroundDecisionPopupHost(
    state: ForegroundPopupState,
    onKeep: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onSelectTimer: (Long, Long) -> Unit,
    onTimeout: (Long) -> Unit,
    onManualDismiss: (Long) -> Unit,
    onVisible: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var isVisible by remember(state.entity.mediaStoreId) { mutableStateOf(false) }
    var progress by remember(state.entity.mediaStoreId) { mutableFloatStateOf(1f) }
    var showTimers by remember(state.entity.mediaStoreId) { mutableStateOf(false) }
    var showCustomEditor by remember(state.entity.mediaStoreId) { mutableStateOf(false) }
    var customMinutes by remember(state.entity.mediaStoreId) { mutableIntStateOf(60) }

    LaunchedEffect(state.entity.mediaStoreId, isVisible, showTimers) {
        if (!isVisible || showTimers) return@LaunchedEffect
        onVisible(state.entity.mediaStoreId)
        val totalMs = 5_000L
        val stepMs = 50L
        var remainingMs = totalMs
        while (remainingMs > 0L) {
            delay(stepMs)
            remainingMs = (remainingMs - stepMs).coerceAtLeast(0L)
            progress = remainingMs.toFloat() / totalMs.toFloat()
        }
        onTimeout(state.entity.mediaStoreId)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    if (coords.size.width > 0 && coords.size.height > 0 && !isVisible) {
                        isVisible = true
                    }
                }
                .testTag("foreground_decision_popup"),
            shape = ShotBinTokens.HeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "New screenshot",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (state.queueTotal > 1) {
                                "1 of ${state.queueTotal} · Auto-keeps in 5s"
                            } else {
                                "Auto-keeps in 5s"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onManualDismiss(state.entity.mediaStoreId) },
                        modifier = Modifier.testTag("foreground_popup_dismiss")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss")
                    }
                }

                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                )

                if (showTimers) {
                    val choices = state.timerChoicesMillis
                        .take(3)
                        .ifEmpty { TimerPresets.defaultCombination.durations }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        choices.forEach { durationMillis ->
                            val shortLabel = TimerPresets.formatDuration(durationMillis)
                            FilledTonalButton(
                                onClick = { onSelectTimer(state.entity.mediaStoreId, durationMillis) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("foreground_popup_timer_$shortLabel")
                            ) {
                                Text(shortLabel, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = { showCustomEditor = !showCustomEditor },
                            modifier = Modifier
                                .weight(1.1f)
                                .testTag("foreground_popup_timer_custom")
                        ) {
                            Text("Custom", maxLines = 1)
                        }
                    }
                    if (showCustomEditor) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { customMinutes = (customMinutes - 15).coerceAtLeast(15) },
                                modifier = Modifier.testTag("foreground_popup_custom_minus")
                            ) { Text("-15m") }
                            Text(
                                text = TimerPresets.formatDuration(customMinutes * TimerPresets.MIN_DURATION_MILLIS),
                                style = MaterialTheme.typography.labelLarge
                            )
                            OutlinedButton(
                                onClick = { customMinutes = (customMinutes + 15).coerceAtMost(7 * 24 * 60) },
                                modifier = Modifier.testTag("foreground_popup_custom_plus")
                            ) { Text("+15m") }
                            Button(
                                onClick = {
                                    onSelectTimer(
                                        state.entity.mediaStoreId,
                                        customMinutes * TimerPresets.MIN_DURATION_MILLIS
                                    )
                                },
                                modifier = Modifier.testTag("foreground_popup_custom_apply")
                            ) { Text("Apply") }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onKeep(state.entity.mediaStoreId) },
                        modifier = Modifier.weight(1f).testTag("foreground_popup_keep")
                    ) {
                        Text("Keep")
                    }
                    FilledTonalButton(
                        onClick = { showTimers = !showTimers },
                        modifier = Modifier.weight(1f).testTag("foreground_popup_timer")
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Timer")
                    }
                    OutlinedButton(
                        onClick = { onDelete(state.entity.mediaStoreId) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f).testTag("foreground_popup_delete")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
