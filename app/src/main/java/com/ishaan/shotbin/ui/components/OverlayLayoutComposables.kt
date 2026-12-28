package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.platform.OverlayPopupContent

/**
 * Shared stateless action callbacks for all four foreground Compose overlay layouts.
 */
data class OverlayLayoutCallbacks(
    val onKeep: () -> Unit,
    val onDelete: () -> Unit,
    val onSelectTimer: (Long) -> Unit,
    val onToggleCustomEditor: () -> Unit,
    val onDismiss: () -> Unit,
    val onCustomMinus: () -> Unit,
    val onCustomPlus: () -> Unit,
    val onCustomApply: () -> Unit
)

/**
 * Shared 2x2 timer grid displaying the 3 active combination durations plus Custom.
 * Never hardcodes durations.
 */
@Composable
internal fun OverlayTimerGrid2x2(
    choices: List<Long>,
    onSelectTimer: (Long) -> Unit,
    onCustomClick: () -> Unit,
    modifier: Modifier = Modifier,
    defaultTimerMillis: Long? = null
) {
    val resolved = choices.take(3).ifEmpty { TimerPresets.defaultCombination.durations }
    @Composable
    fun timerChip(ms: Long, chipModifier: Modifier) {
        val label = TimerPresets.formatDuration(ms)
        val isAccent = ms == defaultTimerMillis
        FilledTonalButton(
            onClick = { onSelectTimer(ms) },
            colors = if (isAccent) {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = chipModifier
                .heightIn(min = 42.dp)
                .testTag("foreground_popup_timer_$label")
        ) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            resolved.getOrNull(0)?.let { ms -> timerChip(ms, Modifier.weight(1f)) }
            resolved.getOrNull(1)?.let { ms -> timerChip(ms, Modifier.weight(1f)) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            resolved.getOrNull(2)?.let { ms -> timerChip(ms, Modifier.weight(1f)) }
            OutlinedButton(
                onClick = onCustomClick,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .testTag("foreground_popup_timer_custom")
            ) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Custom", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun OverlayCustomMinutesEditor(
    customMinutes: Int,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onApply: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onMinus,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.testTag("foreground_popup_custom_minus")
        ) { Text("−15m", maxLines = 1) }
        Text(
            text = TimerPresets.formatDuration(customMinutes * TimerPresets.MIN_DURATION_MILLIS),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        OutlinedButton(
            onClick = onPlus,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.testTag("foreground_popup_custom_plus")
        ) { Text("+15m", maxLines = 1) }
        Button(
            onClick = onApply,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.testTag("foreground_popup_custom_apply")
        ) { Text("Set", maxLines = 1) }
    }
}

@Composable
internal fun OverlayKeepDeleteRow(
    onKeep: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onKeep,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 46.dp)
                .testTag("foreground_popup_keep")
        ) {
            Text("Keep", maxLines = 1)
        }
        OutlinedButton(
            onClick = onDelete,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 46.dp)
                .testTag("foreground_popup_delete")
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Delete", maxLines = 1)
        }
    }
}

@Composable
internal fun OverlayThumbnail(
    contentUri: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = ShotBinTokens.ControlShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        if (contentUri.isNotBlank() && !contentUri.startsWith("shotbin://")) {
            AsyncImage(
                model = contentUri,
                contentDescription = "Captured screenshot preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = "Screenshot preview unavailable",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

/**
 * Layout 1: MINIMAL — Compact controls without a screenshot preview.
 */
@Composable
fun MinimalOverlayContent(
    content: OverlayPopupContent,
    progress: Float,
    showCustomEditor: Boolean,
    customMinutes: Int,
    callbacks: OverlayLayoutCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(14.dp)
            .testTag("overlay_layout_minimal"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = content.headingLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (content.hasMultipleQueued) {
                        "${content.queuePosition} of ${content.queueTotal} · ${content.timeoutSummaryLabel}"
                    } else {
                        content.timeoutSummaryLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = callbacks.onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("foreground_popup_dismiss")
                    .semantics { contentDescription = "Dismiss and keep screenshot" }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(ShotBinTokens.PillShape)
        )

        OverlayTimerGrid2x2(
            choices = content.resolvedTimerChoices(),
            defaultTimerMillis = content.defaultTimerMillis,
            onSelectTimer = callbacks.onSelectTimer,
            onCustomClick = callbacks.onToggleCustomEditor
        )

        if (showCustomEditor) {
            OverlayCustomMinutesEditor(
                customMinutes = customMinutes,
                onMinus = callbacks.onCustomMinus,
                onPlus = callbacks.onCustomPlus,
                onApply = callbacks.onCustomApply
            )
        }

        OverlayKeepDeleteRow(
            onKeep = callbacks.onKeep,
            onDelete = callbacks.onDelete
        )
    }
}

/**
 * Layout 2: SPLIT VIEW — Unified card with screenshot preview on the left and actions on the right.
 * Gracefully stacks vertically on narrow viewports so controls never clip.
 */
@Composable
fun SplitViewOverlayContent(
    content: OverlayPopupContent,
    progress: Float,
    showCustomEditor: Boolean,
    customMinutes: Int,
    callbacks: OverlayLayoutCallbacks,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(14.dp)
            .testTag("overlay_layout_split_view")
    ) {
        val isNarrow = maxWidth < 300.dp
        if (isNarrow) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayThumbnail(
                    contentUri = content.contentUri,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .testTag("overlay_preview_image")
                )
                SplitActionColumn(content, progress, showCustomEditor, customMinutes, callbacks)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OverlayThumbnail(
                    contentUri = content.contentUri,
                    modifier = Modifier
                        .width(96.dp)
                        .height(176.dp)
                        .testTag("overlay_preview_image")
                )
                Box(modifier = Modifier.weight(1f)) {
                    SplitActionColumn(content, progress, showCustomEditor, customMinutes, callbacks)
                }
            }
        }
    }
}

