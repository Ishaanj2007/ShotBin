package com.ishaan.shotbin.platform

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.FolderMatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class MediaAccessLevel {
    FULL,
    PARTIAL,
    DENIED
}

data class MediaScanSummary(
    val matchingScreenshots: List<DetectedScreenshot>,
    val allExistingScreenshotIds: Set<Long>,
    val hasPendingRecords: Boolean,
    val pendingRecordCount: Int = 0,
    val pendingMediaIds: Set<Long> = emptySet(),
    val highestObservedImageId: Long = 0L,
    val queryFailed: Boolean = false,
    val errorMessage: String? = null
)

data class CaptureEventContext(
    val correlationId: String,
    val firstEventTimeMillis: Long,
    val latestEventTimeMillis: Long,
    val targetMediaStoreIds: Set<Long> = emptySet(),
    val hasCollectionEvent: Boolean = false,
    val attemptNumber: Int = 1,
    val isRetry: Boolean = false,
    val volumeName: String? = null
)

sealed interface SingleMediaItemResult {
    data class Resolved(val screenshot: DetectedScreenshot) : SingleMediaItemResult
    data class Pending(val mediaStoreId: Long) : SingleMediaItemResult
    data object NotMatching : SingleMediaItemResult
    data object NotFoundYet : SingleMediaItemResult
    data class QueryFailed(val reason: String) : SingleMediaItemResult
}

data class ObserverScanOutcome(
    val hasPendingRecords: Boolean,
    val newMatchesCount: Int,
    val mediaAccessAvailable: Boolean,
    val queryFailed: Boolean = false,
    val resolvedMediaIds: Set<Long> = emptySet(),
    val pendingMediaIds: Set<Long> = emptySet(),
    val nonMatchingMediaIds: Set<Long> = emptySet()
)

