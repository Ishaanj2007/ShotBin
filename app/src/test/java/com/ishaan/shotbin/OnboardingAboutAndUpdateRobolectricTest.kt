package com.ishaan.shotbin

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.GitHubReleaseParser
import com.ishaan.shotbin.data.updates.UpdateAsset
import com.ishaan.shotbin.data.updates.UpdateCheckResult
import com.ishaan.shotbin.data.updates.UpdateDownloadState
import com.ishaan.shotbin.data.updates.UpdateInfo
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.updates.ApkInstaller
import com.ishaan.shotbin.platform.updates.ApkValidationResult
import com.ishaan.shotbin.platform.updates.ParsedApkMetadata
import com.ishaan.shotbin.platform.updates.UpdateNotificationManager
import com.ishaan.shotbin.platform.updates.UpdateWorkScheduler
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.UpdateUiState
import com.ishaan.shotbin.ui.components.UpdateAvailableDialog
import com.ishaan.shotbin.ui.screens.AboutScreen
import com.ishaan.shotbin.ui.screens.OnboardingScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingAboutAndUpdateRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    // -------------------------------------------------------------------------
    // 1. Onboarding Flow & Permission Cards
    // -------------------------------------------------------------------------

    @Test
    fun `onboarding step 1 welcome advances to step 2 permissions and skip reaches step 3 defaults`() {
        var mediaRequested = false
        var notifRequested = false
        var overlayRequested = false
        var finished = false

        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.PEACH_EMBER,
                themeMode = ThemeMode.LIGHT,
                animateTransitions = false
            ) {
                OnboardingScreen(
                    preferences = UserPreferences(),
                    permissionHealth = PermissionHealth(
                        mediaAccessLevel = MediaAccessLevel.DENIED,
                        notificationsGranted = false,
                        overlayGranted = false
                    ),
                    onRequestMediaPermission = { mediaRequested = true },
                    onRequestNotificationPermission = { notifRequested = true },
                    onOpenOverlaySettings = { overlayRequested = true },
                    onSelectDefaultTimer = {},
                    onSelectDeletionMode = {},
                    onFinishOnboarding = { finished = true }
                )
            }
        }
        composeRule.waitForIdle()

        // Step 1: Welcome branding + animated showcase
        composeRule.onNodeWithText("ShotBin").assertIsDisplayed()
        composeRule.onNodeWithText("Timed Screenshot Remover").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_animated_showcase").assertIsDisplayed()

        // Advance to Step 2
        composeRule.onNodeWithTag("onboarding_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Screenshot Access").assertIsDisplayed()
        composeRule.onNodeWithText("Permission not granted").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_grant_media").performScrollTo().performClick()
        assertTrue(mediaRequested)

        composeRule.onNodeWithTag("onboarding_grant_notifications").performScrollTo().performClick()
        assertTrue(notifRequested)

        composeRule.onNodeWithTag("onboarding_grant_overlay").performScrollTo().performClick()
        assertTrue(overlayRequested)

        // Skip for now advances to Step 3 cleanly
        composeRule.onNodeWithTag("onboarding_skip_permissions_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Cleanup defaults").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_next_button").performClick()
        assertTrue(finished)
    }

    @Test
    fun `onboarding step 2 reflects partial and full media access levels accurately`() {
        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.PEACH_EMBER,
                themeMode = ThemeMode.LIGHT,
                animateTransitions = false
            ) {
                OnboardingScreen(
                    preferences = UserPreferences(deletionMode = DeletionMode.MOVE_TO_TRASH),
                    permissionHealth = PermissionHealth(
                        mediaAccessLevel = MediaAccessLevel.PARTIAL,
                        notificationsGranted = true,
                        overlayGranted = true
                    ),
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onOpenOverlaySettings = {},
                    onSelectDefaultTimer = {},
                    onSelectDeletionMode = {},
                    onFinishOnboarding = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("onboarding_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Limited access").assertIsDisplayed()
        composeRule.onNodeWithText("Manage Access").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_grant_media").assertIsEnabled()
        composeRule.onNodeWithTag("onboarding_grant_notifications").assertIsNotEnabled()
        composeRule.onNodeWithTag("onboarding_grant_overlay").assertIsNotEnabled()
    }

    // -------------------------------------------------------------------------
    // 2. About ShotBin, Developer Card & Placeholder Safety
    // -------------------------------------------------------------------------

    @Test
    fun `about screen disables unpublished repo links and shows unpublished update message`() {
        val openedUrls = mutableListOf<String>()
        val unpublished = AppLinks.defaultConfig.copy(
            developerName = "Developer Name",
            isRepositoryPublished = false
        )

        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.OCEAN_MIST,
                themeMode = ThemeMode.LIGHT,
                animateTransitions = false
            ) {
                AboutScreen(
                    updateState = UpdateUiState(linksConfig = unpublished),
                    onNavigateBack = {},
                    onCheckForUpdates = {},
                    onViewUpdateDetails = {},
                    onOpenExternalUrl = { openedUrls.add(it) },
                    versionName = "1.0.0",
                    versionCode = 1
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("About ShotBin").assertIsDisplayed()
        composeRule.onNodeWithText("Version 1.0.0").assertIsDisplayed()
        composeRule.onNodeWithText("Build 1").assertIsDisplayed()
        composeRule.onNodeWithText(AppLinks.UNPUBLISHED_UPDATES_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("about_check_updates_button").assertIsNotEnabled()

        // Repository links disabled when unpublished; developer GitHub profile link is enabled
        composeRule.onNodeWithTag("developer_source_repo_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("about_link_source").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("about_link_releases").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("about_link_license").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("developer_github_profile_button").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag("developer_github_profile_button").performClick()
        assertEquals(listOf(AppLinks.GITHUB_PROFILE_URL), openedUrls)
    }

    @Test
    fun `about screen enables all repository links and manual update check when repo is published`() {
        val openedUrls = mutableListOf<String>()
        var checkTriggered = false
        val published = AppLinks.defaultConfig

        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.MINT_GROVE,
                themeMode = ThemeMode.DARK,
                animateTransitions = false
            ) {
                AboutScreen(
                    updateState = UpdateUiState(linksConfig = published),
                    onNavigateBack = {},
                    onCheckForUpdates = { checkTriggered = true },
                    onViewUpdateDetails = {},
                    onOpenExternalUrl = { openedUrls.add(it) },
                    versionName = "1.2.3",
                    versionCode = 12
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Version 1.2.3").assertIsDisplayed()
        composeRule.onNodeWithText("Build 12").assertIsDisplayed()
        composeRule.onNodeWithText("Ishaan").assertIsDisplayed()
        composeRule.onNodeWithText("Independent Developer").assertIsDisplayed()
        composeRule.onNodeWithText("@ishaanj2007").assertIsDisplayed()
        composeRule.onNodeWithTag("about_check_updates_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertTrue(checkTriggered)

        composeRule.onNodeWithTag("developer_github_profile_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("developer_source_repo_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("about_link_source").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("about_link_releases").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("about_link_license").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("about_link_developer").assertDoesNotExist()
        assertEquals(
            listOf(
                published.githubProfileUrl,
                published.sourceRepositoryUrl,
                published.sourceRepositoryUrl,
                published.releasesPageUrl,
                published.licenseUrl
            ),
            openedUrls
        )
    }

    @Test
    fun `about screen displays no published release yet when Releases API returns no release`() {
        composeRule.setContent {
            ShotBinTheme(
                themePreset = ThemePreset.LAVENDER_PULSE,
                themeMode = ThemeMode.LIGHT,
                animateTransitions = false
            ) {
                AboutScreen(
                    updateState = UpdateUiState(
                        linksConfig = AppLinks.defaultConfig,
                        checkResult = UpdateCheckResult.NoReleasePublished(checkedAtMillis = 1_700_000_000_000L)
                    ),
                    onNavigateBack = {},
                    onCheckForUpdates = {},
                    onViewUpdateDetails = {},
                    onOpenExternalUrl = {},
                    versionName = "1.0.0",
                    versionCode = 1
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("No published release yet").assertIsDisplayed()
        composeRule.onNodeWithTag("about_check_updates_button").assertIsEnabled()
        composeRule.onNodeWithText("You're up to date").assertDoesNotExist()
        composeRule.onNodeWithText("Update Available · v1.0.0").assertDoesNotExist()
    }

    // -------------------------------------------------------------------------
    // 3. UpdateAvailableDialog (With APK vs Missing APK Fallback)
    // -------------------------------------------------------------------------

    @Test
    fun `update dialog displays real changelog and wires download release notes and later actions`() {
        var downloaded = false
        var notesOpened = false
        var dismissed = false

        val update = UpdateInfo(
            tagName = "v1.2.0",
            normalizedVersion = "1.2.0",
            releaseName = "ShotBin 1.2.0",
            releaseNotes = "- Smoother onboarding animation\n- Faster folder scan",
            releaseUrl = "https://github.com/ishaanj2007/ShotBin/releases/tag/v1.2.0",
            publishedAtIso = "2026-12-01T12:00:00Z",
            apkAsset = UpdateAsset(
                name = "shotbin-v1.2.0-release.apk",
                downloadUrl = "https://github.com/ishaanj2007/ShotBin/releases/download/v1.2.0/shotbin-v1.2.0-release.apk",
                sizeBytes = 10_000_000L,
                sha256Digest = null
            )
        )

        composeRule.setContent {
            ShotBinTheme(animateTransitions = false) {
                UpdateAvailableDialog(
                    update = update,
                    installedVersion = "1.0.0",
                    downloadState = UpdateDownloadState.Idle,
                    directApkInstallSupported = false,
                    onDownloadUpdate = { downloaded = true },
                    onCancelDownload = {},
                    onOpenUnknownSourcesSettings = {},
                    onRetryInstall = {},
                    onViewReleaseNotes = { notesOpened = true },
                    onDismissLater = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("ShotBin 1.2.0 is available").assertIsDisplayed()
        composeRule.onNodeWithText("- Smoother onboarding animation\n- Faster folder scan").assertIsDisplayed()
        composeRule.onNodeWithTag("update_download_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("update_view_notes_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("update_later_button").performScrollTo().performClick()

        assertTrue(downloaded)
        assertTrue(notesOpened)
        assertTrue(dismissed)
    }

    @Test
    fun `update dialog hides download button and falls back to release page when APK asset is absent`() {
        var releaseOpened = false
        val updateWithoutApk = UpdateInfo(
            tagName = "v1.3.0",
            normalizedVersion = "1.3.0",
            releaseName = "ShotBin 1.3.0",
            releaseNotes = "Source-only tag without binary yet.",
            releaseUrl = "https://github.com/ishaanj2007/ShotBin/releases/tag/v1.3.0",
            publishedAtIso = null,
            apkAsset = null
        )

        composeRule.setContent {
            ShotBinTheme(animateTransitions = false) {
                UpdateAvailableDialog(
                    update = updateWithoutApk,
                    installedVersion = "1.0.0",
                    downloadState = UpdateDownloadState.Idle,
                    directApkInstallSupported = false,
                    onDownloadUpdate = {},
                    onCancelDownload = {},
                    onOpenUnknownSourcesSettings = {},
                    onRetryInstall = {},
                    onViewReleaseNotes = { releaseOpened = true },
                    onDismissLater = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("update_missing_apk_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("update_open_release_button").assertIsDisplayed().performClick()
        assertTrue(releaseOpened)
    }

    // -------------------------------------------------------------------------
    // 4. ApkInstaller Validation Safeguards
    // -------------------------------------------------------------------------

    @Test
    fun `ApkInstaller validates release APKs and deletes rejected tampered mismatched or debug files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        fun makeZipFile(name: String): File = File(tempFolder.newFolder(), name).apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00))
        }

        // 1. Non-ZIP file rejected and deleted
        val notZip = File(tempFolder.newFolder(), "bad.apk").apply { writeText("<html>error</html>") }
        val nonZipResult = ApkInstaller(context).validateApk(notZip, expectedPackageName = "com.ishaan.shotbin", installedVersionCode = 1L)
        assertTrue(nonZipResult is ApkValidationResult.Invalid)
        assertFalse(notZip.exists())

        // 2. SHA-256 mismatch rejected and deleted
        val digestFile = makeZipFile("digest.apk")
        val badDigest = ApkInstaller(context) {
            ParsedApkMetadata("com.ishaan.shotbin", "1.1.0", 2L, isDebuggable = false)
        }.validateApk(
            apkFile = digestFile,
            expectedPackageName = "com.ishaan.shotbin",
            installedVersionCode = 1L,
            expectedSha256Hex = "0".repeat(64)
        )
        assertTrue(badDigest is ApkValidationResult.Invalid)
        assertFalse(digestFile.exists())

        // 3. Package name mismatch rejected and deleted
        val wrongPkgFile = makeZipFile("wrong_pkg.apk")
        val wrongPkg = ApkInstaller(context) {
            ParsedApkMetadata("com.evil.impostor", "1.1.0", 2L, isDebuggable = false)
        }.validateApk(wrongPkgFile, expectedPackageName = "com.ishaan.shotbin", installedVersionCode = 1L)
        assertTrue(wrongPkg is ApkValidationResult.Invalid)
        assertFalse(wrongPkgFile.exists())

        // 4. Non-newer versionCode rejected and deleted
        val staleFile = makeZipFile("stale.apk")
        val stale = ApkInstaller(context) {
            ParsedApkMetadata("com.ishaan.shotbin", "1.0.0", 1L, isDebuggable = false)
        }.validateApk(staleFile, expectedPackageName = "com.ishaan.shotbin", installedVersionCode = 1L)
        assertTrue(stale is ApkValidationResult.Invalid)
        assertFalse(staleFile.exists())

        // 5. Debuggable APK rejected and deleted
        val debugFile = makeZipFile("debug.apk")
        val debugResult = ApkInstaller(context) {
            ParsedApkMetadata("com.ishaan.shotbin", "1.1.0", 2L, isDebuggable = true)
        }.validateApk(debugFile, expectedPackageName = "com.ishaan.shotbin", installedVersionCode = 1L)
        assertTrue(debugResult is ApkValidationResult.Invalid)
        assertFalse(debugFile.exists())

        // 6. Valid signed release APK with matching SHA-256 passes and remains on disk
        val validFile = makeZipFile("valid-release.apk")
        val actualSha = ApkInstaller.computeSha256Hex(validFile)
        val validResult = ApkInstaller(context) {
            ParsedApkMetadata("com.ishaan.shotbin", "1.1.0", 2L, isDebuggable = false)
        }.validateApk(
            apkFile = validFile,
            expectedPackageName = "com.ishaan.shotbin",
            installedVersionCode = 1L,
            expectedSha256Hex = actualSha
        )
        assertTrue(validResult is ApkValidationResult.Valid)
        assertTrue(validFile.exists())

        // 7. GitHub Releases sideload manifest declares REQUEST_INSTALL_PACKAGES
        assertTrue(ApkInstaller(context).isDirectInstallDeclaredInManifest())
    }

    // -------------------------------------------------------------------------
    // 5. Dedicated Update Notification Channel & WorkManager Scheduling
    // -------------------------------------------------------------------------

    @Test
    fun `UpdateNotificationManager uses dedicated channel and respects POST_NOTIFICATIONS`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        val notifMgr = app.getSystemService(NotificationManager::class.java)
        val shadowNotifMgr = Shadows.shadowOf(notifMgr)
        val manager = UpdateNotificationManager(app)

        val update = UpdateInfo(
            tagName = "v1.4.0",
            normalizedVersion = "1.4.0",
            releaseName = "ShotBin 1.4.0",
            releaseNotes = "Fixes",
            releaseUrl = "https://github.com/ishaanj2007/ShotBin/releases/tag/v1.4.0",
            publishedAtIso = null,
            apkAsset = null
        )

        // Denied permission -> does not post
        shadowApp.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(manager.showUpdateAvailableNotification(update))

        // Granted permission -> creates dedicated channel & posts concise notification
        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(manager.showUpdateAvailableNotification(update))

        val channel = notifMgr.getNotificationChannel(UpdateNotificationManager.CHANNEL_UPDATES)
        assertEquals("ShotBin Updates", channel.name.toString())

        val posted = shadowNotifMgr.getNotification(UpdateNotificationManager.UPDATE_NOTIFICATION_ID)
        assertEquals("ShotBin update available", posted.extras.getString("android.title"))
        assertEquals(
            "Version 1.4.0 is ready to download. See what's new.",
            posted.extras.getString("android.text")
        )
    }

    @Test
    fun `UpdateWorkScheduler enqueues unique periodic update check job`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = UpdateWorkScheduler(context)
        scheduler.schedulePeriodicUpdateCheck()

        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(UpdateWorkScheduler.UNIQUE_UPDATE_CHECK_WORK_NAME)
            .get()
        assertEquals(1, infos.size)
    }

    @Test
    fun `GitHubReleaseParser parses valid JSON and rejects malformed payloads`() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "name": "ShotBin 1.2.0",
              "body": "- Faster swipe mode\n- Refined themes",
              "html_url": "https://github.com/ishaanj2007/ShotBin/releases/tag/v1.2.0",
              "published_at": "2026-12-01T12:00:00Z",
              "prerelease": false,
              "draft": false,
              "assets": [
                {
                  "name": "shotbin-v1.2.0-release.apk",
                  "browser_download_url": "https://github.com/ishaanj2007/ShotBin/releases/download/v1.2.0/shotbin-v1.2.0-release.apk",
                  "size": 12345678,
                  "content_type": "application/vnd.android.package-archive",
                  "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubReleaseParser.parse(json)
        assertNotNull(parsed)
        assertEquals("v1.2.0", parsed!!.tagName)
        assertEquals("ShotBin 1.2.0", parsed.name)
        assertEquals(1, parsed.assets.size)
        assertEquals(12345678L, parsed.assets.first().sizeBytes)

        assertNull(GitHubReleaseParser.parse(""))
        assertNull(GitHubReleaseParser.parse("{not valid json"))
        assertNull(GitHubReleaseParser.parse("""{"name": "missing tag and html_url"}"""))
    }
}
