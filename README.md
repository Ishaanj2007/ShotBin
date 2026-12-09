# ShotBin — Timed Screenshot Remover

> **Capture it. Decide once. Let ShotBin handle the cleanup.**

ShotBin is a privacy-first, local-only Android 14+ utility that detects new screenshots, lets you decide what to keep or schedule for cleanup, and removes expired screenshots through Android's official confirmation flows.

## Download

- **Latest Release APK**: [Download from GitHub Releases](https://github.com/Ishaanj2007/ShotBin/releases/latest)
- **All Releases & Changelogs**: [github.com/Ishaanj2007/ShotBin/releases](https://github.com/Ishaanj2007/ShotBin/releases)
- **Requires**: Android 14 (API 34) or higher

## Features

- **Automatic Screenshot Detection**: Detects new screenshots in standard and OEM folders, plus custom paths and folders you choose in **Manage Sources**, without scanning your regular camera photos.
- **Quick 5-Second Popup**: Shows a draggable floating card with **Keep**, **Timer** (`1h`, `24h`, `7d`, or a custom duration), and **Delete**. Dismissing or ignoring the popup—or swiping away a ShotBin notification—saves the screenshot permanently.
- **Simple 3-Tab Workspace**:
  - **Inbox** (`Needs review` / `Scheduled`): Review new screenshots, set or edit timers, move items to Trash, or save them permanently.
  - **Trash** (`Ready for removal` / `In Android Trash`): Restore screenshots, move them to Android's Trash, or delete them permanently with Undo support.
  - **Saved**: Protected screenshots that are never removed by scheduled cleanup.
- **Flexible Views**: Switch between List (with swipe actions), 3-column Grid, and Polaroid Swipe Mode.
- **Personalization & Stats**: Home dashboard showing screenshots cleaned and storage reclaimed, with Light/Dark/System modes, 6 curated themes, and Material You dynamic color.
- **In-App Update Checks**: Checks GitHub Releases for newer versions and verifies downloaded APKs before installation.

## Privacy

- **100% On-Device**: Screenshots, filenames, folder choices, and cleanup history stay on your device.
- **No Accounts or Tracking**: No sign-in, no cloud uploads, no ads, and no analytics.
- **Optional Local Diagnostics**: Disabled by default in Settings and never logs images, URIs, file paths, or filenames.

## Permissions

- **Photos & Media**: Used to detect and manage screenshots. If you grant partial access, you can still import screenshots manually or monitor folders via **Manage Sources**.
- **Notifications**: Used for decision alerts when the floating popup isn't shown, Trash reminders, and update alerts.
- **Display Over Other Apps** *(optional)*: Used for the 5-second floating decision card. If declined, ShotBin falls back to notifications and the in-app Inbox.
- **Internet**: Used only to check for app updates on GitHub Releases.

## Android Platform Notes

- On Android 14+, deleting screenshots created by the system or other apps requires Android's confirmation prompt. ShotBin uses Android's official Trash and Delete confirmation flows rather than silent deletion.
- Folders added without MediaStore access cannot use Android Trash and are removed directly when you confirm permanent deletion.

## Project Overview

Built with Kotlin, Jetpack Compose, Material 3, Room, DataStore, WorkManager, and Coil:

- `app/src/main/java/.../data/` — Local database, preferences, folder sources, and update repository.
- `app/src/main/java/.../domain/` — Screenshot lifecycle rules, folder matching, analytics, and update checks.
- `app/src/main/java/.../platform/` — MediaStore & SAF scanning, floating overlay, notifications, deletion flows, and WorkManager jobs.
- `app/src/main/java/.../ui/` — Screens, reusable components, ViewModel, and themes.

## Build & Test

- **Requirements**: Android SDK 36 (`minSdk = 34`, `targetSdk = 36`), JDK 17+ for building (JDK 21+ for Robolectric unit tests).
- **Commands** (use `.\gradlew.bat` on Windows or `./gradlew` on macOS/Linux):
  - `./gradlew clean`
  - `./gradlew assembleDebug` *(requires `debug.keystore` at the project root)*
  - `./gradlew :app:testDebugUnitTest`
  - `./gradlew lintDebug`

## License

Licensed under the [MIT License](LICENSE).