open class MediaStoreScanner(
    private val context: Context,
    private val diagnostics: DetectionDiagnostics = DetectionDiagnostics(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        /** Treat freshly written 0-byte screenshot rows within 90s as incomplete/pending writes. */
        private const val ZERO_BYTE_PENDING_WINDOW_MILLIS = 90_000L

        /** Grace buffer for MediaStore DATE_ADDED second-level truncation and minor clock skew. */
        private const val INCREMENTAL_TIMESTAMP_GRACE_MILLIS = 60_000L

        /**
         * Normalizes MediaStore timestamps defensively without assuming DATE_ADDED has millisecond
         * precision (MediaStore DATE_ADDED/DATE_MODIFIED are seconds, while DATE_TAKEN is millis).
         */
        fun normalizeMediaTimestampMillis(
            dateAddedRaw: Long,
            dateTakenRaw: Long,
            dateModifiedRaw: Long,
            fallbackMillis: Long
        ): Long {
            val normalizedAdded = normalizeEpoch(dateAddedRaw)
            val normalizedTaken = normalizeEpoch(dateTakenRaw)
            val normalizedModified = normalizeEpoch(dateModifiedRaw)
            return when {
                normalizedTaken > 0L && normalizedAdded > 0L &&
                    kotlin.math.abs(normalizedTaken - normalizedAdded) <= 120_000L -> normalizedTaken
                normalizedAdded > 0L -> normalizedAdded
                normalizedTaken > 0L -> normalizedTaken
                normalizedModified > 0L -> normalizedModified
                else -> fallbackMillis
            }
        }

        private fun normalizeEpoch(raw: Long): Long {
            if (raw <= 0L) return 0L
            // Values under 100 billion are Unix seconds; larger values are already milliseconds.
            return if (raw < 100_000_000_000L) raw * 1_000L else raw
        }
    }

    open fun checkMediaAccessLevel(): MediaAccessLevel {
        val fullGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED

        if (fullGranted) return MediaAccessLevel.FULL

        val partialGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED

        return if (partialGranted) MediaAccessLevel.PARTIAL else MediaAccessLevel.DENIED
    }

    /**
     * Queries a specific MediaStore image item URI directly when the ContentObserver provides
     * an item-level URI, prioritizing fast resolution of freshly captured screenshots while
     * distinguishing IS_PENDING/0-byte writes, non-matching images, not-visible-yet rows, and
     * query failures.
     */
    open fun scanSingleMediaItem(
        mediaStoreId: Long,
        customFolders: Set<String>,
        correlationId: String? = null
    ): SingleMediaItemResult {
        val baseUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return scanSingleMediaItemWithBaseUri(
            mediaStoreId = mediaStoreId,
            baseUri = baseUri,
            customFolders = customFolders,
            correlationId = correlationId
        )
    }

    open fun scanSingleMediaItemForVolume(
        mediaStoreId: Long,
        customFolders: Set<String>,
        correlationId: String? = null,
        volumeName: String? = null
    ): SingleMediaItemResult {
        if (!volumeName.isNullOrBlank()) {
            val volumeBaseUri = runCatching { MediaStore.Images.Media.getContentUri(volumeName) }.getOrNull()
            if (volumeBaseUri != null && volumeBaseUri != MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
                val res = scanSingleMediaItemWithBaseUri(
                    mediaStoreId = mediaStoreId,
                    baseUri = volumeBaseUri,
                    customFolders = customFolders,
                    correlationId = correlationId
                )
                if (res !is SingleMediaItemResult.NotFoundYet) {
                    return res
                }
            }
        }
        return scanSingleMediaItem(mediaStoreId, customFolders, correlationId)
    }

    private fun scanSingleMediaItemWithBaseUri(
        mediaStoreId: Long,
        baseUri: Uri,
        customFolders: Set<String>,
        correlationId: String? = null
    ): SingleMediaItemResult {
        if (mediaStoreId <= 0L) return SingleMediaItemResult.NotFoundYet
        val access = checkMediaAccessLevel()
        if (access == MediaAccessLevel.DENIED) {
            return SingleMediaItemResult.QueryFailed("PermissionDenied")
        }

        val queryStartMono = diagnostics.monotonicNowMillis()
        diagnostics.record(
            type = DetectionEventType.ITEM_QUERY_STARTED,
            detail = "Item URI query started (id=$mediaStoreId, access=$access)",
            correlationId = correlationId
        )

        fun finish(result: SingleMediaItemResult, status: String, incomplete: Boolean = false): SingleMediaItemResult {
            val elapsedMs = (diagnostics.monotonicNowMillis() - queryStartMono).coerceAtLeast(0L)
            diagnostics.record(
                type = DetectionEventType.ITEM_QUERY_COMPLETED,
                detail = "Item URI query completed (id=$mediaStoreId, status=$status, incomplete=$incomplete, queryMs=$elapsedMs)",
                isError = result is SingleMediaItemResult.QueryFailed,
                correlationId = correlationId
            )
            return result
        }

        val itemUri = ContentUris.withAppendedId(
            baseUri,
            mediaStoreId
        )
        val projection = buildMediaProjection()
        val cursorResult = queryUriWithPendingVisibility(
            uri = itemUri,
            projection = projection,
            includeSort = false
        )
        if (cursorResult.isFailure) {
            val errorClass = cursorResult.exceptionOrNull()?.javaClass?.simpleName ?: "UnknownError"
            diagnostics.record(
                type = DetectionEventType.ITEM_QUERY_FAILED,
                detail = "Item URI MediaStore query failed (id=$mediaStoreId, err=$errorClass)",
                isError = true,
                correlationId = correlationId
            )
            return finish(SingleMediaItemResult.QueryFailed(errorClass), status = "QueryFailed($errorClass)")
        }

        val cursor = cursorResult.getOrNull()
            ?: return finish(SingleMediaItemResult.NotFoundYet, status = "NotFoundYet", incomplete = true)
        val now = clockMillis()

        return try {
            cursor.use { c ->
                if (!c.moveToFirst()) {
                    return finish(SingleMediaItemResult.NotFoundYet, status = "NotFoundYet", incomplete = true)
                }
                val idCol = c.getColumnIndex(MediaStore.Images.Media._ID)
                val nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val pathCol = c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                val sizeCol = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                val dateAddedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val dateTakenCol = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val dateModifiedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val pendingCol = c.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                val trashedCol = c.getColumnIndex(MediaStore.Images.Media.IS_TRASHED)

                val isTrashed = trashedCol >= 0 && safeGetInt(c, trashedCol) == 1
                if (isTrashed) {
                    return finish(SingleMediaItemResult.NotMatching, status = "Trashed")
                }

                val relativePath = if (pathCol >= 0) safeGetString(c, pathCol) else ""
                val displayName = if (nameCol >= 0) safeGetString(c, nameCol) else ""
                val isPendingFlag = pendingCol >= 0 && safeGetInt(c, pendingCol) == 1

                // Some OEMs populate RELATIVE_PATH/DISPLAY_NAME (or use a .pending-* staging name)
                // only until IS_PENDING flips to 0. Keep treating pending non-camera items as pending.
                val matchesScreenshot = FolderMatcher.isScreenshot(relativePath, displayName, customFolders)
                if (!matchesScreenshot) {
                    val isExcludedCamera = FolderMatcher.isExcludedCameraPath(relativePath) &&
                        customFolders.none { FolderMatcher.matchesCustomPath(relativePath, it) }
                    if (isPendingFlag && !isExcludedCamera) {
                        diagnostics.record(
                            type = DetectionEventType.PENDING_RECORD_ENCOUNTERED,
                            detail = "Pending item URI id=$mediaStoreId awaiting final path/metadata",
                            correlationId = correlationId
                        )
                        return finish(SingleMediaItemResult.Pending(mediaStoreId), status = "PendingMetadata", incomplete = true)
                    }
                    diagnostics.record(
                        type = DetectionEventType.CANDIDATE_REJECTED,
                        detail = "Rejected non-screenshot item id=$mediaStoreId (cameraPath=$isExcludedCamera)",
                        correlationId = correlationId
                    )
                    return finish(SingleMediaItemResult.NotMatching, status = "NotMatching")
                }

                val resolvedId = if (idCol >= 0) safeGetLong(c, idCol).takeIf { it > 0L } ?: mediaStoreId else mediaStoreId
                val dateAddedRaw = if (dateAddedCol >= 0) safeGetLong(c, dateAddedCol) else 0L
                val dateTakenRaw = if (dateTakenCol >= 0) safeGetLong(c, dateTakenCol) else 0L
                val dateModifiedRaw = if (dateModifiedCol >= 0) safeGetLong(c, dateModifiedCol) else 0L
                val timestampMillis = normalizeMediaTimestampMillis(
                    dateAddedRaw = dateAddedRaw,
                    dateTakenRaw = dateTakenRaw,
                    dateModifiedRaw = dateModifiedRaw,
                    fallbackMillis = now
                )
                val sizeBytes = if (sizeCol >= 0) safeGetLong(c, sizeCol).coerceAtLeast(0L) else 0L
                val isFreshZeroByte = sizeCol >= 0 &&
                    sizeBytes == 0L &&
                    (now - timestampMillis) in -10_000L..ZERO_BYTE_PENDING_WINDOW_MILLIS

                if (isPendingFlag || isFreshZeroByte) {
                    diagnostics.record(
                        type = DetectionEventType.ITEM_NOT_READY,
                        detail = "Item id=$resolvedId not ready (pendingFlag=$isPendingFlag, zeroByte=$isFreshZeroByte, sizeBytes=$sizeBytes, wallMs=$now)",
                        correlationId = correlationId
                    )
                    return finish(SingleMediaItemResult.Pending(resolvedId), status = "PendingWrite", incomplete = true)
                }

                val resolvedUri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    resolvedId
                )
                diagnostics.record(
                    type = DetectionEventType.ITEM_URI_RESOLVED,
                    detail = "Resolved item URI id=$resolvedId (sizeBytes=$sizeBytes, pendingFlag=false, wallMs=$now)",
                    correlationId = correlationId
                )
                finish(
                    SingleMediaItemResult.Resolved(
                        DetectedScreenshot(
                            mediaStoreId = resolvedId,
                            contentUri = resolvedUri.toString(),
                            displayName = displayName.ifBlank { "Screenshot_$resolvedId.png" },
                            relativePath = relativePath.ifBlank { "Pictures/Screenshots/" },
                            sizeBytes = sizeBytes,
                            dateAddedMillis = timestampMillis
                        )
                    ),
                    status = "Resolved"
                )
            }
        } catch (t: Throwable) {
            diagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "Item URI cursor read error (id=$mediaStoreId, err=${t.javaClass.simpleName})",
                isError = true,
                correlationId = correlationId
            )
            finish(SingleMediaItemResult.QueryFailed(t.javaClass.simpleName), status = "QueryFailed(${t.javaClass.simpleName})")
        }
    }

    /**
     * Incremental collection-level discovery used when Android's ContentObserver emits a
     * collection-level URI without a specific MediaStore item ID.
     *
     * Filters by watermark ([sinceMillis] minus [INCREMENTAL_TIMESTAMP_GRACE_MILLIS] for
     * DATE_ADDED second precision and clock skew, OR [_ID > sinceMediaStoreId]) without an
     * arbitrary small row cap so rapid bursts are never dropped. Falls back safely to
     * [scanScreenshots] only if no watermark exists yet.
     */
    open fun scanRecentScreenshots(
        customFolders: Set<String>,
        sinceMillis: Long,
        sinceMediaStoreId: Long,
        correlationId: String? = null
    ): MediaScanSummary {
        val access = checkMediaAccessLevel()
        if (access == MediaAccessLevel.DENIED) {
            return MediaScanSummary(
                matchingScreenshots = emptyList(),
                allExistingScreenshotIds = emptySet(),
                hasPendingRecords = false
            )
        }

        if (sinceMillis <= 0L && sinceMediaStoreId <= 0L) {
            return scanScreenshots(
                customFolders = customFolders,
                onlyAddedSinceMillis = null,
                correlationId = correlationId
            )
        }

        val cutoffSeconds = ((sinceMillis - INCREMENTAL_TIMESTAMP_GRACE_MILLIS).coerceAtLeast(0L)) / 1_000L
        val selection: String
        val selectionArgs: Array<String>
        when {
            sinceMillis > 0L && sinceMediaStoreId > 0L -> {
                selection = "${MediaStore.Images.Media.DATE_ADDED} >= ? OR ${MediaStore.Images.Media._ID} > ?"
                selectionArgs = arrayOf(cutoffSeconds.toString(), sinceMediaStoreId.toString())
            }
            sinceMillis > 0L -> {
                selection = "${MediaStore.Images.Media.DATE_ADDED} >= ?"
                selectionArgs = arrayOf(cutoffSeconds.toString())
            }
            else -> {
                selection = "${MediaStore.Images.Media._ID} > ?"
                selectionArgs = arrayOf(sinceMediaStoreId.toString())
            }
        }

        val projection = buildMediaProjection()
        val cursorResult = queryUriWithPendingVisibility(
            uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection = projection,
            includeSort = true,
            selection = selection,
            selectionArgs = selectionArgs
        )
        if (cursorResult.isFailure) {
            val err = cursorResult.exceptionOrNull()
            val errorClass = err?.javaClass?.simpleName ?: "UnknownError"
            diagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "Incremental MediaStore query failed ($errorClass, access=$access)",
                isError = true,
                correlationId = correlationId
            )
            return MediaScanSummary(
                matchingScreenshots = emptyList(),
                allExistingScreenshotIds = emptySet(),
                hasPendingRecords = false,
                queryFailed = true,
                errorMessage = errorClass
            )
        }

        val cursor = cursorResult.getOrNull() ?: return MediaScanSummary(
            matchingScreenshots = emptyList(),
            allExistingScreenshotIds = emptySet(),
            hasPendingRecords = false
        )

        return parseScreenshotCursor(
            cursor = cursor,
            customFolders = customFolders,
            onlyAddedSinceMillis = null,
            access = access,
            correlationId = correlationId
        )
    }

    /**
     * Queries MediaStore for screenshots while safely handling provider column differences,
     * incomplete (IS_PENDING / 0-byte) writes, trashed rows, and structured error diagnostics.
     */
    open fun scanScreenshots(
        customFolders: Set<String>,
        onlyAddedSinceMillis: Long? = null,
        correlationId: String? = null
    ): MediaScanSummary {
        val access = checkMediaAccessLevel()
        if (access == MediaAccessLevel.DENIED) {
            return MediaScanSummary(
                matchingScreenshots = emptyList(),
                allExistingScreenshotIds = emptySet(),
                hasPendingRecords = false
            )
        }

        val projection = buildMediaProjection()
        val cursorResult = queryUriWithPendingVisibility(
            uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection = projection,
            includeSort = true
        )
        if (cursorResult.isFailure) {
            val err = cursorResult.exceptionOrNull()
            val errorClass = err?.javaClass?.simpleName ?: "UnknownError"
            diagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "MediaStore screenshot query failed ($errorClass, access=$access)",
                isError = true,
                correlationId = correlationId
            )
            return MediaScanSummary(
                matchingScreenshots = emptyList(),
                allExistingScreenshotIds = emptySet(),
                hasPendingRecords = false,
                queryFailed = true,
                errorMessage = errorClass
            )
        }

        val cursor = cursorResult.getOrNull() ?: return MediaScanSummary(
            matchingScreenshots = emptyList(),
            allExistingScreenshotIds = emptySet(),
            hasPendingRecords = false
        )

        return parseScreenshotCursor(
            cursor = cursor,
            customFolders = customFolders,
            onlyAddedSinceMillis = onlyAddedSinceMillis,
            access = access,
            correlationId = correlationId
        )
    }

    private fun parseScreenshotCursor(
        cursor: Cursor,
        customFolders: Set<String>,
        onlyAddedSinceMillis: Long?,
        access: MediaAccessLevel,
        correlationId: String?
    ): MediaScanSummary {
        val matched = mutableListOf<DetectedScreenshot>()
        val existingIds = mutableSetOf<Long>()
        val pendingIds = mutableSetOf<Long>()
        var highestObservedImageId = 0L
        var pendingCount = 0
        val now = clockMillis()

        try {
            cursor.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Images.Media._ID)
                if (idCol < 0) {
                    diagnostics.record(
                        type = DetectionEventType.QUERY_FAILURE,
                        detail = "MediaStore cursor missing required _ID column",
                        isError = true,
                        correlationId = correlationId
                    )
                    return MediaScanSummary(
                        matchingScreenshots = emptyList(),
                        allExistingScreenshotIds = emptySet(),
                        hasPendingRecords = false,
                        queryFailed = true,
                        errorMessage = "Missing _ID column"
                    )
                }

                val nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val pathCol = c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                val sizeCol = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                val dateAddedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val dateTakenCol = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val dateModifiedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val pendingCol = c.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                val trashedCol = c.getColumnIndex(MediaStore.Images.Media.IS_TRASHED)

                while (c.moveToNext()) {
                    val isTrashed = trashedCol >= 0 && safeGetInt(c, trashedCol) == 1
                    if (isTrashed) continue

                    val id = safeGetLong(c, idCol)
                    if (id <= 0L) continue
                    if (id > highestObservedImageId) {
                        highestObservedImageId = id
                    }

                    val relativePath = if (pathCol >= 0) safeGetString(c, pathCol) else ""
                    val displayName = if (nameCol >= 0) safeGetString(c, nameCol) else ""
                    val isPendingFlag = pendingCol >= 0 && safeGetInt(c, pendingCol) == 1

                    if (!FolderMatcher.isScreenshot(relativePath, displayName, customFolders)) {
                        val isExcludedCamera = FolderMatcher.isExcludedCameraPath(relativePath) &&
                            customFolders.none { FolderMatcher.matchesCustomPath(relativePath, it) }
                        if (isPendingFlag && !isExcludedCamera) {
                            pendingCount++
                            pendingIds.add(id)
                            existingIds.add(id)
                            diagnostics.record(
                                type = DetectionEventType.PENDING_RECORD_ENCOUNTERED,
                                detail = "Pending staging record id=$id awaiting final path/metadata",
                                correlationId = correlationId
                            )
                        }
                        continue
                    }

                    val dateAddedRaw = if (dateAddedCol >= 0) safeGetLong(c, dateAddedCol) else 0L
                    val dateTakenRaw = if (dateTakenCol >= 0) safeGetLong(c, dateTakenCol) else 0L
                    val dateModifiedRaw = if (dateModifiedCol >= 0) safeGetLong(c, dateModifiedCol) else 0L
                    val timestampMillis = normalizeMediaTimestampMillis(
                        dateAddedRaw = dateAddedRaw,
                        dateTakenRaw = dateTakenRaw,
                        dateModifiedRaw = dateModifiedRaw,
                        fallbackMillis = now
                    )

                    val sizeBytes = if (sizeCol >= 0) safeGetLong(c, sizeCol).coerceAtLeast(0L) else 0L
                    val isFreshZeroByte = sizeCol >= 0 &&
                        sizeBytes == 0L &&
                        (now - timestampMillis) in -10_000L..ZERO_BYTE_PENDING_WINDOW_MILLIS

                    if (isPendingFlag || isFreshZeroByte) {
                        pendingCount++
                        pendingIds.add(id)
                        // Keep pending IDs in existingIds so external-deletion reconciliation never drops them
                        existingIds.add(id)
                        diagnostics.record(
                            type = DetectionEventType.PENDING_RECORD_ENCOUNTERED,
                            detail = "Pending screenshot record id=$id (pendingFlag=$isPendingFlag, zeroByte=$isFreshZeroByte, sizeBytes=$sizeBytes, wallMs=$now)",
                            correlationId = correlationId
                        )
                        continue
                    }

                    existingIds.add(id)

                    // Allow 2-second grace buffer for DATE_ADDED second-level truncation
                    if (onlyAddedSinceMillis != null && timestampMillis < (onlyAddedSinceMillis - 2_000L)) {
                        continue
                    }

                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    matched.add(
                        DetectedScreenshot(
                            mediaStoreId = id,
                            contentUri = uri.toString(),
                            displayName = displayName.ifBlank { "Screenshot_$id.png" },
                            relativePath = relativePath.ifBlank { "Pictures/Screenshots/" },
                            sizeBytes = sizeBytes,
                            dateAddedMillis = timestampMillis
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            diagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "MediaStore cursor read error (${t.javaClass.simpleName})",
                isError = true,
                correlationId = correlationId
            )
            return MediaScanSummary(
                matchingScreenshots = matched,
                allExistingScreenshotIds = existingIds,
                hasPendingRecords = pendingCount > 0,
                pendingRecordCount = pendingCount,
                pendingMediaIds = pendingIds,
                highestObservedImageId = highestObservedImageId,
                queryFailed = true,
                errorMessage = t.javaClass.simpleName
            )
        }

        if (matched.isNotEmpty()) {
            diagnostics.record(
                type = DetectionEventType.CANDIDATE_MATCHED,
                detail = "Matched ${matched.size} screenshot candidate(s) (pending=$pendingCount, access=$access)",
                correlationId = correlationId
            )
        }

        return MediaScanSummary(
            matchingScreenshots = matched,
            allExistingScreenshotIds = existingIds,
            hasPendingRecords = pendingCount > 0,
            pendingRecordCount = pendingCount,
            pendingMediaIds = pendingIds,
            highestObservedImageId = highestObservedImageId
        )
    }

    /**
     * Queries MediaStore for non-trashed, non-pending images inside a specific user-selected
     * folder path so SAF-selected folders can use native MediaStore IDs, deduplicate cleanly,
     * and support Android Trash / Permanent Delete consent sheets.
     */
    open fun scanFolderImages(
        sourceId: String,
        relativePathHint: String
    ): List<DetectedScreenshot> {
        if (checkMediaAccessLevel() == MediaAccessLevel.DENIED) {
            return emptyList()
        }
        val normHint = FolderMatcher.normalizePath(relativePathHint)
        if (normHint.isEmpty() || normHint == "internal storage") {
            return emptyList()
        }

        val projection = buildMediaProjection()
        val matched = mutableListOf<DetectedScreenshot>()
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        val now = clockMillis()

        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Images.Media._ID)
                if (idCol < 0) return emptyList()
                val nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val pathCol = c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                val sizeCol = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                val dateAddedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val dateTakenCol = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val dateModifiedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val pendingCol = c.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                val trashedCol = c.getColumnIndex(MediaStore.Images.Media.IS_TRASHED)

                while (c.moveToNext()) {
                    if (trashedCol >= 0 && safeGetInt(c, trashedCol) == 1) continue
                    if (pendingCol >= 0 && safeGetInt(c, pendingCol) == 1) continue

                    val relativePath = if (pathCol >= 0) safeGetString(c, pathCol) else ""
                    if (!SafFolderScanner.matchesRelativePath(relativePath, normHint)) continue

                    val id = safeGetLong(c, idCol)
                    if (id <= 0L) continue
                    val displayName = if (nameCol >= 0) safeGetString(c, nameCol) else ""
                    val dateAddedMillis = normalizeMediaTimestampMillis(
                        dateAddedRaw = if (dateAddedCol >= 0) safeGetLong(c, dateAddedCol) else 0L,
                        dateTakenRaw = if (dateTakenCol >= 0) safeGetLong(c, dateTakenCol) else 0L,
                        dateModifiedRaw = if (dateModifiedCol >= 0) safeGetLong(c, dateModifiedCol) else 0L,
                        fallbackMillis = now
                    )
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    matched.add(
                        DetectedScreenshot(
                            mediaStoreId = id,
                            contentUri = uri.toString(),
                            displayName = displayName.ifBlank { "Image_$id.jpg" },
                            relativePath = relativePath.ifBlank { "$relativePathHint/" },
                            sizeBytes = if (sizeCol >= 0) safeGetLong(c, sizeCol).coerceAtLeast(0L) else 0L,
                            dateAddedMillis = dateAddedMillis,
                            sourceId = sourceId
                        )
                    )
                }
            }
        }.onFailure { err ->
            diagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "Folder MediaStore query failed (${err.javaClass.simpleName})",
                isError = true
            )
        }
        return matched
    }

    /**
     * Zero-permission fallback import via Android Photo Picker URI.
     */
    fun resolvePickedUri(uri: Uri): DetectedScreenshot {
        var displayName = "Imported_Screenshot.png"
        var sizeBytes = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        displayName = cursor.getString(nameIdx).orEmpty().ifBlank { displayName }
                    }
                    if (sizeIdx >= 0) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        val mediaId = runCatching { ContentUris.parseId(uri) }
            .getOrElse { -(uri.toString().hashCode().toLong().let { if (it == 0L) 1L else kotlin.math.abs(it) }) }

        return DetectedScreenshot(
            mediaStoreId = mediaId,
            contentUri = uri.toString(),
            displayName = displayName,
            relativePath = "Imported via Photo Picker",
            sizeBytes = sizeBytes,
            dateAddedMillis = clockMillis()
        )
    }

    private fun buildMediaProjection(): Array<String> = buildList {
        add(MediaStore.Images.Media._ID)
        add(MediaStore.Images.Media.DISPLAY_NAME)
        add(MediaStore.Images.Media.SIZE)
        add(MediaStore.Images.Media.DATE_ADDED)
        add(MediaStore.Images.Media.DATE_TAKEN)
        add(MediaStore.Images.Media.DATE_MODIFIED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.Images.Media.RELATIVE_PATH)
            add(MediaStore.Images.Media.IS_PENDING)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(MediaStore.Images.Media.IS_TRASHED)
        }
    }.toTypedArray()

    private fun queryUriWithPendingVisibility(
        uri: Uri,
        projection: Array<String>,
        includeSort: Boolean,
        selection: String? = null,
        selectionArgs: Array<String>? = null
    ): Result<Cursor?> {
        // On Android 11+ (API 30+), explicitly include IS_PENDING records in the query so ShotBin
        // can detect in-flight screenshot writes and trigger bounded progressive backoff retries.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                if (selection != null) {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    if (selectionArgs != null) {
                        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                    }
                }
                if (includeSort) {
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media._ID)
                    )
                    putInt(
                        ContentResolver.QUERY_ARG_SORT_DIRECTION,
                        ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                    )
                }
            }
            val bundleResult = runCatching {
                context.contentResolver.query(
                    uri,
                    projection,
                    queryArgs,
                    null
                )
            }
            if (bundleResult.isSuccess) {
                return bundleResult
            }
            // Fallback to standard query signature if a custom provider rejects queryArgs Bundle
        }

        return runCatching {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs,
                if (includeSort) "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC" else null
            )
        }
    }

    private fun safeGetString(cursor: Cursor, col: Int): String =
        runCatching { if (cursor.isNull(col)) "" else cursor.getString(col).orEmpty() }.getOrDefault("")

    private fun safeGetInt(cursor: Cursor, col: Int): Int =
        runCatching { if (cursor.isNull(col)) 0 else cursor.getInt(col) }.getOrDefault(0)

    private fun safeGetLong(cursor: Cursor, col: Int): Long =
        runCatching { if (cursor.isNull(col)) 0L else cursor.getLong(col) }.getOrDefault(0L)
}

