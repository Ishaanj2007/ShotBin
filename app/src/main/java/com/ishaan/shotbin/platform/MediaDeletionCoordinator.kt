package com.ishaan.shotbin.platform

import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.ishaan.shotbin.data.preferences.DeletionMode

sealed interface DeletionAttemptResult {
    data class DeletedDirectly(val confirmedMediaIds: List<Long>) : DeletionAttemptResult
    data class RequiresUserApproval(
        val pendingIntent: PendingIntent,
        val mediaIds: List<Long>,
        val mode: DeletionMode
    ) : DeletionAttemptResult
    data class Failed(val reason: String) : DeletionAttemptResult
}

/**
 * Coordinates Android 14+ compliant media removal:
 * - Uses MediaStore.createTrashRequest (30-day recovery) or MediaStore.createDeleteRequest
 *   (permanent) for MediaStore-indexed items.
 * - For SAF-only document URIs (not indexed in MediaStore), supports confirmed permanent deletion
 *   via DocumentsContract.deleteDocument only when explicitly requested.
 * - Never claims silent deletion is guaranteed on Android 14+.
 */
open class MediaDeletionCoordinator(private val context: Context) {

    open fun requestDeletion(
        mediaIds: List<Long>,
        uris: List<Uri>,
        mode: DeletionMode
    ): DeletionAttemptResult {
        if (uris.isEmpty() || mediaIds.size != uris.size) {
            return DeletionAttemptResult.Failed("No valid media URIs")
        }

        val pairs = mediaIds.zip(uris)
        val mediaStorePairs = pairs.filter { (_, uri) ->
            uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY
        }
        val safDocPairs = pairs.filter { (_, uri) ->
            uri.scheme == "content" &&
                uri.authority != MediaStore.AUTHORITY &&
                runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)
        }

        // If all targets are SAF-only document URIs (no MediaStore backing)
        if (mediaStorePairs.isEmpty()) {
            if (safDocPairs.isEmpty()) {
                return DeletionAttemptResult.Failed(
                    "This item was imported outside MediaStore and must be removed from your gallery."
                )
            }
            if (mode == DeletionMode.MOVE_TO_TRASH) {
                return DeletionAttemptResult.Failed(
                    "Folder items without MediaStore access cannot use Android Trash — use Delete permanently instead."
                )
            }
            val deletedIds = mutableListOf<Long>()
            for ((id, uri) in safDocPairs) {
                val removed = runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                }.getOrDefault(false)
                if (removed) {
                    deletedIds.add(id)
                }
            }
            return if (deletedIds.isNotEmpty()) {
                DeletionAttemptResult.DeletedDirectly(deletedIds)
            } else {
                DeletionAttemptResult.Failed(
                    "Folder write permission is unavailable — reconnect the folder or delete from Files."
                )
            }
        }

        val mediaStoreIds = mediaStorePairs.map { it.first }
        val mediaStoreUris = mediaStorePairs.map { it.second }

        // Attempt direct delete only when permanent mode is chosen for a single owned file;
        // otherwise use Android's official confirmation / Trash API so 30-day recovery is respected.
        if (mode == DeletionMode.PERMANENT_DELETE && mediaStoreUris.size == 1) {
            try {
                val rows = context.contentResolver.delete(mediaStoreUris.first(), null, null)
                if (rows > 0) {
                    return DeletionAttemptResult.DeletedDirectly(mediaStoreIds)
                }
            } catch (_: SecurityException) {
                // Expected on Android 14+ for screenshots created by SystemUI; fall through to IntentSender.
            } catch (e: Exception) {
                return DeletionAttemptResult.Failed(e.localizedMessage ?: "Unable to delete media item")
            }
        }

        return try {
            val pendingIntent = when (mode) {
                DeletionMode.MOVE_TO_TRASH ->
                    MediaStore.createTrashRequest(context.contentResolver, mediaStoreUris, true)
                DeletionMode.PERMANENT_DELETE ->
                    MediaStore.createDeleteRequest(context.contentResolver, mediaStoreUris)
            }
            DeletionAttemptResult.RequiresUserApproval(
                pendingIntent = pendingIntent,
                mediaIds = mediaStoreIds,
                mode = mode
            )
        } catch (e: Exception) {
            DeletionAttemptResult.Failed(
                e.localizedMessage ?: "Android could not create a removal confirmation request."
            )
        }
    }

    /**
     * Builds an Android system confirmation to restore items moved to Trash (undo recovery).
     */
    open fun createUntrashRequest(uris: List<Uri>): PendingIntent? {
        val mediaStoreUris = uris.filter { it.scheme == "content" && it.authority == MediaStore.AUTHORITY }
        if (mediaStoreUris.isEmpty()) return null
        return runCatching {
            MediaStore.createTrashRequest(context.contentResolver, mediaStoreUris, false)
        }.getOrNull()
    }
}
