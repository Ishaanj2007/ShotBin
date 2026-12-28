# Changelog

All notable changes to ShotBin are documented in this file.

## [Unreleased]

### Added

- **Quick Ring (Independent Fifth Overlay Style)**: Added **Quick Ring** as a standalone floating circular timer under **Settings → Screenshot overlay · Layout style**, leaving all four original layouts (*Minimal*, *Split View*, *Preview Focus*, and *Bottom Dock*) completely unchanged with their 3-timer preset grid and Custom editor:
  - Renders **only** a single compact floating circle (`54dp` ring, transparent around it) displaying the selected duration (`1h`, `6h`, `12h`, or `24h`, default `24h` per screenshot) — no card, header, thumbnail, Keep/Delete buttons, close icon, or visible countdown bar.
  - **Tap** to cycle presets; **hold (~1s)** to fill the border arc and confirm once with a subtle expanding bloom and single confirmation haptic; **drag** to reposition freely.
  - Preserves the internal 5-second timeout: applies the confirmed duration via the existing timer scheduler (or normal auto-Keep / timeout behaviour when unconfirmed).
  - Persists its dragged position independently (`quick_ring_center_x_fraction` / `quick_ring_center_y_fraction`), resets strictly to `24h` with cleared confirmation on every new screenshot, and cancels any in-flight hold on dismissal or rapid queue switches.
- **Configurable Popup Timeout Behaviour**: Choose what happens when the 5-second screenshot popup expires without interaction in **Settings → Cleanup behaviour → Popup Timeout Behaviour**:
  - **Keep Screenshot** *(default)* — automatically saves the screenshot to **Saved** with no expiry timer.
  - **Apply Default Timer** — automatically schedules the screenshot using your configured default timer duration through the existing expiry and WorkManager infrastructure (never deletes immediately).
- All four overlay layouts (*Minimal*, *Split View*, *Preview Focus*, and *Bottom Dock*) now display the configured timeout action (`No action = Keep` or `No action = Apply <duration> timer`).
- Manual actions (**Keep**, **Timer**, **Delete**) and explicit dismissal continue to take precedence and keep screenshots safe.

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
