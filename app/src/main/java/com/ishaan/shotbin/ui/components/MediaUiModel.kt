package com.ishaan.shotbin.ui.components

import androidx.compose.runtime.Immutable
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import java.text.DateFormat
import java.util.Date

/**
 * Media-agnostic presentation adapter so reusable UI components (List, Grid, Swipe,
 * Badges, Previews, Action Bars) are not tightly coupled to screenshot-only naming
 * and can support additional image/video sources in future phases.
 */
@Immutable
data class MediaItemUiModel(
    val id: Long,
    val contentUri: String,
    val displayName: String,
    val sourcePath: String,
    val dateAddedMillis: Long,
    val lifecycleState: LifecycleState,
    val deletionState: DeletionState,
    val timerDurationMillis: Long?,
    val isCustomTimerOverride: Boolean,
    val expiresAtMillis: Long?,
    val trashedAtMillis: Long?,
    val purgeAtMillis: Long?,
    val retryCount: Int,
    val lastErrorMessage: String?
) {
    val isInShotBinQueue: Boolean
        get() = lifecycleState == LifecycleState.IN_APP_TRASH

    val isInAndroidTrash: Boolean
        get() = lifecycleState == LifecycleState.DELETED &&
            deletionState == DeletionState.TRASHED_RECOVERABLE

    val isDeletedItem: Boolean
        get() = isInShotBinQueue || isInAndroidTrash
}

fun ScreenshotEntity.toMediaUiModel(): MediaItemUiModel = MediaItemUiModel(
    id = mediaStoreId,
    contentUri = contentUri,
    displayName = displayName,
    sourcePath = relativePath,
    dateAddedMillis = dateAddedMillis,
    lifecycleState = lifecycleState,
    deletionState = deletionState,
    timerDurationMillis = timerDurationMillis,
    isCustomTimerOverride = isCustomTimerOverride,
    expiresAtMillis = expiresAtMillis,
    trashedAtMillis = trashedAtMillis,
    purgeAtMillis = purgeAtMillis,
    retryCount = retryCount,
    lastErrorMessage = lastErrorMessage
)

fun formatMediaCountdown(remainingMillis: Long): String {
    if (remainingMillis <= 0L) return "Expiring"
    val totalSeconds = remainingMillis / 1000L
    val days = totalSeconds / 86_400L
    val hours = (totalSeconds % 86_400L) / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        days > 0 -> "${days}d ${hours}h left"
        hours > 0 -> "${hours}h ${minutes.toString().padStart(2, '0')}m left"
        minutes > 0 -> "${minutes}m ${seconds.toString().padStart(2, '0')}s left"
        else -> "${seconds}s left"
    }
}

fun formatCompactCountdown(remainingMillis: Long): String {
    if (remainingMillis <= 0L) return "0s"
    val totalSeconds = remainingMillis / 1000L
    val days = totalSeconds / 86_400L
    val hours = (totalSeconds % 86_400L) / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        days > 0 -> "${days}d"
        hours > 0 -> "${hours}h"
        minutes > 0 -> "${minutes}m"
        else -> "${seconds}s"
    }
}

fun formatRetentionRemaining(purgeAtMillis: Long?, nowMillis: Long): String {
    if (purgeAtMillis == null) return "30-day retention"
    val remaining = purgeAtMillis - nowMillis
    if (remaining <= 0L) return "Retention ended · ready to clear"
    val totalHours = remaining / 3_600_000L
    val days = totalHours / 24L
    val hours = totalHours % 24L
    return when {
        days > 0 -> "${days}d ${hours}h left"
        hours > 0 -> "${hours}h left"
        else -> "<1h left"
    }
}

fun formatDeletedTimestamp(trashedAtMillis: Long?): String {
    if (trashedAtMillis == null) return ""
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        .format(Date(trashedAtMillis))
}

fun MediaItemUiModel.supportingStatusText(nowMillis: Long = System.currentTimeMillis()): String =
    when {
        isInShotBinQueue -> {
            val capturedText = formatDeletedTimestamp(dateAddedMillis)
            val retention = formatRetentionRemaining(purgeAtMillis, nowMillis)
            buildString {
                if (capturedText.isNotBlank()) append("Captured ").append(capturedText).append(" · ")
                append(retention)
            }
        }
        isInAndroidTrash -> {
            val whenText = formatDeletedTimestamp(trashedAtMillis)
            if (whenText.isNotBlank()) "Moved to Android Trash · $whenText" else "In Android Trash"
        }
        lifecycleState == LifecycleState.TIMED -> {
            val expiresText = formatDeletedTimestamp(expiresAtMillis)
            if (expiresText.isNotBlank()) "Scheduled · $expiresText" else "Scheduled cleanup"
        }
        lifecycleState == LifecycleState.PENDING_DECISION ->
            "Swipe or tap to delete, schedule, or save."
        lifecycleState == LifecycleState.KEPT ->
            "Protected from ShotBin's scheduled cleanup."
        else -> ""
    }