/**
 * Low-latency, event-driven MediaStore observer active while the process is alive.
 *
 * Fast-path & reliability guarantees:
 * - Item-specific URIs (`content://media/external/images/media/<id>`) bypass debounce completely
 *   (0ms delay) and immediately launch an independent per-ID background query so live screenshots
 *   deliver popups as quickly as Android exposes them in MediaStore.
 * - Duplicate notifications for an already-processing item ID coalesce without spawning duplicate
 *   queries, and immediately wake an in-progress backoff wait (catching `IS_PENDING=0` updates
 *   within milliseconds instead of waiting out a backoff timer).
 * - Independent item IDs process concurrently without waiting for one another's retries or
 *   blocking behind unrelated full-library reconciliation.
 * - Collection-level URIs (no item ID) use short bounded coalescing ([DEFAULT_COLLECTION_COALESCE_MILLIS])
 *   and route to the lightweight incremental collection fallback without dropping unresolved IDs.
 * - Incomplete (`IS_PENDING`, 0-byte, `NotFoundYet`) or transient `QueryFailed` items retry with
 *   bounded progressive backoff capped at [maxRetryDurationMillis], checking [mediaAccessCheck]
 *   before every retry and stopping immediately upon resolution, non-match, or permission revocation.
 */
class ScreenshotContentObserver(
    private val context: Context?,
    private val scope: CoroutineScope,
    private val diagnostics: DetectionDiagnostics = DetectionDiagnostics(),
    private val debounceDelayMillis: Long = DEFAULT_COLLECTION_COALESCE_MILLIS,
    private val pendingBackoffMillis: List<Long> = DEFAULT_ITEM_RETRY_BACKOFF_MILLIS,
    private val unresolvedUriRetryMillis: List<Long> = DEFAULT_UNRESOLVED_URI_RETRY_MILLIS,
    private val maxRetryDurationMillis: Long = DEFAULT_MAX_RETRY_DURATION_MILLIS,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val mediaAccessCheck: () -> Boolean = { true },
    private val onItemMediaChanged: (suspend (CaptureEventContext) -> ObserverScanOutcome)? = null,
    private val onCollectionMediaChanged: (suspend (CaptureEventContext) -> ObserverScanOutcome)? = null,
    private val onMediaChangedWithContext: (suspend (CaptureEventContext) -> ObserverScanOutcome)? = null
) {
    companion object {
        const val DEFAULT_COLLECTION_COALESCE_MILLIS = 120L
        /** Retained alias for backwards compatibility with existing references. */
        const val DEFAULT_DEBOUNCE_MILLIS = DEFAULT_COLLECTION_COALESCE_MILLIS
        val DEFAULT_ITEM_RETRY_BACKOFF_MILLIS = listOf(100L, 200L, 400L, 800L, 1_500L, 2_500L)
        val DEFAULT_PENDING_BACKOFF_MILLIS = DEFAULT_ITEM_RETRY_BACKOFF_MILLIS
        val DEFAULT_UNRESOLVED_URI_RETRY_MILLIS = listOf(100L, 200L, 400L, 800L, 1_500L)
        const val DEFAULT_MAX_RETRY_DURATION_MILLIS = 16_000L
        private const val RECENTLY_RESOLVED_DEDUP_MILLIS = 1_000L
        private const val MAX_IMMEDIATE_WAKE_RETRIES_PER_ITEM = 8
    }

    private class ActiveItemTracker(
        val mediaStoreId: Long,
        val correlationId: String,
        val firstEventTimeMillis: Long,
        var latestEventTimeMillis: Long,
        var volumeName: String? = null,
        var version: Long = 1L,
        var pendingSignal: Boolean = false,
        var wakeSignal: CompletableDeferred<Unit>? = null,
        var job: Job? = null
    )

    private val stateLock = Any()
    private var correlationCounter: Long = 0L

    // Per-ID fast-path state (independent from collection worker)
    private val activeItemTrackers = linkedMapOf<Long, ActiveItemTracker>()
    private val recentlyResolvedAtMillis = linkedMapOf<Long, Long>()

    // Collection-level fallback worker state
    private var collectionWorkerJob: Job? = null
    private var collectionWakeSignal: CompletableDeferred<Unit>? = null
    private var collectionPendingSignal: Boolean = false
    private var collectionEventVersion: Long = 0L
    private var collectionCorrelationId: String? = null
    private var collectionFirstEventMillis: Long = 0L
    private var collectionLatestEventMillis: Long = 0L
    private val collectionPendingIds = linkedSetOf<Long>()

    private val observerManager = MediaStoreObserverManager(
        context = context,
        diagnostics = diagnostics,
        onSignal = { volumeName, uri -> onMediaStoreChanged(uri, volumeName) }
    )

    fun isRegistered(): Boolean = observerManager.isRegistered()

    fun start() {
        observerManager.start()
    }

    fun stop() {
        synchronized(stateLock) {
            for (tracker in activeItemTrackers.values) {
                tracker.wakeSignal?.cancel()
                tracker.job?.cancel()
            }
            activeItemTrackers.clear()
            recentlyResolvedAtMillis.clear()

            collectionWakeSignal?.cancel()
            collectionWakeSignal = null
            collectionWorkerJob?.cancel()
            collectionWorkerJob = null
            resetCollectionCycleLocked()
        }
        observerManager.stop()
    }

    /**
     * Entry point invoked by Android's [ContentObserver] (and directly callable in tests).
     *
     * - Item-specific URIs launch immediately (0ms debounce) on their own per-ID coroutine.
     * - Duplicate events for an active item coalesce without duplicate scans and wake pending retries.
     * - Collection-level URIs coalesce briefly and run on the separate incremental fallback worker.
     */
    fun onMediaStoreChanged(uri: Uri? = null, volumeName: String? = null) {
        val parsedId = uri?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }
            ?.takeIf { it > 0L }
        val now = clockMillis()

        if (parsedId != null) {
            handleItemSpecificNotification(parsedId, now, volumeName)
        } else {
            handleCollectionNotification(now, volumeName)
        }
    }

    internal fun onItemChangedForTest(mediaStoreId: Long, volumeName: String? = null) {
        handleItemSpecificNotification(mediaStoreId, clockMillis(), volumeName)
    }

    private fun handleItemSpecificNotification(mediaStoreId: Long, now: Long, volumeName: String? = null) {
        val correlationId: String
        val coalesced: Boolean
        val skippedRecentlyResolved: Boolean
        val activeCount: Int

        synchronized(stateLock) {
            pruneRecentlyResolvedLocked(now)
            val existing = activeItemTrackers[mediaStoreId]
            if (existing != null) {
                existing.version++
                existing.latestEventTimeMillis = now
                if (!volumeName.isNullOrBlank()) existing.volumeName = volumeName
                existing.pendingSignal = true
                existing.wakeSignal?.complete(Unit)
                correlationId = existing.correlationId
                coalesced = true
                skippedRecentlyResolved = false
            } else {
                val resolvedAt = recentlyResolvedAtMillis[mediaStoreId]
                if (resolvedAt != null && (now - resolvedAt) in 0L..RECENTLY_RESOLVED_DEDUP_MILLIS) {
                    correlationCounter++
                    correlationId = "cap-$correlationCounter"
                    coalesced = true
                    skippedRecentlyResolved = true
                } else {
                    correlationCounter++
                    val corrId = "cap-$correlationCounter"
                    val tracker = ActiveItemTracker(
                        mediaStoreId = mediaStoreId,
                        correlationId = corrId,
                        firstEventTimeMillis = now,
                        latestEventTimeMillis = now,
                        volumeName = volumeName
                    )
                    activeItemTrackers[mediaStoreId] = tracker
                    tracker.job = scope.launch {
                        runItemFastPathLoop(tracker)
                    }
                    correlationId = corrId
                    coalesced = false
                    skippedRecentlyResolved = false
                }
            }
            activeCount = activeItemTrackers.size
        }

        diagnostics.record(
            type = DetectionEventType.OBSERVER_EVENT_RECEIVED,
            detail = "MediaStore item event (id=$mediaStoreId, volume=${volumeName ?: "external"}, fastPath=true, coalesced=$coalesced, skippedRecent=$skippedRecentlyResolved, activeItems=$activeCount, wallMs=$now)",
            correlationId = correlationId
        )
        if (!coalesced) {
            diagnostics.record(
                type = DetectionEventType.ITEM_URI_PARSED,
                detail = "Parsed item URI id=$mediaStoreId",
                correlationId = correlationId
            )
            diagnostics.record(
                type = DetectionEventType.CAPTURE_EVENT_CORRELATED,
                detail = "Correlated item capture (id=$mediaStoreId, path=item_fast_path)",
                correlationId = correlationId
            )
        }
    }

    private fun handleCollectionNotification(now: Long, volumeName: String? = null) {
        val correlationId: String
        synchronized(stateLock) {
            collectionEventVersion++
            if (collectionCorrelationId == null) {
                correlationCounter++
                collectionCorrelationId = "cap-$correlationCounter"
                collectionFirstEventMillis = now
            }
            collectionLatestEventMillis = now
            correlationId = collectionCorrelationId!!
            collectionPendingSignal = true
            collectionWakeSignal?.complete(Unit)

            if (collectionWorkerJob?.isActive != true) {
                collectionWorkerJob = scope.launch {
                    runCollectionFallbackLoop()
                }
            }
        }

        diagnostics.record(
            type = DetectionEventType.OBSERVER_EVENT_RECEIVED,
            detail = "MediaStore collection event (volume=${volumeName ?: "external"}, itemSpecific=false, path=collection_fallback, wallMs=$now)",
            correlationId = correlationId
        )
        diagnostics.record(
            type = DetectionEventType.CAPTURE_EVENT_CORRELATED,
            detail = "Correlated collection event (path=collection_fallback)",
            correlationId = correlationId
        )
    }

    private suspend fun runItemFastPathLoop(tracker: ActiveItemTracker) {
        val handler = onItemMediaChanged ?: onMediaChangedWithContext
        if (handler == null) {
            synchronized(stateLock) { activeItemTrackers.remove(tracker.mediaStoreId) }
            return
        }

        var attemptNumber = 0
        var elapsedRetryMillis = 0L
        var retryIndex = 0
        var immediateWakeRetriesUsed = 0

        try {
            while (scope.isActive) {
                if (!mediaAccessCheck()) {
                    diagnostics.record(
                        type = DetectionEventType.PERMISSION_CHANGED,
                        detail = "Media access unavailable — stopping item retry id=${tracker.mediaStoreId}",
                        isError = true,
                        correlationId = tracker.correlationId
                    )
                    return
                }

                val versionBefore: Long
                val latestTime: Long
                synchronized(stateLock) {
                    versionBefore = tracker.version
                    latestTime = tracker.latestEventTimeMillis
                    tracker.pendingSignal = false
                }

                attemptNumber++
                val ctx = CaptureEventContext(
                    correlationId = tracker.correlationId,
                    firstEventTimeMillis = tracker.firstEventTimeMillis,
                    latestEventTimeMillis = latestTime,
                    targetMediaStoreIds = setOf(tracker.mediaStoreId),
                    hasCollectionEvent = false,
                    attemptNumber = attemptNumber,
                    isRetry = attemptNumber > 1,
                    volumeName = tracker.volumeName
                )

                val outcome = handler(ctx)
                if (!outcome.mediaAccessAvailable) {
                    return
                }

                val id = tracker.mediaStoreId
                val callerReportedNoIdSets = outcome.resolvedMediaIds.isEmpty() &&
                    outcome.pendingMediaIds.isEmpty() &&
                    outcome.nonMatchingMediaIds.isEmpty()

                val isResolved = !outcome.queryFailed && (
                    id in outcome.resolvedMediaIds ||
                        (callerReportedNoIdSets && !outcome.hasPendingRecords && outcome.newMatchesCount > 0)
                    )
                val isNonMatching = !outcome.queryFailed && id in outcome.nonMatchingMediaIds

                if (isResolved || isNonMatching) {
                    if (isResolved) {
                        synchronized(stateLock) {
                            recentlyResolvedAtMillis[id] = clockMillis()
                        }
                        if (ctx.isRetry) {
                            diagnostics.record(
                                type = DetectionEventType.CAPTURE_BECAME_VISIBLE,
                                detail = "Delayed item became visible on attempt=$attemptNumber (id=$id)",
                                correlationId = tracker.correlationId
                            )
                        }
                    }
                    return
                }

                val isPendingOrFailed = outcome.hasPendingRecords ||
                    id in outcome.pendingMediaIds ||
                    outcome.queryFailed
                val activeSchedule = if (isPendingOrFailed) pendingBackoffMillis else unresolvedUriRetryMillis

                if (retryIndex >= activeSchedule.size || elapsedRetryMillis >= maxRetryDurationMillis) {
                    val hasPendingWake = synchronized(stateLock) { tracker.pendingSignal }
                    if (hasPendingWake && immediateWakeRetriesUsed < MAX_IMMEDIATE_WAKE_RETRIES_PER_ITEM) {
                        immediateWakeRetriesUsed++
                        diagnostics.record(
                            type = DetectionEventType.CAPTURE_RETRY_WOKEN,
                            detail = "Woke pending item id=$id before termination on new signal",
                            correlationId = tracker.correlationId
                        )
                        continue
                    }
                    diagnostics.record(
                        type = DetectionEventType.RETRY_LIMIT_REACHED,
                        detail = "Item retry limit reached (id=$id, attempts=$attemptNumber, elapsedMs=$elapsedRetryMillis)",
                        isError = true,
                        correlationId = tracker.correlationId
                    )
                    return
                }
                val waitMs = activeSchedule[retryIndex]
                if (elapsedRetryMillis + waitMs > maxRetryDurationMillis) {
                    diagnostics.record(
                        type = DetectionEventType.RETRY_LIMIT_REACHED,
                        detail = "Item retry max duration reached (id=$id, attempts=$attemptNumber, elapsedMs=$elapsedRetryMillis)",
                        isError = true,
                        correlationId = tracker.correlationId
                    )
                    return
                }

                // If another notification for the same ID arrived mid-query (e.g. IS_PENDING flipped to 0),
                // re-query immediately up to MAX_IMMEDIATE_WAKE_RETRIES_PER_ITEM times before sleeping.
                val signalArrivedMidQuery = synchronized(stateLock) {
                    tracker.pendingSignal || tracker.version != versionBefore
                }
                if (signalArrivedMidQuery && immediateWakeRetriesUsed < MAX_IMMEDIATE_WAKE_RETRIES_PER_ITEM) {
                    immediateWakeRetriesUsed++
                    diagnostics.record(
                        type = DetectionEventType.CAPTURE_RETRY_WOKEN,
                        detail = "Immediate retry woken mid-query (id=$id, wakeCount=$immediateWakeRetriesUsed)",
                        correlationId = tracker.correlationId
                    )
                    continue
                }

                diagnostics.record(
                    type = DetectionEventType.CAPTURE_RETRY_SCHEDULED,
                    detail = "Item retry #${retryIndex + 1} scheduled in ${waitMs}ms (id=$id, attempt=$attemptNumber, totalWaitMs=$elapsedRetryMillis, pending=${outcome.hasPendingRecords || id in outcome.pendingMediaIds}, queryFailed=${outcome.queryFailed}, wallMs=${clockMillis()})",
                    correlationId = tracker.correlationId
                )

                val signal = CompletableDeferred<Unit>()
                val alreadyBumped = synchronized(stateLock) {
                    if ((tracker.pendingSignal || tracker.version != versionBefore) &&
                        immediateWakeRetriesUsed < MAX_IMMEDIATE_WAKE_RETRIES_PER_ITEM
                    ) {
                        true
                    } else {
                        tracker.wakeSignal = signal
                        false
                    }
                }
                if (alreadyBumped) {
                    immediateWakeRetriesUsed++
                    diagnostics.record(
                        type = DetectionEventType.CAPTURE_RETRY_WOKEN,
                        detail = "Immediate retry woken pre-await (id=$id, wakeCount=$immediateWakeRetriesUsed)",
                        correlationId = tracker.correlationId
                    )
                    continue
                }

                val wokeEarly = withTimeoutOrNull(waitMs) {
                    signal.await()
                } != null

                synchronized(stateLock) {
                    if (tracker.wakeSignal === signal) {
                        tracker.wakeSignal = null
                    }
                }

                if (wokeEarly && immediateWakeRetriesUsed < MAX_IMMEDIATE_WAKE_RETRIES_PER_ITEM) {
                    immediateWakeRetriesUsed++
                    diagnostics.record(
                        type = DetectionEventType.CAPTURE_RETRY_WOKEN,
                        detail = "Item retry woken early by MediaStore signal (id=$id, wakeCount=$immediateWakeRetriesUsed)",
                        correlationId = tracker.correlationId
                    )
                    // Do not burn the backoff index when woken immediately by an update event
                } else {
                    elapsedRetryMillis += waitMs
                    retryIndex++
                }
            }
        } finally {
            synchronized(stateLock) {
                if (activeItemTrackers[tracker.mediaStoreId] === tracker) {
                    activeItemTrackers.remove(tracker.mediaStoreId)
                }
            }
        }
    }

    private suspend fun runCollectionFallbackLoop() {
        val handler = onCollectionMediaChanged ?: onMediaChangedWithContext
        if (handler == null) {
            synchronized(stateLock) {
                resetCollectionCycleLocked()
                collectionWorkerJob = null
            }
            return
        }

        var cycleElapsedRetryMillis = 0L
        var attemptNumber = 0

        while (scope.isActive) {
            // Short bounded coalescing for collection-only events (never delays item-specific fast path)
            var targetVersion: Long
            while (true) {
                val snapshot = synchronized(stateLock) { collectionEventVersion }
                if (debounceDelayMillis > 0L) {
                    delay(debounceDelayMillis)
                }
                val after = synchronized(stateLock) { collectionEventVersion }
                if (after == snapshot) {
                    targetVersion = after
                    break
                }
            }

            if (!mediaAccessCheck()) {
                synchronized(stateLock) {
                    resetCollectionCycleLocked()
                    if (collectionEventVersion == targetVersion) {
                        collectionWorkerJob = null
                        return
                    }
                }
                continue
            }

            attemptNumber++
            val primaryContext = buildCollectionContextSnapshot(attemptNumber = attemptNumber, isRetry = attemptNumber > 1)
            var outcome = handler(primaryContext)
            if (!outcome.mediaAccessAvailable) {
                synchronized(stateLock) {
                    resetCollectionCycleLocked()
                    if (collectionEventVersion == targetVersion) {
                        collectionWorkerJob = null
                        return
                    }
                }
                continue
            }

            updateCollectionPendingIds(primaryContext, outcome)

            if (primaryContext.isRetry && outcome.newMatchesCount > 0) {
                diagnostics.record(
                    type = DetectionEventType.CAPTURE_BECAME_VISIBLE,
                    detail = "Delayed collection capture became visible on attempt=${primaryContext.attemptNumber} (newMatches=${outcome.newMatchesCount})",
                    correlationId = primaryContext.correlationId
                )
            }

            val shouldRetry = outcome.hasPendingRecords ||
                outcome.queryFailed ||
                synchronized(stateLock) { collectionPendingIds.isNotEmpty() }

            if (shouldRetry && !hasNewerCollectionEvent(targetVersion)) {
                var retryIndex = 0
                while (retryIndex < pendingBackoffMillis.size && cycleElapsedRetryMillis < maxRetryDurationMillis) {
                    val waitMs = pendingBackoffMillis[retryIndex]
                    if (cycleElapsedRetryMillis + waitMs > maxRetryDurationMillis) break

                    diagnostics.record(
                        type = DetectionEventType.CAPTURE_RETRY_SCHEDULED,
                        detail = "Collection retry #${retryIndex + 1} scheduled in ${waitMs}ms (pending=${outcome.hasPendingRecords}, queryFailed=${outcome.queryFailed})",
                        correlationId = primaryContext.correlationId
                    )

                    val wake = CompletableDeferred<Unit>()
                    val alreadySignaled = synchronized(stateLock) {
                        if (collectionPendingSignal) {
                            collectionPendingSignal = false
                            true
                        } else {
                            collectionWakeSignal = wake
                            false
                        }
                    }
                    val wokeEarly = if (alreadySignaled) {
                        true
                    } else {
                        withTimeoutOrNull(waitMs) {
                            wake.await()
                        } != null
                    }
                    synchronized(stateLock) {
                        if (collectionWakeSignal === wake) {
                            collectionWakeSignal = null
                        }
                        collectionPendingSignal = false
                    }
                    if (wokeEarly) {
                        diagnostics.record(
                            type = DetectionEventType.CAPTURE_RETRY_WOKEN,
                            detail = "Collection retry woken early by MediaStore signal",
                            correlationId = primaryContext.correlationId
                        )
                    } else {
                        cycleElapsedRetryMillis += waitMs
                        retryIndex++
                    }

                    if (hasNewerCollectionEvent(targetVersion) && !wokeEarly) break

                    if (!mediaAccessCheck()) {
                        synchronized(stateLock) { resetCollectionCycleLocked() }
                        break
                    }

                    attemptNumber++
                    val retryContext = buildCollectionContextSnapshot(attemptNumber = attemptNumber, isRetry = true)
                    outcome = handler(retryContext)
                    if (!outcome.mediaAccessAvailable) {
                        synchronized(stateLock) { resetCollectionCycleLocked() }
                        break
                    }

                    updateCollectionPendingIds(retryContext, outcome)

                    if (outcome.newMatchesCount > 0) {
                        diagnostics.record(
                            type = DetectionEventType.CAPTURE_BECAME_VISIBLE,
                            detail = "Collection capture became visible on retry attempt=${retryContext.attemptNumber} (newMatches=${outcome.newMatchesCount})",
                            correlationId = retryContext.correlationId
                        )
                    }

                    val stillPending = outcome.hasPendingRecords ||
                        outcome.queryFailed ||
                        synchronized(stateLock) { collectionPendingIds.isNotEmpty() }
                    if (!stillPending) {
                        break
                    }
                }
            }

            val shouldStop = synchronized(stateLock) {
                if (collectionEventVersion == targetVersion) {
                    resetCollectionCycleLocked()
                    collectionWorkerJob = null
                    true
                } else {
                    false
                }
            }
            if (shouldStop) break
        }
    }

    private fun buildCollectionContextSnapshot(attemptNumber: Int, isRetry: Boolean): CaptureEventContext =
        synchronized(stateLock) {
            val now = clockMillis()
            val corrId = collectionCorrelationId ?: run {
                correlationCounter++
                "cap-$correlationCounter".also { collectionCorrelationId = it }
            }
            val firstTime = if (collectionFirstEventMillis > 0L) collectionFirstEventMillis else now
            val latestTime = if (collectionLatestEventMillis > 0L) collectionLatestEventMillis else firstTime
            CaptureEventContext(
                correlationId = corrId,
                firstEventTimeMillis = firstTime,
                latestEventTimeMillis = latestTime,
                targetMediaStoreIds = collectionPendingIds.toSet(),
                hasCollectionEvent = true,
                attemptNumber = attemptNumber,
                isRetry = isRetry
            )
        }

    private fun updateCollectionPendingIds(
        context: CaptureEventContext,
        outcome: ObserverScanOutcome
    ) {
        synchronized(stateLock) {
            if (outcome.queryFailed) return
            collectionPendingIds.removeAll(outcome.resolvedMediaIds)
            collectionPendingIds.removeAll(outcome.nonMatchingMediaIds)
            collectionPendingIds.addAll(outcome.pendingMediaIds)

            val callerReportedNoIdSets = outcome.resolvedMediaIds.isEmpty() &&
                outcome.pendingMediaIds.isEmpty() &&
                outcome.nonMatchingMediaIds.isEmpty()
            if (callerReportedNoIdSets && !outcome.hasPendingRecords && outcome.newMatchesCount > 0) {
                collectionPendingIds.removeAll(context.targetMediaStoreIds)
            }
        }
    }

    private fun pruneRecentlyResolvedLocked(now: Long) {
        if (recentlyResolvedAtMillis.isEmpty()) return
        val iter = recentlyResolvedAtMillis.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now - entry.value > RECENTLY_RESOLVED_DEDUP_MILLIS || now < entry.value) {
                iter.remove()
            }
        }
    }

    private fun resetCollectionCycleLocked() {
        collectionCorrelationId = null
        collectionFirstEventMillis = 0L
        collectionLatestEventMillis = 0L
        collectionPendingIds.clear()
    }

    private fun hasNewerCollectionEvent(targetVersion: Long): Boolean =
        synchronized(stateLock) { collectionEventVersion != targetVersion }
}