@Composable
private fun SplitActionColumn(
    content: OverlayPopupContent,
    progress: Float,
    showCustomEditor: Boolean,
    customMinutes: Int,
    callbacks: OverlayLayoutCallbacks
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = content.displayName.ifBlank { content.headingLabel },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (content.hasMultipleQueued) {
                        "${content.queuePosition} of ${content.queueTotal} · ${content.timeoutSummaryLabel}"
                    } else {
                        content.timeoutSummaryLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = callbacks.onDismiss,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("foreground_popup_dismiss")
                    .semantics { contentDescription = "Dismiss and keep screenshot" }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(ShotBinTokens.PillShape)
        )

        OverlayTimerGrid2x2(
            choices = content.resolvedTimerChoices(),
            defaultTimerMillis = content.defaultTimerMillis,
            onSelectTimer = callbacks.onSelectTimer,
            onCustomClick = callbacks.onToggleCustomEditor
        )

        if (showCustomEditor) {
            OverlayCustomMinutesEditor(
                customMinutes = customMinutes,
                onMinus = callbacks.onCustomMinus,
                onPlus = callbacks.onCustomPlus,
                onApply = callbacks.onCustomApply
            )
        }

        OverlayKeepDeleteRow(
            onKeep = callbacks.onKeep,
            onDelete = callbacks.onDelete
        )
    }
}

/**
 * Layout 3: PREVIEW FOCUS — Screenshot-first layout with a large constrained preview above actions.
 */
@Composable
fun PreviewFocusOverlayContent(
    content: OverlayPopupContent,
    progress: Float,
    showCustomEditor: Boolean,
    customMinutes: Int,
    callbacks: OverlayLayoutCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(14.dp)
            .testTag("overlay_layout_preview_focus"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = content.headingLabel,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = callbacks.onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("foreground_popup_dismiss")
                    .semantics { contentDescription = "Dismiss and keep screenshot" }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        OverlayThumbnail(
            contentUri = content.contentUri,
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .testTag("overlay_preview_image")
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = content.displayName.ifBlank { content.headingLabel },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (content.hasMultipleQueued) {
                    "${content.queuePosition} of ${content.queueTotal} · ${content.timeoutSummaryLabel}"
                } else {
                    content.timeoutSummaryLabel
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(ShotBinTokens.PillShape)
        )

        OverlayTimerGrid2x2(
            choices = content.resolvedTimerChoices(),
            defaultTimerMillis = content.defaultTimerMillis,
            onSelectTimer = callbacks.onSelectTimer,
            onCustomClick = callbacks.onToggleCustomEditor
        )

        if (showCustomEditor) {
            OverlayCustomMinutesEditor(
                customMinutes = customMinutes,
                onMinus = callbacks.onCustomMinus,
                onPlus = callbacks.onCustomPlus,
                onApply = callbacks.onCustomApply
            )
        }

        OverlayKeepDeleteRow(
            onKeep = callbacks.onKeep,
            onDelete = callbacks.onDelete
        )
    }
}

/**
 * Layout 4: BOTTOM DOCK — Compact floating panel anchored near the bottom of the screen.
 */
@Composable
fun BottomDockOverlayContent(
    content: OverlayPopupContent,
    progress: Float,
    showCustomEditor: Boolean,
    customMinutes: Int,
    callbacks: OverlayLayoutCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("overlay_layout_bottom_dock"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OverlayThumbnail(
                contentUri = content.contentUri,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("overlay_preview_image")
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = content.headingLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (content.hasMultipleQueued) {
                        "${content.queuePosition} of ${content.queueTotal} · ${content.timeoutSummaryLabel}"
                    } else {
                        content.timeoutSummaryLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = callbacks.onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("foreground_popup_dismiss")
                    .semantics { contentDescription = "Dismiss and keep screenshot" }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(ShotBinTokens.PillShape)
        )

        OverlayTimerGrid2x2(
            choices = content.resolvedTimerChoices(),
            defaultTimerMillis = content.defaultTimerMillis,
            onSelectTimer = callbacks.onSelectTimer,
            onCustomClick = callbacks.onToggleCustomEditor
        )

        if (showCustomEditor) {
            OverlayCustomMinutesEditor(
                customMinutes = customMinutes,
                onMinus = callbacks.onCustomMinus,
                onPlus = callbacks.onCustomPlus,
                onApply = callbacks.onCustomApply
            )
        }

        OverlayKeepDeleteRow(
            onKeep = callbacks.onKeep,
            onDelete = callbacks.onDelete
        )
    }
}
