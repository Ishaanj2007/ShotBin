<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="ShotBin Logo" width="128" height="128" />
</p>

<h1 align="center">ShotBin</h1>

<p align="center">
  <b>Capture it. Decide once. Let ShotBin clean up the rest.</b>
</p>

<p align="center">
  <a href="https://github.com/Ishaanj2007/ShotBin/releases/latest"><img src="https://img.shields.io/github/v/release/Ishaanj2007/ShotBin?style=flat-square&logo=android&color=6C5CE7" alt="Latest Release" /></a>
  <a href="https://android.com"><img src="https://img.shields.io/badge/Platform-Android%2014%2B%20(API%2034%E2%80%9336)-00B894?style=flat-square&logo=android" alt="Android 14+" /></a>
  <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20M3-4285F4?style=flat-square&logo=jetpackcompose" alt="Jetpack Compose" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-FDCB6E?style=flat-square" alt="License" /></a>
</p>

<p align="center">
  A privacy-first, 100% on-device Android utility that catches new screenshots, lets you keep or schedule them for cleanup, and clears expired clutter automatically.
</p>

<p align="center">
  <a href="#download-">Download</a> •
  <a href="#features-">Features</a> •
  <a href="#how-it-works-">How It Works</a> •
  <a href="#privacy-">Privacy</a> •
  <a href="#permissions-">Permissions</a> •
  <a href="#for-developers-">For Developers</a>
</p>

---

## Download 📲

- **Latest Release APK:** [Download from GitHub Releases](https://github.com/Ishaanj2007/ShotBin/releases/latest)
- **All Releases & Changelogs:** [github.com/Ishaanj2007/ShotBin/releases](https://github.com/Ishaanj2007/ShotBin/releases)
- **Requires:** Android 14 (API 34) or higher

---

## Features ✨

- **⚡ Instant Screenshot Detection** — Automatically detects new screenshots across standard and OEM folders (plus any custom folders you add in **Manage Sources**) without touching your camera photos.
- **🫧 Quick 5-Second Floating Popup** — Pops up a draggable card right after a screenshot so you can **Keep**, set a **Timer** (`1h`, `24h`, `7d`, or custom), or **Delete** in one tap. Ignoring or dismissing the popup saves the screenshot permanently.
- **🗂️ Clean 3-Tab Workspace** — Organize everything across **Inbox** (`Needs review` & `Scheduled`), **Trash** (`Ready for removal` & `In Android Trash` with Undo), and **Saved** (protected screenshots that never auto-expire).
- **👆 Flexible Browsing & Gestures** — Switch between **List** (with customizable swipe actions), **3-Column Grid**, and **Polaroid Swipe Mode** to review screenshots fast.
- **🎨 Personalization & Cleanup Stats** — Track screenshots cleaned and storage reclaimed on the Home dashboard, and style the app with Light/Dark/System modes, 6 curated color themes, or Material You dynamic color.
- **🔄 Built-In Update Checks** — Checks GitHub Releases for new versions and verifies downloaded APKs before installing.

---

## How It Works 🗂️

1. **Take a screenshot** anywhere on your phone.
2. **Decide in 5 seconds** from the floating card (or later in **Inbox**):
   - **Keep** → Moves to **Saved** and never expires.
   - **Timer** → Schedules automatic cleanup when the countdown ends.
   - **Delete** → Moves to **Trash** so you can review or restore before permanent removal.
3. **Stay clutter-free** — Expired screenshots move to Trash cleanly, and Android's official Trash/Delete prompt keeps you in control.

---

## Privacy 🔒

- **100% On-Device** — Your screenshots, folder choices, and cleanup history never leave your phone.
- **No Accounts or Tracking** — No sign-in, no cloud sync, no ads, and no analytics.
- **Safe Diagnostics** — Optional local diagnostics are off by default and never record images, filenames, URIs, or folder paths.

---

## Permissions 🛡️

| Permission | Why ShotBin Needs It |
| :--- | :--- |
| **Photos & Media** | Detect and manage screenshots. Partial access is supported via **Manage Sources** and Photo Picker import. |
| **Display Over Other Apps** *(optional)* | Show the 5-second floating decision card. If skipped, ShotBin uses notifications and the in-app **Inbox**. |
| **Notifications** *(optional)* | Deliver decision alerts, monitoring status, Trash reminders, and update notices. |
| **Internet** | Used only to check for app updates on GitHub Releases. |

---

## Android Notes ℹ️

- On Android 14+, deleting screenshots created by the system or other apps requires Android's confirmation sheet. ShotBin always uses Android's official Trash and Delete prompts rather than silent deletion.
- Custom folders added without MediaStore access bypass Android Trash and are deleted directly after you confirm permanent removal.

---

## For Developers 🛠️

ShotBin is built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Room**, **DataStore**, and **WorkManager** (`minSdk = 34`, `targetSdk = 36`).

```bash
# Build debug APK (requires debug.keystore at project root)
./gradlew assembleDebug

# Run unit tests & lint
./gradlew :app:testDebugUnitTest lintDebug
```

Contributions are welcome — fork the repo, create a branch, and open a Pull Request.

---

## License 📄

This project is licensed under the [MIT License](LICENSE).

<p align="center">
  Maintained by <a href="https://github.com/Ishaanj2007">Ishaan</a>
</p>
