package com.ishaan.shotbin.data.updates

import androidx.compose.runtime.Immutable

@Immutable
data class UpdateAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256Digest: String?
)

@Immutable
data class UpdateInfo(
    val tagName: String,
    val normalizedVersion: String,
    val releaseName: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val publishedAtIso: String?,
    val apkAsset: UpdateAsset?
) {
    val hasInstallableApk: Boolean
        get() = apkAsset != null && AppLinks.isTrustedGitHubDownloadUrl(apkAsset.downloadUrl)
}

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data class NotConfigured(val message: String = AppLinks.UNPUBLISHED_UPDATES_MESSAGE) : UpdateCheckResult
    data class UpdateAvailable(
        val update: UpdateInfo,
        val shouldPresentDialog: Boolean,
        val shouldPostNotification: Boolean
    ) : UpdateCheckResult
    data class UpToDate(val checkedAtMillis: Long) : UpdateCheckResult
    data class NoReleasePublished(val checkedAtMillis: Long) : UpdateCheckResult
    data class RateLimited(val message: String) : UpdateCheckResult
    data class NetworkError(val message: String) : UpdateCheckResult
    data class InvalidRelease(val message: String) : UpdateCheckResult
}

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val progressFraction: Float?,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : UpdateDownloadState
    data object Verifying : UpdateDownloadState
    data class ReadyToInstall(val apkFilePath: String) : UpdateDownloadState
    data class InstallerLaunched(val apkFilePath: String) : UpdateDownloadState
    data class RequiresInstallPermission(val apkFilePath: String) : UpdateDownloadState
    data class DirectInstallUnsupported(val releaseUrl: String, val reason: String) : UpdateDownloadState
    data object Cancelled : UpdateDownloadState
    data class Failed(val message: String) : UpdateDownloadState
}

/**
 * Selects the best signed release APK from a GitHub release's assets while strictly
 * rejecting source archives, checksums, debug APKs, unsigned APKs, and untrusted URLs.
 */
object ApkAssetSelector {

    private val EXCLUDED_KEYWORDS = listOf(
        "debug",
        "unsigned",
        "test",
        "androidtest",
        "checksum",
        "sha256",
        "sha512",
        "mapping",
        "symbols"
    )

    fun selectReleaseApk(assets: List<GitHubReleaseAssetDto>): UpdateAsset? {
        val candidates = assets.filter { asset ->
            val lower = asset.name.lowercase()
            lower.endsWith(".apk") &&
                !lower.endsWith(".apk.sha256") &&
                !lower.endsWith(".apk.asc") &&
                EXCLUDED_KEYWORDS.none { keyword -> lower.contains(keyword) } &&
                AppLinks.isTrustedGitHubDownloadUrl(asset.browserDownloadUrl)
        }

        if (candidates.isEmpty()) return null

        val preferred = candidates.sortedWith(
            compareByDescending<GitHubReleaseAssetDto> {
                val lower = it.name.lowercase()
                lower.contains("release") || lower.contains("universal")
            }.thenByDescending {
                it.name.lowercase().contains("shotbin")
            }.thenByDescending {
                !it.digest.isNullOrBlank()
            }
        ).first()

        return UpdateAsset(
            name = preferred.name,
            downloadUrl = preferred.browserDownloadUrl,
            sizeBytes = preferred.sizeBytes,
            sha256Digest = normalizeSha256Digest(preferred.digest)
        )
    }

    /**
     * Extracts a 64-character lowercase hex SHA-256 string from GitHub's `digest` field
     * (e.g. `sha256:abcdef...`). Returns null if absent or malformed.
     */
    fun normalizeSha256Digest(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("sha256:").removePrefix("SHA256:").trim().lowercase()
        val isHex64 = cleaned.length == 64 && cleaned.all { it in '0'..'9' || it in 'a'..'f' }
        return if (isHex64) cleaned else null
    }
}
