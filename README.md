<div align="center">
  <img src="assets/ShotBin_logo.webp" alt="ShotBin Logo" width="120" />
  <h1>ShotBin</h1>
  <p>Automatic screenshot triage and scheduled expiry for Android 14+.</p>

  <p>
    <a href="https://github.com/ishaanj2007/ShotBin/releases/latest">Download Latest Release</a> ·
    <a href="https://github.com/ishaanj2007/ShotBin/releases">All Releases</a> ·
    <a href="LICENSE">MIT License</a>
  </p>
</div>

---

## Version

**ShotBin 1.2.0** (`versionCode 3`)

## Overview

Screenshots pile up fast — OTP codes, receipts, memes, bug reports, and temporary references quickly clutter your gallery. **ShotBin** automatically detects new screenshots as you capture them and gives you a quick 5-second decision prompt to **Keep**, **Set an expiry timer**, or **Delete**, so temporary screenshots clean themselves up while important ones stay safe.

ShotBin runs completely offline for screenshot management (network access is used only when checking GitHub Releases for app updates) and never modifies your original files without your confirmation.

## Key Features

- **Real-Time Screenshot Detection**: Persistent foreground MediaStore monitoring (`specialUse`) paired with WorkManager recovery detects new screenshots in the foreground or background.
- **5-Second Floating Decision Popup**: Optional overlay prompt lets you act immediately with **Keep**, **Timer**, or **Delete** across the four classic layouts (*Minimal*, *Split View*, *Preview Focus*, *Bottom Dock*) — plus **Quick Ring**, an independent fifth style that floats **only** a single draggable circular ring (`24h → 1h → 6h → 12h → SAVE → 24h`; first tap stops the clockwise 5-second countdown, hold ~1s on any duration to schedule immediately or hold on `SAVE` to keep permanently). Choose what happens when the 5-second popup expires: automatically save the screenshot (**Keep**, the default) or schedule it using your default timer.
- **Notification Fallback**: When overlay permission isn't granted, ShotBin delivers interactive **Keep**, **Timer**, and **Delete** actions via notifications.
- **Three-Duration Timer Presets & Custom Combinations**: Choose from four built-in 3-timer presets (*Quick Cleanup*, *Everyday*, *Extended*, *Long-Term*) or create custom 3-duration combinations in Settings. One-off **Custom** durations apply only to the current screenshot.
- **Inbox, Saved & Trash Lifecycle**:
  - **Inbox (Needs Review & Scheduled)**: Review newly detected screenshots (newest first) or track active expiry countdowns.
  - **Saved**: Screenshots you chose to keep (or timed out from the 5-second popup).
  - **Trash**: Supports Android's 30-day system Trash (`createTrashRequest`) or permanent deletion (`createDeleteRequest`) with undo/restore support.
- **Multiple Review Modes**: Browse and triage screenshots in **List**, **Grid**, or **Swipe** mode with configurable left/right swipe actions.
- **Custom Folder Sources (SAF)**: Monitor additional device folders alongside standard screenshot directories using Android's Storage Access Framework.
- **Personalization & Analytics**: Multiple color themes including **Material You**, System/Light/Dark modes without cold-launch theme flash, and local cleanup analytics.

## How It Works

1. **Capture**: Take a screenshot anywhere on your device.
2. **Detect**: ShotBin's MediaStore observer detects the new image, waits for any in-flight `IS_PENDING` write to finish, and queues it cleanly.
3. **Decide (5 seconds)**:
   - Tap **Keep** to move it to **Saved**.
   - Tap **Timer** on the four classic layouts to schedule automatic expiry using your active 3-duration preset or a one-off custom duration — or, when using **Quick Ring**, tap the floating circle to pause the 5-second clockwise countdown and cycle `24h → 1h → 6h → 12h → SAVE → 24h`, then hold ~1s on a duration to schedule it immediately (or hold on `SAVE` to keep it permanently).
   - Tap **Delete** to move it to Trash.
   - If you take no action before the 5-second countdown expires, ShotBin applies your **Popup Timeout Behaviour** setting (defaults to **Keep**; optionally **Apply Default Timer** to schedule expiry without immediate deletion). Explicitly dismissing the popup always keeps the screenshot safe.
4. **Auto-Expire**: When a scheduled timer ends, ShotBin prompts/moves the expired screenshot to Trash according to your deletion settings.

