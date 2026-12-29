# CLOUD — Android File Manager & Drive Studio

**CLOUD** is an Android file manager and multi-account Google Drive client built with Kotlin, Jetpack Compose, Material 3, Room, WorkManager, Coil, and Media3.

- **App Name:** `CLOUD`
- **Package Name (`applicationId`):** `com.cloud.filemanager`
- **Internal Source Namespace:** `com.glarry.filemanager` (FileProvider authority resolves to `com.cloud.filemanager.fileprovider`)
- **Version:** `1.0.0` (`versionCode = 1`)
- **No backend server or `.env` files required** — local browsing stays on device, and Google Drive connects directly via Google Play Services Auth & Drive API v3.

---

## Quick AI Prompt

Copy and paste this into any AI coding assistant:

````text
Clone https://github.com/TechGpt-X/Cloud-Drive.git.
Before making any changes, ask me for:
1. Custom App Name (launcher + visible "CLOUD" text)
2. Custom Package Name (applicationId, e.g. com.yourname.drive)
3. Signing choice (debug keystore or release keystore)

Then update the app name and package name (keep internal namespace com.glarry.filemanager), build the APK, and give me the built APK path, final App Name, Package Name, and SHA-1 fingerprint (verified with apksigner) for Google Drive sign-in.
````

---

## Features

- **Animated Splash & Onboarding:** Custom Compose splash animation with monoline folder drawing, light/dark/AMOLED support, one-time onboarding, skippable storage permission gate, and one-time notification prompt.
- **Home:** Storage usage overview, category shortcuts, Google Drive summary card, recent photos, and recently opened files.
- **Gallery:** Local and Google Drive photos/videos with `All` / `Photos` / `Videos` tabs, multi-select, share, delete, and offline Drive preview caching.
- **Files:** Local directory browsing, breadcrumbs, grid/list toggle, sorting, search, new folder, rename, copy/cut/paste with conflict resolution, file details, safe ZIP extraction, and Storage Access Framework (SAF) folders.
- **Drives (Google Drive):** Multiple Google accounts, browse, upload, download, create folder, rename, move, copy, share link, trash/restore/delete permanently, offline index sync, and phone backup.
- **Projects & Duplicates:** Auto-detects Android, Node.js, Python, Rust, and Go project roots, built-in code/text viewer, and SHA-256 duplicate file finder.
- **Apps:** Browse installed apps and APK files, back up APKs to `Downloads/CLOUD/APKs`, share, install, and uninstall.
- **Transfers & Share-to-Drive:** Persistent WorkManager transfer queue with progress notifications, retry/cancel support, and `SEND` / `SEND_MULTIPLE` share sheet integration.
- **Trash:** Hidden 30-day recoverable local trash with undo, journaled recovery, MediaStore trash, and Drive trash.
- **Built-in Viewers & Settings:** Image/video viewer (Media3 ExoPlayer + zoomable image), audio player, code/text reader, and theme settings (System, Light, Dark, AMOLED, dynamic wallpaper colors, hidden files, cache, privacy).

---

## Enhancements & Fixes in This Fork

