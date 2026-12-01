# 80endance

[![Release](https://img.shields.io/badge/Version-v3.5-2563EB)](../../releases)
[![Android](https://img.shields.io/badge/Platform-Android%207.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20%7C%20Material%203-2C3E7B)](https://developer.android.com/compose)

**80endance** is an offline-first Android attendance tracker built for **Royal College, Colombo** GCE A/L students (Grade 12 & Grade 13) to track daily attendance against the **80% GCE A/L exam eligibility** requirement.

---

## What's New in v3.5

- **In-App Auto-Updater (Hero Feature)**
  - Seamless self-updating system powered by the GitHub Releases API (`AppUpdater`).
  - Downloads new `.apk` releases directly inside the app with a smooth, flicker-free live progress bar showing percentage (`%`) and megabytes (`MB`) downloaded.
  - Automatically launches the Android package installer at `100%` via `FileProvider` (with automatic Android 8.0+ unknown-sources permission guidance) and cleans up cached `update.apk` files on startup once installed.
- **State Bug Fixes & Non-School Day Protection**
  - Admin **"No School"** days, Exam Breaks, and Sri Lankan Poya/Public holidays now consistently suppress daily check-in prompts, block accidental attendance logging, and stay excluded from missed-day catch-up and daily notifications.
  - Fixed Admin Panel tab navigation synchronization, eliminated live progress and tooltip flickers, and aligned subject session counts with the student's `countExcusedAsPresent` setting.
- **Celebration Particle Engine & 120Hz Micro-Animations**
  - Custom Compose physics particle celebration overlays for **Streak Milestones**, **Perfect 5/5 Weeks**, **80% Eligibility Comebacks**, and **Achievement Unlocks**.
  - Living multi-tier streak flames, floating `+/-%` delta pills, tabular odometer counters, animated subject progress bars, and tactile spring press physics across cards and pills.

---

## Core Features

- **80% Eligibility Dashboard**
  - Classic clean eligibility gauge (**Current Term / Overall**), safe-skip & recovery-day math, spotlight A/L countdown, personal attendance streak, and live student count pulse.
  - Pinned updates slideshow always on top, followed by school, stream, and class announcements.
- **Daily Check-In, Catch-Up Swipe Deck & Period Locking**
  - Daily reminder with quick **Yes / No** actions, 1-tap slidable Liquid Glass status bar, and fast **Swipe Catch-Up Deck** for unlogged weekdays.
  - **Import Attendance Calculator** (percentage or days attended up to a date) and **Custom Time-Period Locking** to lock historical date ranges on the calendar without double counting.
- **Class Pulse & Streak Arena**
  - **Next-Day School Poll v2** with 1-tap anonymous reason chips, Class vs. School turnout split, **Weekly Squad Goal** tracker, Grade Podium, and an opt-in **Class Streak Arena** with 1-tap 🔥 Cheer.
- **Sri Lankan Holiday & School Calendar**
  - Pre-loaded with Sri Lankan Full Moon Poya and public holidays, merged with live Firestore admin overrides, exam breaks, and personal academic markers.
- **Community & Personal Trends & Shareable Cards**
  - Slidable **Everyone** and **My Stats** trend charts, interactive **What-If Skip Simulator**, subject attendance progress bars, **Monthly Wrapped** story cards, and **Parent Summary** cards.
- **Smart Home Widgets 2.0 & Liquid Glass Studio**
  - Adaptive 2×2 to 4×4 home screen widget with 1-tap **Present / Absent / Medical** logging, 15-second Undo strip, and automatic Evening Poll mode.
  - **Liquid Glass 2.0 Personalization Studio** with Crystal/Balanced/Frosted presets, live glass intensity slider, and ambient light-mesh backdrops.

---

## Download & Install

Pre-built APKs are published in the **[Releases](../../releases)** tab:

1. Open the latest release on your Android phone (**Android 7.0 / API 24+**).
2. Download the `.apk` file under **Assets** and install it (or tap **Check for Updates → Update Now** directly inside the app).

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3, Custom AGSL / Canvas Liquid Glass & Particle Physics
- **Architecture:** MVVM (`ViewModel`, `StateFlow`, Kotlin Coroutines)
- **Backend & Sync:** Firebase Auth (Google Sign-In via Credential Manager) & Cloud Firestore with persistent offline cache
- **System & Widgets:** Jetpack DataStore, `FileProvider` In-App APK Installer, `AppWidgetProvider`, `AlarmManager`, `JobScheduler`

---

## Building & Automated Releases

**Prerequisites:** JDK 21, Android SDK (API 36.1), Gradle 9.3.1, and `app/google-services.json` for `com.aistudio.eightyendance.rcxkmv`.

```bash
# Debug APK
gradle :app:assembleDebug

# Release APK
KEYSTORE_PATH=/path/to/my-upload-key.jks STORE_PASSWORD=... KEY_PASSWORD=... \
gradle :app:assembleRelease
```

### GitHub Actions Workflows
- **Official Releases (`.github/workflows/release-apk.yml`)** — Runs on version tags (e.g., `v3.5`) or manual dispatch from the **Actions** tab and publishes `80endance-v<version>.apk` with release notes to **Releases**.
- **Development Builds (`.github/workflows/dev-build.yml`)** — Runs on every push to `main` / `master` / `dev` and uploads `80endance-dev` APKs as workflow artifacts (`com.aistudio.eightyendance.rcxkmv.dev` for side-by-side installs).

> Configure `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` (plus optional `GOOGLE_SERVICES_JSON_BASE64`) in repository **Actions Secrets** for release-signed builds. Register your release SHA-1/SHA-256 in Firebase Console for Google Sign-In.

---

*Developed by Ataya.*
