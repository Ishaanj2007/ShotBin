package com.ishaan.shotbin.platform

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.ishaan.shotbin.data.local.VolumeCheckpointDao
import com.ishaan.shotbin.data.local.VolumeCheckpointEntity
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.ScreenshotClassification
import com.ishaan.shotbin.domain.ScreenshotClassifier

data class ReconcilerVolumeResult(
    val volumeName: String,
    val mediaStoreVersion: String,
    val currentGeneration: Long,
    val isFullSync: Boolean,
    val matchedScreenshots: List<DetectedScreenshot>,
    val allExistingIds: Set<Long>,
    val pendingCount: Int,
    val queryFailed: Boolean
)

data class ReconcilerBatchResult(
    val volumeResults: List<ReconcilerVolumeResult>,
    val accessLevel: MediaAccessLevel
) {
    val allMatchedScreenshots: List<DetectedScreenshot>
        get() = volumeResults.flatMap { it.matchedScreenshots }
    val allExistingIds: Set<Long>
        get() = volumeResults.flatMapTo(mutableSetOf()) { it.allExistingIds }
    val hasPendingRecords: Boolean
        get() = volumeResults.any { it.pendingCount > 0 }
    val anyQueryFailed: Boolean
        get() = volumeResults.any { it.queryFailed }
}

/**
 * Generation-based MediaStore reconciler using per-volume checkpoints
 * (`volumeName`, `mediaStoreVersion`, `lastGeneration`).
 */
