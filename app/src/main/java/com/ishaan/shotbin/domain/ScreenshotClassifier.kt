package com.ishaan.shotbin.domain

/**
 * Outcome of classifying a MediaStore image candidate.
 */
sealed interface ScreenshotClassification {
    data class Match(val reason: String) : ScreenshotClassification
    data class Pending(val reason: String) : ScreenshotClassification
    data class Rejected(val reason: String) : ScreenshotClassification
}

/**
 * Pure, independently testable classifier that decides whether a MediaStore image record
 * is a screenshot, a still-pending write, or a non-screenshot.
 */
object ScreenshotClassifier {

    fun classify(
        relativePath: String?,
        displayName: String?,
        mimeType: String? = null,
        sizeBytes: Long = 1L,
        isPending: Boolean = false,
        isTrashed: Boolean = false,
        customFolders: Set<String> = emptySet()
    ): ScreenshotClassification {
        if (isTrashed) {
            return ScreenshotClassification.Rejected("trashed")
        }

        val normPath = FolderMatcher.normalizePath(relativePath)
        val normName = displayName.orEmpty().trim().lowercase()
        val normMime = mimeType.orEmpty().trim().lowercase()

        if (normMime.isNotEmpty() && !normMime.startsWith("image/")) {
            return ScreenshotClassification.Rejected("non_image_mime:$normMime")
        }

        val matchesCustom = customFolders.any { FolderMatcher.matchesCustomPath(normPath, it) }
        val isExcludedCamera = FolderMatcher.isExcludedCameraPath(normPath) && !matchesCustom

        if (isPending && !isExcludedCamera) {
            return ScreenshotClassification.Pending("is_pending_flag")
        }

        if (isExcludedCamera) {
            return ScreenshotClassification.Rejected("excluded_camera_path")
        }

        if (!FolderMatcher.isScreenshot(relativePath, displayName, customFolders)) {
            return ScreenshotClassification.Rejected("non_screenshot_path_or_name")
        }

        if (sizeBytes <= 0L) {
            return ScreenshotClassification.Pending("zero_byte_file")
        }

        val reason = when {
            matchesCustom -> "custom_folder"
            normPath.contains("screenshot") || normPath.contains("screen_capture") || normPath.contains("screencapture") ->
                "screenshot_folder"
            normName.isNotEmpty() -> "screenshot_filename_pattern"
            else -> "screenshot_metadata"
        }
        return ScreenshotClassification.Match(reason)
    }
}
