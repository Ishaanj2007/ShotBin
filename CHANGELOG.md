# Changelog

All notable changes to ShotBin are documented in this file.

## [Unreleased]

## [1.2.0] - 2026-12-29

### Highlights

- **Quick Ring (Standalone Floating Circle)**: Added a brand-new fifth overlay style under **Settings → Screenshot overlay · Layout style** that floats only a single draggable circular ring (`54dp`, transparent surroundings) — leaving all four classic layouts (*Minimal*, *Split View*, *Preview Focus*, and *Bottom Dock*) untouched.
- **Four Classic Overlay Layouts**: Choose between *Minimal*, *Split View*, *Preview Focus* *(default)*, and *Bottom Dock* with live theme-synced wireframe previews in Settings.
- **Configurable Popup Timeout Behaviour**: Pick whether ignoring the 5-second popup saves the screenshot permanently (**Keep Screenshot**, default) or automatically schedules your default timer (**Apply Default Timer**).
- **Working Built-In App Updater**: Download and install new GitHub Releases directly inside ShotBin with signing verification, install-permission guidance, and clearer error handling.
- **Polished Themes, Branding & About Page**: Unified overlay theme support across light, dark, curated, and Material You palettes, adaptive logo and monochrome launcher icon, cleaner About page, and an optional GitHub star/share prompt.

### Quick Ring (5th Overlay Style)

- Starts at `24h` for every new screenshot with a smooth clockwise-draining 5-second countdown around the outer border.
- **First tap** immediately stops the 5-second auto-Keep countdown (manual mode) and steps through `24h → 1h → 6h → 12h → SAVE → 24h`.
- **Hold (~1s)** works on **all five options**: holding on `1h`, `6h`, `12h`, or `24h` immediately schedules that duration; holding on `SAVE` permanently keeps the screenshot in **Saved** (no expiry timer).
- Tapping `SAVE` wraps back to `24h` without saving.
- Subtle bloom effect, single gentle confirmation haptic, smooth entrance (`210ms`) and fast exit (`120ms`), reduced-motion support, and drag-to-move with independent saved position (`quick_ring_center_x_fraction` / `quick_ring_center_y_fraction`).

### Popup Timeout & Classic Layouts

- Added **Settings → Cleanup behaviour → Popup Timeout Behaviour** (*Keep Screenshot* default vs. *Apply Default Timer*).
- All four classic overlay layouts show the configured timeout action (`No action = Keep` or `No action = Apply <duration> timer`).
- Classic layouts keep their full 3-timer preset grid, one-off Custom editor, Keep/Delete row, and shared saved position.

### Built-In Updater

- Configured GitHub-release APK installation permission (`REQUEST_INSTALL_PACKAGES`) for direct in-app updates.
- Enabled in-app APK download with signing-certificate compatibility verification, unknown-app install permission handling, and improved download/install error messages.

### Themes, Branding & Community

- Unified foreground and background overlay theming across light, dark, curated, and Material You dynamic palettes with improved light-mode surface contrast and live theme updates.
- Added a one-time reset for sticky system `UiModeManager` night-mode overrides on app startup.
- Updated launcher icon sizing and added a themed monochrome icon plus adaptive `ShotBinBrandLogo` tinting across the app and notifications.
- Cleaned up the About page branding, removed duplicate Developer navigation, added a **LyricBar** project link, and introduced an optional dismissible community star/share prompt.
- Added GitHub bug-report and feature-request issue templates and updated repository screenshots.

## [1.1.0] - 2026-12-15

### Highlights

- **Reliable Background Screenshot Monitoring**: Added a persistent foreground monitoring service so ShotBin keeps detecting new screenshots even after the app is swiped away from Recents or the screen turns off, backed by WorkManager recovery.
- **Faster, More Consistent Detection**: Rebuilt the MediaStore observation and reconciliation pipeline to handle per-volume updates, `IS_PENDING` / zero-byte writes, and immediate targeted commits without duplicate popups.
- **Three-Duration Timer Presets & Custom Combinations**: Replaced single-duration presets with four curated 3-timer combinations (*Quick Cleanup*, *Everyday*, *Extended*, and *Long-Term*) plus custom user-created 3-duration presets in Settings, synchronized across the app and the floating overlay.
- **Inbox Sync, Sorting & Count Accuracy**: Fixed missing-screenshot reconciliation, ensured newly captured screenshots appear at the top of Needs Review immediately, and aligned category counts across Inbox, Saved, Trash, and Manage Sources.
- **Refreshed Branding & Smooth Startup**: Introduced the new ShotBin logo and splash icon and eliminated the brief default-theme flash on cold launch.

### Screenshot Detection & Reliability

- Added a persistent foreground monitoring service (`specialUse` MediaStore monitoring) started when opening ShotBin, with an ongoing notification and a **Stop** action to pause monitoring anytime.
- Unified MediaStore observation on a dedicated background `HandlerThread` across external volumes, eliminating duplicate/competing observers and improving latency on Pixel and OEM devices.
- Improved handling of in-flight (`IS_PENDING`) and zero-byte screenshot files with bounded retries and immediate targeted commit before full reconciliation scans.
- Hardened the FIFO decision queue so rapid back-to-back screenshots wait cleanly in order without dropped events, premature 5-second countdowns, or duplicate popups.
- Fixed an ingestion/visibility gap where newly captured screenshots could be missed or appear out of order in Needs Review; Needs Review now sorts newest captures first (`dateAddedMillis DESC`).

### Timers & Expiry Workflow

- Introduced four built-in 3-timer preset combinations:
  - **Quick Cleanup**: 15m / 1h / 6h
  - **Everyday** (default): 1h / 6h / 24h
  - **Extended**: 6h / 24h / 3d
  - **Long-Term**: 24h / 7d / 30d
- Added a custom preset builder in Settings so users can name, create, edit, and delete their own 3-duration combinations.
- Synchronized the active preset across Settings, the in-app timer picker, and the 5-second floating overlay.
- Isolated one-off **Custom** timer selections (in the popup or in-app picker) so they apply only to that screenshot without altering your saved Settings preset.

### UI, Navigation & Branding

- Eliminated the initial theme flash on app launch by resolving saved DataStore theme preferences before the first UI frame renders.
- Replaced the header bin icon in section screens with a clear back arrow.
- Added independent, dismissible information/guide cards to **Inbox**, **Saved**, and **Trash** explaining each section's behaviour.
- Aligned screenshot totals across Inbox, Saved, Trash, and Manage Sources so counts match each lifecycle category accurately.
- Updated the app launcher icon, adaptive icon, splash screen, and README branding to the new ShotBin logo.

### Fixes & Stability

- Improved notification and overlay permission denial/revocation handling so missed overlays fall back cleanly to notifications without losing pending screenshots.
- Fixed foreground-service startup edge cases on Android 14+ (including `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` restrictions) while retaining WorkManager recovery.
- Cleaned up Android Lint warnings across manifest, resources, KTX extensions, and overlay strings.

## [1.0.0]

- Initial public release of ShotBin with automatic screenshot detection, 5-second decision popup, Scheduled expiry timers, Keep/Saved/Trash lifecycle, Swipe/List/Grid modes, SAF custom folder sources, cleanup analytics, and GitHub release update checks.