Based on [TechGpt-X/Cloud-Drive](https://github.com/TechGpt-X/Cloud-Drive), this repo adds:

- **Auto-Move Rules (`Drives → Account Menu → Auto-Move Rules` or `Settings → Auto-Move Rules`):**
  - Pick one or multiple phone folders (quick chips + system folder picker) and filter by file type (`All Files`, `APK`, `Audio (MP3…)`, `Videos`, `Images`, `Docs / PDF`, `ZIP / Archives`) or custom extensions (e.g. `apk, mp3, xapk`).
  - Includes a 1-tap **Chrome Downloads → Drive** preset to automatically offload downloads and free phone storage.
  - Background `WorkManager` schedule (every 15 min when enabled) with `Wi-Fi only` and `Include subfolders` options, plus instant **Run now**.
  - Safely skips hidden files, protected `Android/data` & `Android/obb`, incomplete downloads (`.crdownload`, `.part`, `.tmp`), and recently modified active files; verifies **MD5 + file size** on Google Drive before deleting the local copy.
- **Server-Side Cross-Account Google Drive Copy / Move:**
  - In **Move to folder / Copy to folder**, switch between any connected Google accounts via top chips.
  - Transfers directly on Google's servers (**0 MB phone data**) using a temporary silent reader share revoked in a `NonCancellable` cleanup block; for **Move**, verifies the copied file before moving the original to recoverable Drive Trash. Supports both single files and recursive folders.
- **UI & Edge-to-Edge Fixes:**
  - Fixed floating progress pill contrast in Dark/AMOLED themes using `inverseSurface` / `inverseOnSurface`.
  - Fixed full-screen `Dialog` edge-to-edge layout & bottom clipping on Android 15/16 (`MediaViewer` and `AudioPlayerDialog`).
  - Fixed ExoPlayer video controls overlapping the `MediaViewer` bottom action bar (`Share / Details / Delete`).

---

## Tech Stack

| Component | Version |
| --- | --- |
| Kotlin | `2.0.20` |
| Android Gradle Plugin | `8.10.1` |
| Gradle Wrapper | `8.11.1` |
| Java / JVM Target | `17` |
| Compile / Target SDK | `36` |
| Min SDK | `26` (Android 8.0+) |
| Jetpack Compose BOM | `2024.10.00` |
| Navigation Compose | `2.8.3` |
| Room | `2.6.1` |
| WorkManager | `2.9.1` |
| Coil | `2.7.0` |
| Media3 ExoPlayer | `1.4.1` |
| Google Play Services Auth | `21.2.0` |
| Google Drive API | `v3-rev20260428-2.0.0` |

---

## Prerequisites

- **JDK 17** (e.g., Eclipse Temurin 17 or Android Studio bundled JBR)
- **Android SDK** with:
  - `platforms;android-36`
  - `build-tools;36.0.0` (or matching 36.x)
  - `platform-tools` (`adb`)
- **Android Studio** (recommended) or command-line build via the included Gradle wrapper (`gradlew` / `gradlew.bat`)

---

## Local Setup & Build

### 1. Clone the repository

```bash
git clone https://github.com/TechGpt-X/Cloud-Drive.git
cd Cloud-Drive
```

### 2. Configure Android SDK path

If you open the project in Android Studio, `local.properties` is generated automatically.

For command-line builds, ensure `ANDROID_HOME` is set or create `local.properties` in the project root (ignored by Git):

- **Windows:**
  ```properties
  sdk.dir=C\:\\Users\\YOUR_USER\\AppData\\Local\\Android\\Sdk
  ```
- **macOS:**
  ```properties
  sdk.dir=/Users/YOUR_USER/Library/Android/sdk
  ```
- **Linux:**
  ```properties
  sdk.dir=/home/YOUR_USER/Android/Sdk
  ```

### 3. Build Debug APK & Run Unit Tests

- **Windows (PowerShell / CMD):**
  ```powershell
  .\gradlew.bat assembleDebug testDebugUnitTest
  ```
- **macOS / Linux:**
  ```bash
  ./gradlew assembleDebug testDebugUnitTest
  ```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### 4. Install & Launch on an Android Device

Enable **Developer options** and either **USB debugging** or **Wireless debugging** on your phone, then run:

```bash
# If using Wireless debugging (replace IP:PORT with your device's values)
adb connect <PHONE_IP>:<PORT>

# Install the debug APK
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Launch the app
adb shell am start -n com.cloud.filemanager/com.glarry.filemanager.MainActivity
```

*(Or simply click **Run** in Android Studio.)*

---

## Google Drive API & OAuth 2.0 Setup

Local file management works immediately without any Google Cloud configuration. To enable **Google Drive sign-in, sync, backup, and Share-to-Drive**, configure an Android OAuth client in Google Cloud Console:

### 1. Create a Google Cloud Project & Enable Drive API

1. Open [Google Cloud Console](https://console.cloud.google.com/).
2. Create or select a project.
3. Go to **APIs & Services → Library**, search for **Google Drive API**, and click **Enable**.

### 2. Configure the OAuth Consent Screen

1. Go to **Google Auth Platform** (or **APIs & Services → OAuth consent screen**).
2. Configure the app name (`CLOUD`), support email, and audience (**External** for personal Google accounts).
3. Under **Data Access / Scopes**, add:
   ```text
   https://www.googleapis.com/auth/drive
   ```
4. If the app is in **Testing** mode, add your Google email address under **Test users**.

### 3. Get Your Signing Key SHA-1 Fingerprint

Use the SHA-1 of the exact keystore that signs the APK you install.

**Debug keystore:**

- **Windows (PowerShell):**
  ```powershell
  keytool -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
  ```
- **macOS / Linux:**
  ```bash
  keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
  ```

**Or verify directly from a built APK:**

```bash
apksigner verify --print-certs app/build/outputs/apk/debug/app-debug.apk
```

Copy the **SHA-1** fingerprint value.

### 4. Create the Android OAuth Client ID

1. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**.
2. Select **Application type: Android**.
3. Set:
   - **Package name:** `com.cloud.filemanager`
   - **SHA-1 certificate fingerprint:** the SHA-1 copied from Step 3
4. Click **Create**.

> No `google-services.json` or client secret needs to be embedded in this app. Google Play Services Auth matches the app's package name and signing SHA-1 directly. If you build a **release** APK/AAB later, add another Android OAuth client (or update the SHA-1) for your release keystore.

---

## Release Signing Setup

Debug builds work out of the box. Release builds require a real signing keystore enforced by the `validateReleaseSigning` Gradle task.

1. Generate a keystore (keep it private and never commit it):
   ```bash
   keytool -genkeypair -v -keystore cloud-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias cloud
   ```
2. Copy `keystore.properties.example` to `keystore.properties` (already in `.gitignore`) and fill in your credentials:
   ```properties
   storeFile=path/to/cloud-release.jks
   storePassword=your-store-password
   keyAlias=cloud
   keyPassword=your-key-password
   ```
3. Register the release keystore's SHA-1 in Google Cloud Console (see above).
4. Build the release APK or AAB:
   ```bash
   ./gradlew assembleRelease
   # or
   ./gradlew bundleRelease
   ```

---

## Verification & Testing

- **Unit tests** (`34` tests across backup rules, file operations, fault injection, progress formatting, trash journal, verified stream copying, and ZIP safety):
  ```bash
  ./gradlew testDebugUnitTest
  ```
- **Room migration tests** (requires a connected device or emulator):
  ```bash
  ./gradlew connectedDebugAndroidTest
  ```

---

## Project Structure

```text
app/src/main/java/com/glarry/filemanager/
├── GlarryApp.kt                # Application setup, Coil ImageLoader, periodic trash cleanup
├── MainActivity.kt             # Splash, onboarding, permissions, navigation host
├── core/
│   ├── common/                 # File actions, formatters, path utilities
│   ├── design/                 # Color palettes, theme, typography, motion, shared UI
│   ├── navigation/             # Bottom bar routes
│   ├── network/                # Connectivity monitor
│   ├── permissions/            # Storage & media permission helpers
│   └── preferences/            # App preferences
├── data/
│   ├── apps/                   # Installed apps & APK provider
│   ├── backup/                 # Phone backup rules, receipts, WorkManager worker
│   ├── drive/                  # Google Drive Auth, sync, provider, offline previews
│   ├── local/                  # Local/SAF storage, Room DB, Trash manager & journal
│   ├── repository/             # Unified file repository
│   └── transfer/               # Persistent transfer queue & Share-to-Drive service
├── domain/
│   ├── model/                  # Domain models & enums
│   ├── operations/             # Clipboard, verified file copy/move operations
│   └── usecase/                # Project detector, duplicate scanner, ZIP inspector
└── feature/                    # Compose screens & ViewModels (splash, onboarding, home,
                                # gallery, files, drives, projects, apps, category,
                                # transfers, trash, preview, share, settings)
```

---

## License / Notes

- Keep `local.properties`, `keystore.properties`, `*.jks`, and `*.keystore` out of version control (already excluded in `.gitignore`).
- The codebase keeps the internal Kotlin package/namespace `com.glarry.filemanager` for compatibility while shipping with app name `CLOUD` and Android `applicationId` `com.cloud.filemanager`.
