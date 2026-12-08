# ShotBin — Timed Screenshot Remover

> **Capture it. Decide once. Let ShotBin handle the cleanup.**

ShotBin is a privacy-first, local-only Android 14+ utility built with Kotlin, Jetpack Compose, and Material 3 that automatically detects new screenshots, presents a quick-decision floating overlay (or notification fallback), schedules cleanup timers, and executes device removal exclusively through Android's official confirmation flows.

## Core Workflows & Features

- **Low-Latency Screenshot Detection**: Event-driven MediaStore observation on a dedicated fast path (`ScreenshotContentObserver` in `MediaStoreScanner.kt` with bounded `IS_PENDING` / zero-byte retry backoff), backed by background lifecycle & WorkManager reconciliation. Supports standard and OEM screenshot paths plus user-configured custom folders and SAF folder sources (`Manage Sources`), while excluding ordinary camera rolls.
- **5-Second Floating Decision Overlay**: Displays a draggable Material 3 floating card with **Keep**, **Timer** (`1h`, `24h`, `7d`, or inline **Custom…** duration), and **Delete**. Confirming a custom duration inside the overlay or in-app timer sheet also saves that duration as ShotBin's global default timer. Ignoring or dismissing the popup—or swiping away a ShotBin notification—saves the screenshot to **Saved**.
- **Clear 3-Space Workspace**:
  - **Inbox** (`Needs review` / `Scheduled`): Review new screenshots, assign or edit timers, move to ShotBin's internal Trash, or save permanently.
  - **Trash** (`Ready for removal` / `In Android Trash`): Screenshots deleted from Inbox or expired by timer first enter ShotBin's internal recovery queue (`Ready for removal`), where users can restore them, move them to **In Android Trash** (`MediaStore.createTrashRequest`), or permanently delete them (`MediaStore.createDeleteRequest`) with Undo support.
  - **Saved**: Protected screenshots immune to scheduled cleanup.
- **List, Grid, and Swipe Views**: Switch seamlessly between List (with deliberate >=50% horizontal swipe actions), 3-column Grid, and Polaroid Swipe Mode (`Needs review` swipe down applies default timer & moves to `Scheduled`; `Scheduled` swipe down opens the timer editor).
- **Dashboard Analytics & Personalization**: Home dashboard summarizing screenshots cleaned and storage reclaimed, paired with Light/Dark/System modes, 6 curated Material 3 themes, Android 14+ Material You dynamic color, and bundled `Space Grotesk`, `Plus Jakarta Sans`, and `JetBrains Mono` typography.
- **GitHub Releases Update Check (Opt-In Ready)**: Checks public GitHub release metadata and validates downloaded APKs (package name, monotonic `versionCode`, release debuggability, SHA-256) when `AppLinks.IS_REPOSITORY_PUBLISHED` is enabled.

## Privacy Guarantees

- **100% On-Device**: Screenshot images and metadata never leave your device.
- **No Accounts, Cloud, or AI Services**: No sign-in, no cloud backend, no ads, no trackers.
- **Opt-In Local Diagnostics**: Disabled by default in Settings; never records screenshot images, URIs, file paths, or filenames.

## Architecture & Package Identity (`com.ishaan.shotbin`)

Single-module Android app (`:app`, application ID & namespace `com.ishaan.shotbin`) wired via `ShotBinContainer` in `ShotBinApplication.kt`:

- `app/src/main/java/com/ishaan/shotbin/data/`:
  - `local/`: Room SQLite database (`ShotBinDatabase`, `ScreenshotEntity`, `ScreenshotDao`, `FolderSourceDao`, `DeletionEventDao`).
  - `preferences/`: Jetpack DataStore Preferences (`shotbin_preferences`) and centralized `TimerPresets` bounds.
  - `updates/`: GitHub Releases update repository, DTOs, `UpdatePreferences`, and `AppLinks`.
  - `FolderSourceRepository.kt`: Coordinates persisted SAF folder sources and MediaStore/SAF deduplication.
- `app/src/main/java/com/ishaan/shotbin/domain/`:
  - `ScreenshotLifecycleEngine.kt`, `FolderMatcher.kt`, `CaptureEligibilityEvaluator.kt`, `AnalyticsCalculator.kt`, and `updates/` (`CheckForUpdateUseCase.kt`, `VersionComparator.kt`).
- `app/src/main/java/com/ishaan/shotbin/platform/`:
  - `MediaStoreScanner.kt` (includes `ScreenshotContentObserver`), `SafFolderScanner.kt`, `ScreenshotDetectionCoordinator.kt`, `DecisionQueueCoordinator.kt`, `DetectionDiagnostics.kt`, `OverlayPopupController.kt`, `OverlayPopupBounds.kt`, `ShotBinNotificationManager.kt`, `NotificationActionReceiver.kt`, `WorkScheduler.kt` (`WorkManagerExpiryScheduler`, `ExpiryWorker`, `ReconciliationWorker`, `BootCompletedReceiver`), `MediaDeletionCoordinator.kt`, and `updates/` (`ApkInstaller.kt`, `UpdateCheckWorker.kt`, `UpdateDownloadManager.kt`, `UpdateNotificationManager.kt`).
