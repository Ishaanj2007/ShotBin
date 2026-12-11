package com.ishaan.shotbin.domain

sealed interface CustomPathValidationResult {
    data class Valid(
        val displayPath: String,
        val normalizedKey: String
    ) : CustomPathValidationResult

    data class Invalid(
        val reason: String
    ) : CustomPathValidationResult
}

/**
 * Recognizes screenshots across Android OEMs while avoiding ordinary camera photos
 * unless explicitly configured by the user.
 */
object FolderMatcher {

    val defaultScreenshotPathHints: List<String> = listOf(
        "pictures/screenshots",
        "pictures/screenshot",
        "dcim/screenshots",
        "dcim/screenshot",
        "screenshots",
        "miui/screenshots",
        "pictures/screenrecords",
        "pictures/screen_capture",
        "pictures/screencapture",
        "dcim/screen_capture",
        "dcim/screencapture"
    )

    private val screenshotFilePrefixes: List<String> = listOf(
        "screenshot",
        "screen_",
        "scr_",
        "capture_"
    )

    private val excludedCameraPaths: List<String> = listOf(
        "dcim/camera",
        "pictures/camera"
    )

    private val multiSlashRegex = Regex("/+")
    private val illegalCharsRegex = Regex("[:*?\"<>|\\p{Cntrl}]")

    fun normalizePath(rawPath: String?): String {
        return rawPath.orEmpty()
            .replace('\\', '/')
            .trim()
            .replace(multiSlashRegex, "/")
            .trim('/')
            .lowercase()
    }

    /**
     * Validates and normalizes a user-entered MediaStore relative folder path filter.
     *
     * Accepts relative paths such as `Pictures/MyScreenshots` or `DCIM/CustomShots`,
     * trims whitespace and leading/trailing slashes, converts backslashes to forward slashes,
     * collapses repeated separators, and rejects empty, root-only, traversal, or illegal paths.
     */
    fun validateCustomPath(rawPath: String?): CustomPathValidationResult {
        val raw = rawPath.orEmpty().trim()
        if (raw.isEmpty()) {
            return CustomPathValidationResult.Invalid("Enter a folder path such as Pictures/MyScreenshots")
        }
        if (raw.length > 200) {
            return CustomPathValidationResult.Invalid("Folder path is too long")
        }
        if (illegalCharsRegex.containsMatchIn(raw)) {
            return CustomPathValidationResult.Invalid("Folder path contains unsupported characters")
        }

        val cleanedDisplay = raw
            .replace('\\', '/')
            .replace(multiSlashRegex, "/")
            .trim('/')

        if (cleanedDisplay.isEmpty()) {
            return CustomPathValidationResult.Invalid("Enter a folder path such as Pictures/MyScreenshots")
        }

        val segments = cleanedDisplay.split('/').map { it.trim() }
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            return CustomPathValidationResult.Invalid("Folder path cannot contain '.' or '..' segments")
        }

        val canonicalDisplay = segments.joinToString("/")
        val normalizedKey = canonicalDisplay.lowercase()
        return CustomPathValidationResult.Valid(
            displayPath = canonicalDisplay,
            normalizedKey = normalizedKey
        )
    }

    fun matchesCustomPath(relativePath: String?, customPath: String): Boolean {
        val normPath = normalizePath(relativePath)
        val normCustom = normalizePath(customPath)
        if (normPath.isEmpty() || normCustom.isEmpty()) return false
        return normPath == normCustom || normPath.startsWith("$normCustom/")
    }

    fun isExcludedCameraPath(relativePath: String?): Boolean {
        val normPath = normalizePath(relativePath)
        return excludedCameraPaths.any { cam -> normPath == cam || normPath.startsWith("$cam/") }
    }

    fun isScreenshot(
        relativePath: String?,
        displayName: String?,
        customFolders: Set<String> = emptySet()
    ): Boolean {
        val normPath = normalizePath(relativePath)
        val normName = displayName.orEmpty().trim().lowercase()

        // 1. User-configured custom folders always take priority (even if user explicitly adds a camera folder).
        val normalizedCustom = customFolders
            .map { normalizePath(it) }
            .filter { it.isNotEmpty() }
        if (normalizedCustom.any { custom ->
                normPath == custom || normPath.startsWith("$custom/")
            }
        ) {
            return true
        }

        // 2. Reject ordinary camera folders unless explicitly added above.
        if (isExcludedCameraPath(normPath)) {
            return false
        }

        // 3. Match standard & OEM screenshot folders.
        if (defaultScreenshotPathHints.any { hint ->
                normPath == hint || normPath.startsWith("$hint/") || normPath.endsWith("/screenshots")
            }
        ) {
            return true
        }

        // 4. Match screenshot filename prefixes outside camera rolls.
        return screenshotFilePrefixes.any { prefix -> normName.startsWith(prefix) }
    }
}