## Screenshots

| Home Dashboard | Inbox Swipe |
| :---: | :---: |
| <img src="screenshots/home-dashboard.jpg" alt="ShotBin Home Dashboard" width="240" /> | <img src="screenshots/inbox-swipe.jpg" alt="ShotBin Inbox Swipe" width="240" /> |

| Appearance (Light) | Appearance (Dark) |
| :---: | :---: |
| <img src="screenshots/settings-appearance-light.jpg" alt="Settings Appearance Light" width="240" /> | <img src="screenshots/settings-appearance-dark.jpg" alt="Settings Appearance Dark" width="240" /> |

| Cleanup Behaviour | Permissions & Diagnostics |
| :---: | :---: |
| <img src="screenshots/settings-cleanup.jpg" alt="Settings Cleanup Behaviour" width="240" /> | <img src="screenshots/settings-permissions.jpg" alt="Settings Permissions and Diagnostics" width="240" /> |

## Installation

1. Download the latest signed APK from [GitHub Releases](https://github.com/ishaanj2007/ShotBin/releases/latest).
2. Open the `.apk` file on your Android device and allow installation from your browser/file manager if prompted.
3. Launch **ShotBin** and grant media access (full or selected photos) and optional overlay/notification permissions during onboarding.

## Requirements

- **Android 14 (API 34)** or higher (targeted for **Android 16 / API 36**).
- **Permissions used**:
  - `READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED`: Discover screenshots (supports full and partial photo access).
  - `POST_NOTIFICATIONS`: Show ongoing monitoring status, fallback decision prompts, and update alerts.
  - `SYSTEM_ALERT_WINDOW` *(optional)*: Display the 5-second floating decision popup over other apps.
  - `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`: Keep real-time MediaStore screenshot monitoring active reliably.
  - `RECEIVE_BOOT_COMPLETED`: Re-arm scheduled expiry timers and recovery work after device restart.
  - `INTERNET` / `ACCESS_NETWORK_STATE`: Check GitHub Releases for app updates.

## Privacy

- **Local-First**: All screenshot indexing, timer scheduling, and cleanup statistics are stored locally on your device using Room and DataStore.
- **No Tracking or Ads**: ShotBin contains no analytics SDKs, advertising libraries, or user accounts.
- **No Automatic Silent Deletion**: Media deletion always respects Android's scoped storage and user-consent confirmation flows.

## Building From Source

### Prerequisites

- Android Studio (Narwhal / Hedgehog or newer) or JDK 17+ with Android SDK (API 36)
- Git

### Build Commands (Windows PowerShell)

```powershell
# Clone the repository
git clone https://github.com/ishaanj2007/ShotBin.git
cd ShotBin

# Build debug APK
.\gradlew.bat assembleDebug

# Run unit tests
.\gradlew.bat testDebugUnitTest

# Run Android Lint
.\gradlew.bat lintDebug
```

> **Note for release builds**: Release APKs require external signing environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) for the `upload` key alias. Never commit keystores or passwords to the repository.

## Project Structure

```text
app/src/main/java/com/ishaan/shotbin/
├── MainActivity.kt               # Single-activity Compose host & onboarding/permission launchers
├── ShotBinApplication.kt         # Process container, WorkManager & lifecycle wiring
├── data/                         # Room entities/DAOs, repositories, DataStore prefs, update client
├── domain/                       # Screenshot classifier, lifecycle engine, expiry & queue logic
├── platform/                     # MediaStore observer/scanner, foreground service, overlay, notifications, workers
└── ui/                           # Jetpack Compose screens, components, theme, and ViewModel
```

## Known Limitations

- **Force-Stop**: If you force-stop ShotBin in Android System Settings, Android blocks background execution and services until you manually open the app again.
- **OEM Battery Managers**: Some manufacturer battery savers may delay background WorkManager jobs if foreground monitoring is stopped.
- **MediaStore Pending Writes**: Some devices hold `IS_PENDING` slightly longer while writing large screenshots; ShotBin retries automatically until the file is ready.

## Contributing

Contributions, bug reports, and suggestions are welcome! Please open an issue or pull request on [GitHub](https://github.com/ishaanj2007/ShotBin).

## License

ShotBin is licensed under the [MIT License](LICENSE).
