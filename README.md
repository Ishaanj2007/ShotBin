# ShotBin — Timed Screenshot Remover

> **Capture it. Decide once. Let ShotBin handle the cleanup.**

ShotBin is a privacy-first, local-only Android 14+ utility built with Kotlin, Jetpack Compose, and Material 3. It automatically detects new screenshots, presents a quick-decision floating overlay (or notification fallback), schedules cleanup timers, and removes screenshots exclusively through Android's official confirmation flows.

## Download

- **Latest Release APK**: [Download from GitHub Releases](https://github.com/Ishaanj2007/ShotBin/releases/latest)
- **All Releases & Changelogs**: [github.com/Ishaanj2007/ShotBin/releases](https://github.com/Ishaanj2007/ShotBin/releases)
- **Minimum Requirement**: Android 14 (API 34+)

## Core Features

- **Low-Latency Screenshot Detection**: Event-driven MediaStore observation (`ScreenshotContentObserver` with bounded `IS_PENDING` and zero-byte retry backoff), backed by WorkManager reconciliation. Supports standard and OEM screenshot directories, custom path filters, and Storage Access Framework (SAF) folder sources (`Manage Sources`), while excluding ordinary camera rolls.
- **5-Second Floating Decision Overlay**: Draggable Material 3 card with **Keep**, **Timer** (`1h`, `24h`, `7d`, or custom duration), and **Delete**. Confirming a custom duration saves it as the global default timer. Ignoring or dismissing the popup—or swiping away a ShotBin notification—permanently saves the screenshot to **Saved**.
- **3-Space Workspace**:
  - **Inbox** (`Needs review` / `Scheduled`): Review new screenshots, assign or edit expiry timers, move to ShotBin's internal Trash, or save permanently.
  - **Trash** (`Ready for removal` / `In Android Trash`): Restore screenshots, move them to **In Android Trash** (`MediaStore.createTrashRequest`), or permanently delete them (`MediaStore.createDeleteRequest`) with Undo support.
  - **Saved**: Protected screenshots immune to scheduled cleanup.
- **List, Grid, and Swipe Views**: Switch between List (with horizontal swipe actions), 3-column Grid, and Polaroid Swipe Mode.
- **Dashboard Analytics & Personalization**: Home dashboard summarizing screenshots cleaned and storage reclaimed, with Light/Dark/System modes, 6 curated Material 3 themes, Android 14+ Material You dynamic color, and bundled `Space Grotesk`, `Plus Jakarta Sans`, and `JetBrains Mono` typography.
- **In-App GitHub Update Checker**: Checks `https://api.github.com/repos/ishaanj2007/ShotBin/releases/latest` and validates downloaded APKs (package name, monotonic `versionCode`, release debuggability, SHA-256).

## Privacy Guarantees

- **100% On-Device**: Screenshot images, filenames, folder URIs, and cleanup history never leave your device.
- **No Accounts, Cloud, or Trackers**: No sign-in, no cloud backend, no ads, and no analytics.
- **Opt-In Local Diagnostics**: Disabled by default in Settings; never records screenshot images, URIs, file paths, or filenames.

## Required Permissions

Declared in [`app/src/main/AndroidManifest.xml`](app/src/main/AndroidManifest.xml):

- `READ_MEDIA_IMAGES` & `READ_MEDIA_VISUAL_USER_SELECTED`: Android 14+ screenshot discovery via MediaStore (handles full, partial, and denied access states).
- `POST_NOTIFICATIONS`: Fallback decision notifications, 30-day Trash retention reminders, and GitHub update notifications.
- `SYSTEM_ALERT_WINDOW`: Optional 5-second floating decision overlay.
- `RECEIVE_BOOT_COMPLETED`: Re-arming WorkManager periodic reconciliation after device reboot or app replacement.
- `INTERNET` & `ACCESS_NETWORK_STATE`: GitHub Releases update checks (`api.github.com` / `github.com`).

## Known Android Platform Limitations

- **System-Wide Detection**: `Activity.ScreenCaptureCallback` only detects captures of the app's own visible activity, so ShotBin relies on MediaStore `ContentObserver` plus WorkManager reconciliation.
- **Partial Media Access (Android 14+)**: Under partial photo access, MediaStore queries only return user-selected images. ShotBin surfaces this state and provides Photo Picker import and SAF folder monitoring (`Manage Sources`).
- **System Deletion Confirmation**: Android 14+ requires user confirmation before deleting screenshots created by SystemUI or other apps. ShotBin uses `MediaStore.createTrashRequest` and `MediaStore.createDeleteRequest` rather than promising silent deletion. SAF-only items without MediaStore backing cannot use Android Trash and use `DocumentsContract.deleteDocument` for permanent removal.
- **Overlay Fallback**: If `SYSTEM_ALERT_WINDOW` is denied, ShotBin falls back to decision notifications and the in-app Inbox.

## Architecture (`com.ishaan.shotbin`)

Single-module Android app (`:app`, application ID & namespace `com.ishaan.shotbin`) wired via `ShotBinContainer` in `ShotBinApplication.kt`:

- `data/` — Room database (`ShotBinDatabase`, `ScreenshotEntity`, DAOs), DataStore preferences (`PreferencesRepository`, `TimerPresets`), `FolderSourceRepository`, and GitHub update models/client (`AppLinks`, `UpdateRepository`, `UpdatePreferences`).
- `domain/` — `ScreenshotLifecycleEngine`, `FolderMatcher`, `CaptureEligibilityEvaluator`, `AnalyticsCalculator`, and `updates/` (`CheckForUpdateUseCase`, `VersionComparator`).
- `platform/` — `MediaStoreScanner` (`ScreenshotContentObserver`), `SafFolderScanner`, `ScreenshotDetectionCoordinator`, `DecisionQueueCoordinator`, `DetectionDiagnostics`, `OverlayPopupController`, `OverlayPopupBounds`, `ShotBinNotificationManager`, `NotificationActionReceiver`, `WorkScheduler` (`WorkManagerExpiryScheduler`, `ExpiryWorker`, `ReconciliationWorker`, `BootCompletedReceiver`), `MediaDeletionCoordinator`, and `updates/` (`ApkInstaller`, `UpdateCheckWorker`, `UpdateDownloadManager`, `UpdateNotificationManager`).
- `ui/` — `ShotBinViewModel`, Material 3 theme system (`theme/`), reusable components (`components/`), and screens (`HomeDashboardScreen`, `HomeScreen`, `ManageSourcesScreen`, `OnboardingScreen`, `SettingsScreen`, `AboutScreen`).

> **Upgrade Note**: The application ID is `com.ishaan.shotbin`. Devices running earlier development builds under `com.aistudio.shotbin.xkrvpm` treat `com.ishaan.shotbin` as a distinct Android app rather than an in-place update.

## Versioning (`version.properties`)

App versions are centralized in [`version.properties`](version.properties):

```properties
versionName=1.0.0
versionCode=1
```

Override values for CI or release builds on the command line:

```bash
./gradlew assembleRelease -PversionCode=2 -PversionName=1.1.0
```

## Build & Test

- **Requirements**:
  - **JDK 17+** for building (`compileOptions` target Java 11); **JDK 21+** is required to run Robolectric SDK 36 unit tests.
  - **Android SDK 36** (`compileSdk = 36.1`, `minSdk = 34`, `targetSdk = 36`).
- **Commands** (use `.\gradlew.bat` on Windows or `./gradlew` on macOS/Linux):
  - Clean: `./gradlew clean`
  - Build Debug APK: `./gradlew assembleDebug` (expects `debug.keystore` at project root)
  - Run Unit & Robolectric Tests: `./gradlew :app:testDebugUnitTest`
  - Run Android Lint: `./gradlew lintDebug`

## License

Licensed under the [MIT License](LICENSE).
