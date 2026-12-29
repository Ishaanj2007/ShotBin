package com.ishaan.shotbin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import com.ishaan.shotbin.data.updates.ApkAssetSelector
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.AppLinksConfig
import com.ishaan.shotbin.data.updates.GitHubApiResponse
import com.ishaan.shotbin.data.updates.GitHubReleaseAssetDto
import com.ishaan.shotbin.data.updates.GitHubReleaseDto
import com.ishaan.shotbin.data.updates.GitHubReleaseService
import com.ishaan.shotbin.data.updates.UpdateCheckResult
import com.ishaan.shotbin.data.updates.UpdatePreferences
import com.ishaan.shotbin.data.updates.UpdateRepository
import com.ishaan.shotbin.domain.updates.CheckForUpdateUseCase
import com.ishaan.shotbin.domain.updates.UpdateCheckTrigger
import com.ishaan.shotbin.domain.updates.VersionComparator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateSystemUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // -------------------------------------------------------------------------
    // 1. Semantic Version Comparison
    // -------------------------------------------------------------------------

    @Test
    fun `version comparator handles multi-digit segments and leading v prefix`() {
        assertTrue(VersionComparator.isNewer("v1.0.10", "1.0.9"))
        assertTrue(VersionComparator.isNewer("1.0.10", "v1.0.9"))
        assertTrue(VersionComparator.isNewer("v1.1.0", "1.0.9"))
        assertTrue(VersionComparator.isNewer("2.0.0", "1.99.99"))
        assertFalse(VersionComparator.isNewer("v1.0.0", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.9", "1.0.10"))
        assertFalse(VersionComparator.isNewer("v0.9.9", "1.0.0"))
    }

    @Test
    fun `version comparator parses stable greater than prerelease and rejects invalid tags`() {
        val stable = VersionComparator.parse("v1.2.0")
        val beta = VersionComparator.parse("v1.2.0-beta.1")
        assertNotNull(stable)
        assertNotNull(beta)
        assertTrue(stable!! > beta!!)
        assertEquals("1.2.0", stable.normalized)
        assertEquals("1.2.0-beta.1", beta.normalized)

        assertNull(VersionComparator.parse(""))
        assertNull(VersionComparator.parse("release-latest"))
        assertNull(VersionComparator.parse("v1.2.x"))
        assertFalse(VersionComparator.isNewer("not-a-version", "1.0.0"))
        assertFalse(VersionComparator.isNewer("v1.2.0", "invalid"))
    }

    // -------------------------------------------------------------------------
    // 2. AppLinks & Placeholder / Host Validation
    // -------------------------------------------------------------------------

    @Test
    fun `default AppLinks config represents published repository and valid developer identity`() {
        val config = AppLinks.defaultConfig
        assertEquals("Ishaan Jadhav", config.developerName)
        assertEquals("", config.developerRoleLabel)
        assertFalse(config.isDeveloperNamePlaceholder)
        assertTrue(config.isRepositoryPublished)
        assertTrue(config.isRepositoryConfigured)
        assertTrue(config.isDeveloperProfileConfigured)
        assertEquals("https://github.com/ishaanj2007", config.githubProfileUrl)
        assertEquals("https://github.com/ishaanj2007/ShotBin", config.sourceRepositoryUrl)
        assertEquals("https://github.com/ishaanj2007/ShotBin/releases", config.releasesPageUrl)
        assertEquals("https://github.com/ishaanj2007/ShotBin/blob/main/LICENSE", config.licenseUrl)
        assertEquals(
            "https://api.github.com/repos/ishaanj2007/ShotBin/releases/latest",
            config.latestReleaseApiUrl
        )
    }

    @Test
    fun `explicit unpublished AppLinks config disables repository links and detects placeholder name`() {
        val unpublished = AppLinks.defaultConfig.copy(
            developerName = "Developer Name",
            isRepositoryPublished = false
        )
        assertFalse(unpublished.isRepositoryPublished)
        assertFalse(unpublished.isRepositoryConfigured)
        assertTrue(unpublished.isDeveloperProfileConfigured)
        assertTrue(unpublished.isDeveloperNamePlaceholder)
    }

    @Test
    fun `AppLinks enforces strict HTTPS and GitHub host allowlists`() {
        assertTrue(AppLinks.isTrustedGitHubWebUrl("https://github.com/ishaanj2007/ShotBin"))
        assertFalse(AppLinks.isTrustedGitHubWebUrl("http://github.com/ishaanj2007/ShotBin"))
        assertFalse(AppLinks.isTrustedGitHubWebUrl("https://evil.example.com/ishaanj2007/ShotBin"))
        assertFalse(AppLinks.isTrustedGitHubWebUrl("https://github.com/{OWNER}/{REPO}"))

        assertTrue(AppLinks.isTrustedGitHubApiUrl("https://api.github.com/repos/ishaanj2007/ShotBin/releases/latest"))
        assertFalse(AppLinks.isTrustedGitHubApiUrl("https://github.com/repos/ishaanj2007/ShotBin/releases/latest"))

        assertTrue(
            AppLinks.isTrustedGitHubDownloadUrl(
                "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/shotbin-v1.1.0-release.apk"
            )
        )
        assertTrue(
            AppLinks.isTrustedGitHubDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/12345"
            )
        )
        assertFalse(AppLinks.isTrustedGitHubDownloadUrl("http://objects.githubusercontent.com/asset.apk"))
        assertFalse(AppLinks.isTrustedGitHubDownloadUrl("https://attacker.tld/shotbin-release.apk"))
    }

    // -------------------------------------------------------------------------
    // 3. Strict APK Asset Selector
    // -------------------------------------------------------------------------

    @Test
    fun `ApkAssetSelector selects signed release APK and ignores debug unsigned zip checksums and untrusted hosts`() {
        val assets = listOf(
            GitHubReleaseAssetDto(
                name = "source-code.zip",
                browserDownloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/source-code.zip",
                sizeBytes = 500_000,
                contentType = "application/zip",
                digest = null
            ),
            GitHubReleaseAssetDto(
                name = "shotbin-v1.1.0-debug.apk",
                browserDownloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/shotbin-v1.1.0-debug.apk",
                sizeBytes = 9_000_000,
                contentType = "application/vnd.android.package-archive",
                digest = null
            ),
            GitHubReleaseAssetDto(
                name = "shotbin-v1.1.0-unsigned.apk",
                browserDownloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/shotbin-v1.1.0-unsigned.apk",
                sizeBytes = 9_000_000,
                contentType = "application/vnd.android.package-archive",
                digest = null
            ),
            GitHubReleaseAssetDto(
                name = "shotbin-v1.1.0-release.apk.sha256",
                browserDownloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/shotbin-v1.1.0-release.apk.sha256",
                sizeBytes = 64,
                contentType = "text/plain",
                digest = null
            ),
            GitHubReleaseAssetDto(
                name = "shotbin-v1.1.0-release.apk",
                browserDownloadUrl = "https://evil.example.com/shotbin-v1.1.0-release.apk",
                sizeBytes = 9_000_000,
                contentType = "application/vnd.android.package-archive",
                digest = null
            ),
            GitHubReleaseAssetDto(
                name = "shotbin-v1.1.0-release.apk",
                browserDownloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/shotbin-v1.1.0-release.apk",
                sizeBytes = 10_485_760,
                contentType = "application/vnd.android.package-archive",
                digest = "sha256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
            )
        )

        val selected = ApkAssetSelector.selectReleaseApk(assets)
        assertNotNull(selected)
        assertEquals("shotbin-v1.1.0-release.apk", selected!!.name)
        assertEquals(
            "https://github.com/ishaanj2007/ShotBin/releases/download/v1.1.0/shotbin-v1.1.0-release.apk",
            selected.downloadUrl
        )
        assertEquals("a".repeat(64), selected.sha256Digest)

        // When only non-release / non-APK assets exist, returns null cleanly
        assertNull(ApkAssetSelector.selectReleaseApk(assets.dropLast(1)))
    }

    // -------------------------------------------------------------------------
    // 4. CheckForUpdateUseCase (Throttling, Prereleases, Once-Per-Release, Errors)
    // -------------------------------------------------------------------------

    @Test
    fun `unpublished repository returns NotConfigured without calling GitHub API`() = runTest {
        val fakeService = FakeGitHubReleaseService()
        val (prefs, scope) = createTestPreferences()
        try {
            val repo = UpdateRepository(
                service = fakeService,
                preferences = prefs,
                linksConfig = AppLinks.defaultConfig.copy(
                    developerName = "Developer Name",
                    isRepositoryPublished = false
                )
            )
            val useCase = CheckForUpdateUseCase(repo, installedVersionProvider = { "1.0.0" })

            val result = useCase(UpdateCheckTrigger.MANUAL)
            assertTrue(result is UpdateCheckResult.NotConfigured)
            assertEquals(0, fakeService.callCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `automatic checks throttle for 24h while manual checks always query live`() = runTest {
        val fakeService = FakeGitHubReleaseService(
            nextResponse = GitHubApiResponse.Success(sampleReleaseDto(tag = "v1.1.0"))
        )
        val (prefs, scope) = createTestPreferences()
        var now = 1_700_000_000_000L
        try {
            val repo = UpdateRepository(fakeService, prefs, publishedConfig())
            val useCase = CheckForUpdateUseCase(
                repository = repo,
                installedVersionProvider = { "1.0.0" },
                clockMillis = { now }
            )

            // 1. Initial foreground auto check hits API & wants to present dialog once
            val first = useCase(UpdateCheckTrigger.FOREGROUND_AUTO) as UpdateCheckResult.UpdateAvailable
            assertEquals(1, fakeService.callCount)
            assertTrue(first.shouldPresentDialog)
            assertFalse(first.shouldPostNotification)
            repo.markDialogPresented(first.update.tagName)

            // 2. Second foreground auto check 2 hours later is throttled (no API call) & does not re-popup
            now += 2L * 60 * 60 * 1000
            val second = useCase(UpdateCheckTrigger.FOREGROUND_AUTO) as UpdateCheckResult.UpdateAvailable
            assertEquals(1, fakeService.callCount)
            assertFalse(second.shouldPresentDialog)

            // 3. Manual check within 24h bypasses throttle and hits API live
            val manual = useCase(UpdateCheckTrigger.MANUAL) as UpdateCheckResult.UpdateAvailable
            assertEquals(2, fakeService.callCount)
            assertTrue(manual.shouldPresentDialog)

            // 4. Background worker after 25 hours runs live & requests notification once
            now += 25L * 60 * 60 * 1000
            val bg1 = useCase(UpdateCheckTrigger.BACKGROUND_WORKER) as UpdateCheckResult.UpdateAvailable
            assertEquals(3, fakeService.callCount)
            assertFalse(bg1.shouldPresentDialog)
            assertTrue(bg1.shouldPostNotification)
            repo.markNotified(bg1.update.tagName)

            // 5. Background worker 25 hours later does NOT notify again for the same release tag
            now += 25L * 60 * 60 * 1000
            val bg2 = useCase(UpdateCheckTrigger.BACKGROUND_WORKER) as UpdateCheckResult.UpdateAvailable
            assertEquals(4, fakeService.callCount)
            assertFalse(bg2.shouldPostNotification)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `ignores prereleases drafts and non-newer versions and handles error responses cleanly`() = runTest {
        val fakeService = FakeGitHubReleaseService()
        val (prefs, scope) = createTestPreferences()
        try {
            val repo = UpdateRepository(fakeService, prefs, publishedConfig())
            val useCase = CheckForUpdateUseCase(repo, installedVersionProvider = { "1.0.0" })

            // Prerelease ignored
            fakeService.nextResponse = GitHubApiResponse.Success(
                sampleReleaseDto(tag = "v2.0.0-beta.1", prerelease = true)
            )
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.UpToDate)

            // Draft ignored
            fakeService.nextResponse = GitHubApiResponse.Success(
                sampleReleaseDto(tag = "v2.0.0", draft = true)
            )
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.UpToDate)

            // Equal version -> UpToDate
            fakeService.nextResponse = GitHubApiResponse.Success(
                sampleReleaseDto(tag = "v1.0.0")
            )
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.UpToDate)

            // 404 -> NoReleasePublished
            fakeService.nextResponse = GitHubApiResponse.NoReleaseFound
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.NoReleasePublished)

            // Rate limit -> RateLimited
            fakeService.nextResponse = GitHubApiResponse.RateLimited(resetEpochSeconds = null)
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.RateLimited)

            // Network failure -> NetworkError
            fakeService.nextResponse = GitHubApiResponse.NetworkError("Offline")
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.NetworkError)

            // Untrusted release URL -> InvalidRelease
            fakeService.nextResponse = GitHubApiResponse.Success(
                sampleReleaseDto(tag = "v1.5.0", htmlUrl = "https://malicious.example.com/release")
            )
            assertTrue(useCase(UpdateCheckTrigger.MANUAL) is UpdateCheckResult.InvalidRelease)
        } finally {
            scope.cancel()
        }
    }

    private class InMemoryPreferencesDataStore(
        initial: Preferences = emptyPreferences()
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private fun createTestPreferences(): Pair<UpdatePreferences, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        return UpdatePreferences(InMemoryPreferencesDataStore()) to scope
    }

    private fun publishedConfig(): AppLinksConfig = AppLinks.defaultConfig

    private fun sampleReleaseDto(
        tag: String,
        prerelease: Boolean = false,
        draft: Boolean = false,
        htmlUrl: String = "https://github.com/ishaanj2007/ShotBin/releases/tag/$tag"
    ): GitHubReleaseDto = GitHubReleaseDto(
        tagName = tag,
        name = "ShotBin $tag",
        body = "- Improved cleanup speed\n- Fixed swipe card shadows",
        htmlUrl = htmlUrl,
        publishedAt = "2026-12-01T00:00:00Z",
        prerelease = prerelease,
        draft = draft,
        assets = listOf(
            GitHubReleaseAssetDto(
                name = "shotbin-$tag-release.apk",
                browserDownloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/$tag/shotbin-$tag-release.apk",
                sizeBytes = 11_000_000L,
                contentType = "application/vnd.android.package-archive",
                digest = null
            )
        )
    )

    private class FakeGitHubReleaseService(
        var nextResponse: GitHubApiResponse = GitHubApiResponse.NoReleaseFound
    ) : GitHubReleaseService {
        var callCount: Int = 0
        override suspend fun fetchLatestRelease(apiUrl: String): GitHubApiResponse {
            callCount++
            return nextResponse
        }
    }
}
