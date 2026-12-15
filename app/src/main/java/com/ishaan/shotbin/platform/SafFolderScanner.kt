package com.ishaan.shotbin.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.provider.DocumentsContract
import com.ishaan.shotbin.data.local.FolderSourceEntity
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.FolderMatcher
import java.security.MessageDigest

data class FolderTreeMetadata(
    val sourceId: String,
    val displayName: String,
    val relativePathHint: String
)

data class SafFolderScanResult(
    val hasAccess: Boolean,
    val discoveredImages: List<DetectedScreenshot>
)

/**
 * Handles Android Storage Access Framework (SAF) folder permissions, metadata extraction,
 * and image discovery using DocumentsContract without requiring broad storage permissions.
 */
class SafFolderScanner(private val context: Context) {

    fun parseTreeUriMetadata(treeUri: Uri): FolderTreeMetadata {
        val rawTreeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
            .getOrElse { treeUri.lastPathSegment.orEmpty() }

        // Typical primary external storage tree ID format: "primary:Pictures/Receipts"
        val relativePathHint = when {
            rawTreeDocId.contains(':') -> {
                val afterColon = rawTreeDocId.substringAfter(':').trim('/')
                if (afterColon.isEmpty()) "Internal storage" else afterColon
            }
            else -> rawTreeDocId.trim('/')
        }

        val displayName = relativePathHint
            .substringAfterLast('/')
            .ifBlank { treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/').orEmpty() }
            .ifBlank { "Selected folder" }

        return FolderTreeMetadata(
            sourceId = stableSourceId(treeUri),
            displayName = displayName,
            relativePathHint = relativePathHint
        )
    }

    fun takePersistablePermission(treeUri: Uri): Boolean {
        val resolver = context.contentResolver
        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val readOnly = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val acquired = runCatching {
            resolver.takePersistableUriPermission(treeUri, rwFlags)
            true
        }.getOrElse {
            runCatching {
                resolver.takePersistableUriPermission(treeUri, readOnly)
                true
            }.getOrDefault(false)
        }
        return acquired || hasPersistedReadAccess(treeUri)
    }

    fun releasePersistablePermission(treeUri: Uri) {
        val resolver = context.contentResolver
        runCatching {
            resolver.releasePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }.onFailure {
            runCatching {
                resolver.releasePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    fun hasPersistedReadAccess(treeUri: Uri): Boolean {
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == treeUri && perm.isReadPermission
            }
        }.getOrDefault(false)
    }

    /**
     * Scans immediate image files inside a persisted SAF folder tree.
     * Gracefully reports hasAccess = false if permission was revoked or folder was deleted.
     */
    fun scanFolder(source: FolderSourceEntity): SafFolderScanResult {
        val treeUri = runCatching { source.treeUri.toUri() }.getOrNull()
            ?: return SafFolderScanResult(hasAccess = false, discoveredImages = emptyList())

        val persisted = hasPersistedReadAccess(treeUri)
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return SafFolderScanResult(hasAccess = persisted, discoveredImages = emptyList())

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val discovered = mutableListOf<DetectedScreenshot>()
        return try {
            val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
            if (cursor == null) {
                return SafFolderScanResult(hasAccess = persisted, discoveredImages = emptyList())
            }
            cursor.use { c ->
                val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modifiedCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                val normalizedRelPath = source.relativePathHint
                    .ifBlank { source.displayName }
                    .trimEnd('/') + "/"

                while (c.moveToNext()) {
                    val mime = if (mimeCol >= 0) c.getString(mimeCol).orEmpty() else ""
                    if (!mime.startsWith("image/", ignoreCase = true)) continue

                    val docId = if (idCol >= 0) c.getString(idCol).orEmpty() else continue
                    if (docId.isBlank()) continue

                    val displayName = if (nameCol >= 0) {
                        c.getString(nameCol).orEmpty().ifBlank { "Image_${docId.hashCode()}.jpg" }
                    } else {
                        "Image_${docId.hashCode()}.jpg"
                    }
                    val sizeBytes = if (sizeCol >= 0 && !c.isNull(sizeCol)) {
                        c.getLong(sizeCol).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val lastModified = if (modifiedCol >= 0 && !c.isNull(modifiedCol)) {
                        c.getLong(modifiedCol).takeIf { it > 0L } ?: System.currentTimeMillis()
                    } else {
                        System.currentTimeMillis()
                    }

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    discovered.add(
                        DetectedScreenshot(
                            mediaStoreId = stableDocumentMediaId(docUri.toString()),
                            contentUri = docUri.toString(),
                            displayName = displayName,
                            relativePath = normalizedRelPath,
                            sizeBytes = sizeBytes,
                            dateAddedMillis = lastModified,
                            sourceId = source.sourceId
                        )
                    )
                }
            }
            SafFolderScanResult(hasAccess = true, discoveredImages = discovered)
        } catch (_: SecurityException) {
            SafFolderScanResult(hasAccess = false, discoveredImages = emptyList())
        } catch (_: Exception) {
            SafFolderScanResult(hasAccess = persisted, discoveredImages = emptyList())
        }
    }

    companion object {
        fun stableSourceId(treeUri: Uri): String {
            val normalized = treeUri.toString().trim()
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
            val hex = digest.take(8).joinToString("") { "%02x".format(it) }
            return "saf_$hex"
        }

        /**
         * Produces a stable negative ID for SAF-only documents (well outside MediaStore positive IDs
         * and preview sentinel -999L) to guarantee deduplication across scans.
         */
        fun stableDocumentMediaId(docUriString: String): Long {
            val digest = MessageDigest.getInstance("SHA-256").digest(docUriString.toByteArray())
            var acc = 0L
            for (i in 0 until 7) {
                acc = (acc shl 8) or (digest[i].toLong() and 0xFFL)
            }
            val positive = (acc and Long.MAX_VALUE).coerceAtLeast(100_000L)
            return -positive
        }

        fun matchesRelativePath(mediaRelativePath: String, folderPathHint: String): Boolean {
            val normMedia = FolderMatcher.normalizePath(mediaRelativePath)
            val normHint = FolderMatcher.normalizePath(folderPathHint)
            if (normHint.isEmpty() || normHint == "internal storage") return false
            return normMedia == normHint || normMedia.startsWith("$normHint/")
        }
    }
}