- `app/src/main/java/com/ishaan/shotbin/ui/`:
  - `ShotBinViewModel.kt`, `theme/` (Material 3 theme system & bundled fonts), `components/`, and `screens/` (`HomeDashboardScreen`, `HomeScreen`, `ManageSourcesScreen`, `OnboardingScreen`, `SettingsScreen`, `AboutScreen`).

> **Upgrade Note**: The application ID is `com.ishaan.shotbin`. Devices running earlier development builds under `com.aistudio.shotbin.xkrvpm` treat `com.ishaan.shotbin` as a distinct Android app rather than an in-place update.

## Required Permissions

Declared in `app/src/main/AndroidManifest.xml`:

- `READ_MEDIA_IMAGES` & `READ_MEDIA_VISUAL_USER_SELECTED`: Android 14+ screenshot discovery via MediaStore (handles full, partial, and denied access states).
- `POST_NOTIFICATIONS`: Fallback decision notifications, 30-day Trash retention reminders, and GitHub update notifications.
- `SYSTEM_ALERT_WINDOW`: Optional 5-second floating decision overlay.
- `RECEIVE_BOOT_COMPLETED`: Re-arming WorkManager periodic reconciliation after device reboot or app replacement.
- `INTERNET` & `ACCESS_NETWORK_STATE`: GitHub Releases update checks (`api.github.com` / `github.com`; disabled until `AppLinks.IS_REPOSITORY_PUBLISHED = true`).

## Known Android Platform Limitations

- **System-Wide Detection**: Android's `Activity.ScreenCaptureCallback` only detects captures of the app's own visible activity, so ShotBin relies on MediaStore `ContentObserver` plus WorkManager reconciliation.
- **Partial Media Access (Android 14+)**: When the user grants partial photo access, MediaStore queries only see user-selected images. ShotBin surfaces this state and provides Photo Picker import and SAF folder monitoring (`Manage Sources`).
- **System Deletion Confirmation**: Android 14+ generally requires user confirmation before deleting screenshots created by SystemUI or other apps. ShotBin uses `MediaStore.createTrashRequest` and `MediaStore.createDeleteRequest` rather than promising silent deletion. SAF-only items without MediaStore backing cannot use Android Trash and use `DocumentsContract.deleteDocument` for permanent removal.
- **Overlay Permission**: If `SYSTEM_ALERT_WINDOW` is denied, ShotBin falls back to decision notifications and the in-app Inbox.

## Version Management (`version.properties`)

App versions are centralized in root [`version.properties`](version.properties):

```properties
versionName=1.0.0
versionCode=1
```

Override values for CI or release builds on the Gradle command line:

```bash
./gradlew assembleRelease -PversionCode=2 -PversionName=1.1.0
```

Gradle fails fast if `version.properties` is missing or if `versionCode` / `versionName` are invalid or blank.

## Build & Test Instructions

- **Requirements**:
  - **JDK 17+** for building (`compileOptions` target Java 11); **JDK 21+** is required to run Robolectric SDK 36 unit tests.
  - **Android SDK 36** (`compileSdk = 36.1`, `minSdk = 34`, `targetSdk = 36`).
  - **Debug Keystore**: `debug` builds expect `debug.keystore` at the project root (gitignored).
- **Clean Build**:
  ```bash
  ./gradlew clean
  ```
- **Build Debug APK**:
  ```bash
  ./gradlew assembleDebug
  ```
- **Run Unit & Robolectric Tests**:
  ```bash
  ./gradlew :app:testDebugUnitTest
  ```
- **Run Android Lint**:
  ```bash
  ./gradlew lintDebug
  ```

## Release Preparation & Signing

Release builds in `app/build.gradle.kts` read signing credentials from environment variables (never commit keystores or passwords):

- `KEYSTORE_PATH` — path to your upload keystore (defaults to `my-upload-key.jks` at project root)
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password for alias `upload`

Build a signed release APK:

```bash
KEYSTORE_PATH=/path/to/upload.jks \
STORE_PASSWORD=... \
KEY_PASSWORD=... \
./gradlew assembleRelease
```

Pre-release checklist:
- Confirm `version.properties` and release tag match (`versionName`, incremented `versionCode`).
- Verify `AppLinks.DEVELOPER_NAME` and `AppLinks.IS_REPOSITORY_PUBLISHED` in `AppLinks.kt` before publishing public GitHub Releases.
- Run `./gradlew clean :app:testDebugUnitTest lintDebug assembleDebug` on JDK 21+ and verify zero failures.
- Smoke-test on Android 14+ devices: full vs. partial media permission, `SYSTEM_ALERT_WINDOW` granted vs. denied (notification fallback), Trash vs. Permanent Delete consent sheets, Undo recovery, and reboot persistence.

## License

Licensed under the [MIT License](LICENSE).
