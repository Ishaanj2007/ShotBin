package com.ishaan.shotbin.data.updates

import androidx.compose.runtime.Immutable
import java.net.URI

/**
 * Central configuration for ShotBin developer identity, GitHub repository links,
 * and public release-check endpoints.
 *
 * Flip [IS_REPOSITORY_PUBLISHED] to `true` and update [DEVELOPER_NAME] once the official
 * public GitHub repository and MIT LICENSE file are live.
 */
object AppLinks {
    const val DEVELOPER_NAME = "Developer Name"
    const val DEVELOPER_ROLE_LABEL = "Independent Developer"

    const val GITHUB_USERNAME = "ishaanj2007"
    const val REPOSITORY_NAME = "ShotBin"

    /**
     * Keeps repository links and remote GitHub API update checks safely disabled until
     * the official public repository is published.
     */
    const val IS_REPOSITORY_PUBLISHED = false

    const val GITHUB_PROFILE_URL =
        "https://github.com/$GITHUB_USERNAME"

    const val SOURCE_REPOSITORY_URL =
        "https://github.com/$GITHUB_USERNAME/$REPOSITORY_NAME"

    const val RELEASES_PAGE_URL =
        "https://github.com/$GITHUB_USERNAME/$REPOSITORY_NAME/releases"

    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$GITHUB_USERNAME/$REPOSITORY_NAME/releases/latest"

    const val LICENSE_URL =
        "https://github.com/$GITHUB_USERNAME/$REPOSITORY_NAME/blob/main/LICENSE"

    const val UNPUBLISHED_UPDATES_MESSAGE =
        "Update checking will be available when the official GitHub repository is published."

    private val PLACEHOLDER_TOKENS = setOf(
        "developer name",
        "your_github_username",
        "your-github-username",
        "your_repo",
        "your-repo",
        "placeholder",
        "example",
        "owner",
        "repo",
        "todo",
        "changeme"
    )

    private val TRUSTED_WEB_HOSTS = setOf(
        "github.com",
        "www.github.com"
    )

    private val TRUSTED_API_HOSTS = setOf(
        "api.github.com"
    )

    private val TRUSTED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    val defaultConfig: AppLinksConfig = AppLinksConfig(
        developerName = DEVELOPER_NAME,
        developerRoleLabel = DEVELOPER_ROLE_LABEL,
        githubUsername = GITHUB_USERNAME,
        repositoryName = REPOSITORY_NAME,
        isRepositoryPublished = IS_REPOSITORY_PUBLISHED,
        githubProfileUrl = GITHUB_PROFILE_URL,
        sourceRepositoryUrl = SOURCE_REPOSITORY_URL,
        releasesPageUrl = RELEASES_PAGE_URL,
        latestReleaseApiUrl = LATEST_RELEASE_API_URL,
        licenseUrl = LICENSE_URL
    )

    fun isPlaceholderValue(value: String?): Boolean {
        if (value.isNullOrBlank()) return true
        val normalized = value.trim().lowercase()
        return normalized in PLACEHOLDER_TOKENS ||
            normalized.contains("{owner}") ||
            normalized.contains("{repo}") ||
            normalized.contains("your_") ||
            normalized.contains("placeholder")
    }

    fun isTrustedGitHubWebUrl(url: String?): Boolean {
        val uri = parseHttpsUri(url) ?: return false
        val host = uri.host?.lowercase() ?: return false
        return host in TRUSTED_WEB_HOSTS && !containsPlaceholderSegment(uri.path)
    }

    fun isTrustedGitHubApiUrl(url: String?): Boolean {
        val uri = parseHttpsUri(url) ?: return false
        val host = uri.host?.lowercase() ?: return false
        return host in TRUSTED_API_HOSTS && !containsPlaceholderSegment(uri.path)
    }

    fun isTrustedGitHubDownloadUrl(url: String?): Boolean {
        val uri = parseHttpsUri(url) ?: return false
        val host = uri.host?.lowercase() ?: return false
        return host in TRUSTED_DOWNLOAD_HOSTS && !containsPlaceholderSegment(uri.path)
    }

    private fun parseHttpsUri(url: String?): URI? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val uri = URI(url.trim())
            if (uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()) {
                uri
            } else {
                null
            }
        }.getOrNull()
    }

    private fun containsPlaceholderSegment(path: String?): Boolean {
        if (path.isNullOrBlank()) return true
        val lower = path.lowercase()
        return lower.contains("{owner}") ||
            lower.contains("{repo}") ||
            lower.contains("placeholder") ||
            lower.contains("your_github_username")
    }
}

@Immutable
data class AppLinksConfig(
    val developerName: String,
    val developerRoleLabel: String,
    val githubUsername: String,
    val repositoryName: String,
    val isRepositoryPublished: Boolean,
    val githubProfileUrl: String,
    val sourceRepositoryUrl: String,
    val releasesPageUrl: String,
    val latestReleaseApiUrl: String,
    val licenseUrl: String
) {
    /** True when the developer's GitHub profile URL is configured and valid HTTPS. */
    val isDeveloperProfileConfigured: Boolean
        get() = !AppLinks.isPlaceholderValue(githubUsername) &&
            AppLinks.isTrustedGitHubWebUrl(githubProfileUrl)

    /** True when the official repository is published and all GitHub endpoints are valid HTTPS. */
    val isRepositoryConfigured: Boolean
        get() = isRepositoryPublished &&
            !AppLinks.isPlaceholderValue(githubUsername) &&
            !AppLinks.isPlaceholderValue(repositoryName) &&
            AppLinks.isTrustedGitHubWebUrl(sourceRepositoryUrl) &&
            AppLinks.isTrustedGitHubWebUrl(releasesPageUrl) &&
            AppLinks.isTrustedGitHubWebUrl(licenseUrl) &&
            AppLinks.isTrustedGitHubApiUrl(latestReleaseApiUrl)

    /** True if the developer display name is still using the default placeholder string. */
    val isDeveloperNamePlaceholder: Boolean
        get() = AppLinks.isPlaceholderValue(developerName)
}