class MediaStoreReconciler(
    private val context: Context,
    private val mediaScanner: MediaStoreScanner,
    private val checkpointDao: VolumeCheckpointDao,
    private val diagnostics: DetectionDiagnostics,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    /**
     * Records up-to-date MediaStore version and generation checkpoints for all external volumes
     * after a non-failed scan with no pending writes.
     */
    suspend fun syncVolumeCheckpoints(
        nowMillis: Long = clockMillis(),
        hasPendingRecords: Boolean = false
    ) {
        if (hasPendingRecords) return
        val volumes = runCatching { MediaStore.getExternalVolumeNames(context) }
            .getOrElse { setOf(MediaStore.VOLUME_EXTERNAL_PRIMARY) }
            .ifEmpty { setOf(MediaStore.VOLUME_EXTERNAL_PRIMARY) }
        for (volumeName in volumes) {
            val version = runCatching { MediaStore.getVersion(context, volumeName) }.getOrNull() ?: continue
            val generation = runCatching { MediaStore.getGeneration(context, volumeName) }.getOrDefault(0L)
            checkpointDao.upsert(
                VolumeCheckpointEntity(
                    volumeName = volumeName,
                    mediaStoreVersion = version,
                    lastGeneration = generation,
                    updatedAtMillis = nowMillis
                )
            )
        }
    }

    suspend fun reconcileVolumes(
        customFolders: Set<String>,
        correlationId: String? = null
    ): ReconcilerBatchResult {
        val access = mediaScanner.checkMediaAccessLevel()
        if (access == MediaAccessLevel.DENIED) {
            diagnostics.record(
                type = DetectionEventType.PERMISSION_CHANGED,
                detail = "MediaStoreReconciler skipped: media access DENIED",
                isError = true,
                correlationId = correlationId
            )
            return ReconcilerBatchResult(emptyList(), access)
        }

        val volumes = runCatching { MediaStore.getExternalVolumeNames(context) }
            .getOrElse { setOf(MediaStore.VOLUME_EXTERNAL_PRIMARY) }
            .ifEmpty { setOf(MediaStore.VOLUME_EXTERNAL_PRIMARY) }

        val results = mutableListOf<ReconcilerVolumeResult>()
        for (volumeName in volumes) {
            results.add(reconcileSingleVolume(volumeName, customFolders, correlationId))
        }
        return ReconcilerBatchResult(results, access)
    }

    private suspend fun reconcileSingleVolume(
        volumeName: String,
        customFolders: Set<String>,
        correlationId: String?
    ): ReconcilerVolumeResult {
        val currentVersion = runCatching { MediaStore.getVersion(context, volumeName) }.getOrNull() ?: "unknown"
        val currentGen = runCatching { MediaStore.getGeneration(context, volumeName) }.getOrDefault(0L)
        val checkpoint = checkpointDao.getByVolume(volumeName)
        val isFullSync = checkpoint == null || checkpoint.mediaStoreVersion != currentVersion

        val volumeUri = runCatching { MediaStore.Images.Media.getContentUri(volumeName) }
            .getOrElse { MediaStore.Images.Media.EXTERNAL_CONTENT_URI }

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.IS_PENDING,
            MediaStore.Images.Media.IS_TRASHED,
            MediaStore.MediaColumns.GENERATION_ADDED,
            MediaStore.MediaColumns.GENERATION_MODIFIED
        )

        val selection: String?
        val selectionArgs: Array<String>?
        if (checkpoint != null && !isFullSync) {
            selection = "${MediaStore.MediaColumns.GENERATION_ADDED} > ? OR ${MediaStore.MediaColumns.GENERATION_MODIFIED} > ?"
            val genStr = checkpoint.lastGeneration.toString()
            selectionArgs = arrayOf(genStr, genStr)
        } else {
            selection = null
            selectionArgs = null
        }

        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            if (selection != null) {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
            }
            putStringArray(
                ContentResolver.QUERY_ARG_SORT_COLUMNS,
                arrayOf(MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media._ID)
            )
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
        }

        val cursorResult = runCatching {
            context.contentResolver.query(volumeUri, projection, queryArgs, null)
        }
        if (cursorResult.isFailure) {
            val err = cursorResult.exceptionOrNull()?.javaClass?.simpleName ?: "UnknownError"
            diagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "MediaStoreReconciler query failed (volume=$volumeName, err=$err)",
                isError = true,
                correlationId = correlationId
            )
            return ReconcilerVolumeResult(
                volumeName = volumeName,
                mediaStoreVersion = currentVersion,
                currentGeneration = currentGen,
                isFullSync = isFullSync,
                matchedScreenshots = emptyList(),
                allExistingIds = emptySet(),
                pendingCount = 0,
                queryFailed = true
            )
        }

        val matched = mutableListOf<DetectedScreenshot>()
        val existingIds = mutableSetOf<Long>()
        var pendingCount = 0
        val now = clockMillis()

        val cursor = cursorResult.getOrNull()
        if (cursor != null) {
            cursor.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Images.Media._ID)
                val nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val pathCol = c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                val mimeCol = c.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val sizeCol = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                val dateAddedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val dateTakenCol = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val dateModifiedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val pendingCol = c.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                val trashedCol = c.getColumnIndex(MediaStore.Images.Media.IS_TRASHED)

                while (idCol >= 0 && c.moveToNext()) {
                    val id = runCatching { c.getLong(idCol) }.getOrDefault(0L)
                    if (id <= 0L) continue
                    val relativePath = if (pathCol >= 0) runCatching { c.getString(pathCol) }.getOrNull().orEmpty() else ""
                    val displayName = if (nameCol >= 0) runCatching { c.getString(nameCol) }.getOrNull().orEmpty() else ""
                    val mimeType = if (mimeCol >= 0) runCatching { c.getString(mimeCol) }.getOrNull() else null
                    val sizeBytes = if (sizeCol >= 0) runCatching { c.getLong(sizeCol) }.getOrDefault(0L).coerceAtLeast(0L) else 0L
                    val isPending = pendingCol >= 0 && runCatching { c.getInt(pendingCol) }.getOrDefault(0) == 1
                    val isTrashed = trashedCol >= 0 && runCatching { c.getInt(trashedCol) }.getOrDefault(0) == 1

                    when (
                        val classification = ScreenshotClassifier.classify(
                            relativePath = relativePath,
                            displayName = displayName,
                            mimeType = mimeType,
                            sizeBytes = sizeBytes,
                            isPending = isPending,
                            isTrashed = isTrashed,
                            customFolders = customFolders
                        )
                    ) {
                        is ScreenshotClassification.Match -> {
                            existingIds.add(id)
                            val dateAddedRaw = if (dateAddedCol >= 0) runCatching { c.getLong(dateAddedCol) }.getOrDefault(0L) else 0L
                            val dateTakenRaw = if (dateTakenCol >= 0) runCatching { c.getLong(dateTakenCol) }.getOrDefault(0L) else 0L
                            val dateModifiedRaw = if (dateModifiedCol >= 0) runCatching { c.getLong(dateModifiedCol) }.getOrDefault(0L) else 0L
                            val timestampMillis = MediaStoreScanner.normalizeMediaTimestampMillis(
                                dateAddedRaw = dateAddedRaw,
                                dateTakenRaw = dateTakenRaw,
                                dateModifiedRaw = dateModifiedRaw,
                                fallbackMillis = now
                            )
                            val itemUri: Uri = ContentUris.withAppendedId(volumeUri, id)
                            matched.add(
                                DetectedScreenshot(
                                    mediaStoreId = id,
                                    contentUri = itemUri.toString(),
                                    displayName = displayName.ifBlank { "Screenshot_$id.png" },
                                    relativePath = relativePath.ifBlank { "Pictures/Screenshots/" },
                                    sizeBytes = sizeBytes,
                                    dateAddedMillis = timestampMillis
                                )
                            )
                        }
                        is ScreenshotClassification.Pending -> {
                            pendingCount++
                            existingIds.add(id)
                            diagnostics.record(
                                type = DetectionEventType.PENDING_RECORD_ENCOUNTERED,
                                detail = "Pending record id=$id (volume=$volumeName, reason=${classification.reason})",
                                correlationId = correlationId
                            )
                        }
                        is ScreenshotClassification.Rejected -> Unit
                    }
                }
            }
        }

        // Only advance checkpoint if query succeeded and no pending records block the generation
        if (pendingCount == 0 && currentGen > 0L) {
            checkpointDao.upsert(
                VolumeCheckpointEntity(
                    volumeName = volumeName,
                    mediaStoreVersion = currentVersion,
                    lastGeneration = currentGen,
                    updatedAtMillis = now
                )
            )
        }

        return ReconcilerVolumeResult(
            volumeName = volumeName,
            mediaStoreVersion = currentVersion,
            currentGeneration = currentGen,
            isFullSync = isFullSync,
            matchedScreenshots = matched,
            allExistingIds = existingIds,
            pendingCount = pendingCount,
            queryFailed = false
        )
    }
}
