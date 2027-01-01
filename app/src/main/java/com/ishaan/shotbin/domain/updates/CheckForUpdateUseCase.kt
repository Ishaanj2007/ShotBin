package com.ishaan.shotbin.domain.updates

import com.ishaan.shotbin.data.updates.ApkAssetSelector
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.GitHubApiResponse
import com.ishaan.shotbin.data.updates.StoredUpdateState
import com.ishaan.shotbin.data.updates.UpdateCheckResult
import com.ishaan.shotbin.data.updates.UpdateInfo
import com.ishaan.shotbin.data.updates.UpdateRepository

enum class UpdateCheckTrigger {
    FOREGROUND_AUTO,
    BACKGROUND_WORKER,
    MANUAL
}

/**
 * Evaluates GitHub stable releases against the installed ShotBin version.
 *
 * Guarantees:
 * - Never calls placeholder or unpublished repository URLs.
 * - Throttles automatic checks to once every 24 hours without blocking manual checks.
 * - Ignores draft and prerelease tags by default.
 * - Computes once-per-release dialog and notification eligibility from persisted markers.
 */
class CheckForUpdateUseCase(
    private val repository: UpdateRepository,
    private val installedVersionProvider: () -> String,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val AUTO_CHECK_INTERVAL_MILLIS: Long = 24L * 60L * 60L * 1000L

        /**
         * Determines whether [remoteTag] should post a notification given [lastNotifiedTag].
         *
         * Uses semantic version comparison so equivalent tags (e.g. `v1.3.0` vs `1.3.0`) and
         * older/equal tags never generate duplicate notifications.
         */
        fun shouldNotifyForVersion(remoteTag: String, lastNotifiedTag: String?): Boolean {
            if (lastNotifiedTag.isNullOrBlank()) return true
            val parsedRemote = VersionComparator.parse(remoteTag)
            val parsedLast = VersionComparator.parse(lastNotifiedTag)
            return if (parsedRemote != null && parsedLast != null) {
                parsedRemote > parsedLast
            } else {
                lastNotifiedTag != remoteTag
            }
        }
    }

    suspend operator fun invoke(trigger: UpdateCheckTrigger): UpdateCheckResult {
        if (!repository.config.isRepositoryConfigured) {
            return UpdateCheckResult.NotConfigured(AppLinks.UNPUBLISHED_UPDATES_MESSAGE)
        }

        val now = clockMillis()
        val stored = repository.getStoredState()
        val installedVersion = installedVersionProvider()

        // Respect 24-hour throttle for automatic checks; manual checks always run live.
        if (trigger != UpdateCheckTrigger.MANUAL &&
            stored.lastCheckEpochMillis > 0L &&
            (now - stored.lastCheckEpochMillis) < AUTO_CHECK_INTERVAL_MILLIS
        ) {
            return evaluateCachedUpdate(stored, installedVersion)
        }

        return when (val response = repository.fetchLatestRelease()) {
            is GitHubApiResponse.Success -> {
                val dto = response.release

                // Ignore drafts and prereleases by default
                if (dto.draft || dto.prerelease) {
                    repository.saveCheckResult(now, null)
                    return UpdateCheckResult.UpToDate(now)
                }

                // Require a parseable semantic version tag & trusted HTTPS release URL
                val parsedRemote = VersionComparator.parse(dto.tagName)
                if (parsedRemote == null || parsedRemote.preRelease != null) {
                    return UpdateCheckResult.InvalidRelease(
                        "Latest GitHub release tag could not be verified as a stable version."
                    )
                }
                if (!AppLinks.isTrustedGitHubWebUrl(dto.htmlUrl)) {
                    return UpdateCheckResult.InvalidRelease(
                        "Release URL did not match GitHub."
                    )
                }

                val parsedInstalled = VersionComparator.parse(installedVersion)
                if (parsedInstalled == null) {
                    return UpdateCheckResult.InvalidRelease(
                        "Installed app version format could not be parsed."
                    )
                }

                if (parsedRemote <= parsedInstalled) {
                    repository.saveCheckResult(now, null)
                    return UpdateCheckResult.UpToDate(now)
                }

                val releaseApk = ApkAssetSelector.selectReleaseApk(dto.assets)
                val info = UpdateInfo(
                    tagName = dto.tagName,
                    normalizedVersion = parsedRemote.normalized,
                    releaseName = dto.name?.takeIf { it.isNotBlank() } ?: "ShotBin ${parsedRemote.normalized}",
                    releaseNotes = dto.body.orEmpty(),
                    releaseUrl = dto.htmlUrl,
                    publishedAtIso = dto.publishedAt,
                    apkAsset = releaseApk
                )

                repository.saveCheckResult(now, info)

                val shouldPresentDialog = when (trigger) {
                    UpdateCheckTrigger.MANUAL -> true
                    UpdateCheckTrigger.FOREGROUND_AUTO ->
                        stored.lastPresentedDialogTag != info.tagName &&
                            stored.lastDismissedDialogTag != info.tagName
                    UpdateCheckTrigger.BACKGROUND_WORKER -> false
                }
                val shouldPostNotification = trigger == UpdateCheckTrigger.BACKGROUND_WORKER &&
                    shouldNotifyForVersion(info.tagName, stored.lastNotifiedTag)

                UpdateCheckResult.UpdateAvailable(
                    update = info,
                    shouldPresentDialog = shouldPresentDialog,
                    shouldPostNotification = shouldPostNotification
                )
            }
            GitHubApiResponse.NoReleaseFound -> {
                repository.saveCheckResult(now, null)
                UpdateCheckResult.NoReleasePublished(now)
            }
            is GitHubApiResponse.RateLimited -> {
                UpdateCheckResult.RateLimited(
                    "GitHub rate limit reached. Try checking again later."
                )
            }
            is GitHubApiResponse.ParseError -> {
                UpdateCheckResult.InvalidRelease(response.reason)
            }
            is GitHubApiResponse.NetworkError -> {
                UpdateCheckResult.NetworkError(response.reason)
            }
        }
    }

    /**
     * Re-evaluates any cached release against the currently installed version (for example,
     * if the user just installed an update, the stale update badge clears automatically).
     */
    fun evaluateCachedUpdate(
        stored: StoredUpdateState,
        installedVersion: String = installedVersionProvider()
    ): UpdateCheckResult {
        val cached = stored.cachedUpdate
        if (cached != null && VersionComparator.isNewer(cached.tagName, installedVersion)) {
            val shouldPresentDialog = stored.lastPresentedDialogTag != cached.tagName &&
                stored.lastDismissedDialogTag != cached.tagName
            return UpdateCheckResult.UpdateAvailable(
                update = cached,
                shouldPresentDialog = shouldPresentDialog,
                shouldPostNotification = false
            )
        }
        return if (stored.lastCheckEpochMillis > 0L) {
            UpdateCheckResult.UpToDate(stored.lastCheckEpochMillis)
        } else {
            UpdateCheckResult.Idle
        }
    }
}
