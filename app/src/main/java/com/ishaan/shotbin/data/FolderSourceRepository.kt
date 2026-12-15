package com.ishaan.shotbin.data

import android.net.Uri
import androidx.core.net.toUri
import com.ishaan.shotbin.data.local.FolderSourceDao
import com.ishaan.shotbin.data.local.FolderSourceEntity
import com.ishaan.shotbin.data.local.ScreenshotDao
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.platform.MediaStoreScanner
import com.ishaan.shotbin.platform.SafFolderScanner
import kotlinx.coroutines.flow.Flow

data class FolderRegistrationResult(
    val source: FolderSourceEntity,
    val newlyTrackedCount: Int,
    val totalDiscoveredCount: Int,
    val hasAccess: Boolean
)

data class FolderScanBatchResult(
    val discoveredMediaStoreIds: Set<Long>,
    val newlyTrackedCount: Int
)

/**
 * Coordinates persisted SAF folder sources, permission health checks, deduplicated media
 * discovery across SAF + MediaStore, and safe source removal (never deleting physical files
 * or already-managed media records).
 */
open class FolderSourceRepository(
    private val folderSourceDao: FolderSourceDao,
    private val screenshotDao: ScreenshotDao,
    private val safFolderScanner: SafFolderScanner,
    private val mediaStoreScanner: MediaStoreScanner,
    private val lifecycleEngine: ScreenshotLifecycleEngine
) {

    fun observeSources(): Flow<List<FolderSourceEntity>> = folderSourceDao.observeAll()

    suspend fun getAllSources(): List<FolderSourceEntity> = folderSourceDao.getAll()

    suspend fun registerOrReconnectFolder(treeUri: Uri): FolderRegistrationResult {
        val now = System.currentTimeMillis()
        val metadata = safFolderScanner.parseTreeUriMetadata(treeUri)
        val hasAccess = safFolderScanner.takePersistablePermission(treeUri)

        val existing = folderSourceDao.getById(metadata.sourceId)
            ?: folderSourceDao.getByTreeUri(treeUri.toString())

        val entity = FolderSourceEntity(
            sourceId = existing?.sourceId ?: metadata.sourceId,
            treeUri = treeUri.toString(),
            displayName = metadata.displayName,
            relativePathHint = metadata.relativePathHint,
            addedAtMillis = existing?.addedAtMillis ?: now,
            lastScannedAtMillis = now,
            hasAccess = hasAccess
        )
        folderSourceDao.upsert(entity)

        val scanOutcome = scanSingleSource(entity)
        val updatedSource = entity.copy(
            hasAccess = scanOutcome.hasAccess,
            lastScannedAtMillis = System.currentTimeMillis()
        )
        return FolderRegistrationResult(
            source = updatedSource,
            newlyTrackedCount = scanOutcome.newlyTrackedCount,
            totalDiscoveredCount = scanOutcome.totalDiscoveredCount,
            hasAccess = scanOutcome.hasAccess
        )
    }

    /**
     * Removes a folder source from future monitoring and releases its persistable URI grant.
     * Invariant: Never deletes already-managed media records or physical files on disk.
     */
    suspend fun removeFolderSource(sourceId: String) {
        val existing = folderSourceDao.getById(sourceId) ?: return
        runCatching { existing.treeUri.toUri() }.getOrNull()?.let { uri ->
            safFolderScanner.releasePersistablePermission(uri)
        }
        folderSourceDao.deleteById(sourceId)
    }

    open suspend fun scanAllSources(): FolderScanBatchResult {
        val sources = folderSourceDao.getAll()
        val allDiscoveredIds = mutableSetOf<Long>()
        var totalNew = 0
        for (source in sources) {
            val outcome = scanSingleSource(source)
            allDiscoveredIds.addAll(outcome.discoveredMediaStoreIds)
            totalNew += outcome.newlyTrackedCount
        }
        return FolderScanBatchResult(
            discoveredMediaStoreIds = allDiscoveredIds,
            newlyTrackedCount = totalNew
        )
    }

    private data class SingleSourceScanOutcome(
        val hasAccess: Boolean,
        val newlyTrackedCount: Int,
        val totalDiscoveredCount: Int,
        val discoveredMediaStoreIds: Set<Long>
    )

    private suspend fun scanSingleSource(source: FolderSourceEntity): SingleSourceScanOutcome {
        val mediaStoreMatches = mediaStoreScanner.scanFolderImages(
            sourceId = source.sourceId,
            relativePathHint = source.relativePathHint
        )
        val safScan = safFolderScanner.scanFolder(source)
        val effectiveAccess = safScan.hasAccess ||
            (mediaStoreMatches.isNotEmpty() && runCatching {
                safFolderScanner.hasPersistedReadAccess(source.treeUri.toUri())
            }.getOrDefault(false))

        folderSourceDao.updateScanStatus(
            sourceId = source.sourceId,
            scannedAt = System.currentTimeMillis(),
            hasAccess = effectiveAccess
        )

        // Deduplicate SAF documents against MediaStore hits by (lowercase filename + size)
        val merged = mergeWithoutDuplicates(mediaStoreMatches, safScan.discoveredImages)
        val discoveredIds = mutableSetOf<Long>()
        var newlyTracked = 0

        for (candidate in merged) {
            if (candidate.mediaStoreId > 0L) {
                discoveredIds.add(candidate.mediaStoreId)
            }
            val existingById = screenshotDao.getById(candidate.mediaStoreId)
            if (existingById != null) {
                // If an existing screenshot was originally discovered under default_screenshots,
                // keep it deduplicated without creating a duplicate row.
                continue
            }
            val existingByUri = screenshotDao.getByContentUri(candidate.contentUri)
            if (existingByUri != null) {
                continue
            }
            if (lifecycleEngine.onNewScreenshotDetected(candidate) is DetectionResult.NewlyTracked) {
                newlyTracked++
            }
        }

        return SingleSourceScanOutcome(
            hasAccess = effectiveAccess,
            newlyTrackedCount = newlyTracked,
            totalDiscoveredCount = merged.size,
            discoveredMediaStoreIds = discoveredIds
        )
    }

    companion object {
        internal fun mergeWithoutDuplicates(
            mediaStoreItems: List<DetectedScreenshot>,
            safItems: List<DetectedScreenshot>
        ): List<DetectedScreenshot> {
            val result = mutableListOf<DetectedScreenshot>()
            val seenSignature = mutableSetOf<String>()
            val seenUris = mutableSetOf<String>()

            for (item in mediaStoreItems) {
                result.add(item)
                seenUris.add(item.contentUri)
                seenSignature.add(fileSignature(item.displayName, item.sizeBytes))
            }
            for (safItem in safItems) {
                val sig = fileSignature(safItem.displayName, safItem.sizeBytes)
                if (safItem.contentUri in seenUris) continue
                if (safItem.sizeBytes > 0L && sig in seenSignature) continue
                result.add(safItem)
                seenUris.add(safItem.contentUri)
                seenSignature.add(sig)
            }
            return result
        }

        private fun fileSignature(displayName: String, sizeBytes: Long): String =
            "${displayName.trim().lowercase()}|$sizeBytes"
    }
}
