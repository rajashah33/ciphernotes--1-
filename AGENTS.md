# CipherNotes Agent Guide

## Project Summary

CipherNotes is a native Android application written in Kotlin and Jetpack Compose. The app provides encrypted offline notes and optional Google Drive synchronization.

- Root project name: `zipher2.0`
- Android namespace: `com.example`
- Application ID: `com.aistudio.ciphernotes.vdfbax`
- Minimum SDK: 24
- Target SDK: 34
- Debug package and release package are the same application ID

## Main Areas

- `app/src/main/java/com/example/MainActivity.kt`: app entry point and Compose/navigation host
- `app/src/main/java/com/example/ui/`: screens and shared `NotesViewModel`
- `app/src/main/java/com/example/ui/onboarding/`: Google Drive authorization onboarding
- `app/src/main/java/com/example/data/GoogleDriveSyncManager.kt`: Google OAuth, Drive API, upload, download, and sync logic
- `app/src/main/java/com/example/data/SecurityManager.kt`: PIN, biometric, and encrypted preference handling
- `app/src/main/java/com/example/data/AppDatabase.kt`: Room database setup
- `app/src/main/java/com/example/data/NoteRepository.kt`: note persistence abstraction
- `app/src/main/res/`: Android resources and OAuth client ID string

## Build and Run

Build the debug APK:

```powershell
.\gradlew.bat assembleDebug
```

Install it on a connected device:

```powershell
.\gradlew.bat installDebug
```

Launch the app:

```powershell
adb shell am start -n com.aistudio.ciphernotes.vdfbax/com.example.MainActivity
```

A current VS Code device workflow is also defined in `.vscode/tasks.json`:

- Gradle: Build Debug APK
- Gradle: Install App on Device
- ADB: Launch Activity
- VS Code: Build & Run on Device

## Release Signing

The release signing configuration is in `app/build.gradle.kts`.

It expects:

- Keystore path: `ciphernotes-release.jks` in the project root by default
- Key alias: `upload`
- Environment variable: `KEYSTORE_PATH`
- Environment variable: `STORE_PASSWORD`
- Environment variable: `KEY_PASSWORD`

Set signing values in the current PowerShell session:

```powershell
$env:KEYSTORE_PATH = "$PWD\ciphernotes-release.jks"
$env:STORE_PASSWORD = "keystore-password"
$env:KEY_PASSWORD = "key-password"
```

Build and install a release APK:

```powershell
.\gradlew.bat assembleRelease
adb install -r app\build\outputs\apk\release\app-release.apk
```

The JKS file and passwords must not be committed. `.gitignore` excludes `*.jks` and `*.keystore`. Keep an encrypted backup and the passwords in a password manager.

## Google OAuth and Drive

Google Drive authorization uses Android's Google Identity authorization flow and requests the `drive.file` scope. The matching Android OAuth client is configured in Google Cloud using the app package name and signing certificate SHA-1; no client ID resource is read by this flow.

Before changing OAuth code:

1. Verify the Android OAuth client exists in the same Google Cloud project as the enabled Drive API.
2. Verify the Android OAuth client has the correct package name and SHA-1 certificate fingerprint for the build being tested.
3. Keep the requested Drive scope and consent-screen configuration consistent.
4. Do not add fallback OAuth client IDs silently.
5. Android OAuth clients are signing-certificate dependent.

The Google Drive implementation is in `GoogleDriveSyncManager.kt`. It uses the `https://www.googleapis.com/auth/drive.file` scope, stores tokens through `SecurityManager`, and supports a local sandbox mode.

## Android Device Testing

Verify a device is connected:

```powershell
adb devices -l
```

For signature mismatch updates:

```powershell
adb uninstall com.aistudio.ciphernotes.vdfbax
adb install app\build\outputs\apk\release\app-release.apk
```

Uninstalling removes local app data.

## Agent Rules

- Prefer small, focused changes.
- Preserve the application ID and signing certificate across updates.
- Do not commit keystores, API keys, OAuth secrets, passwords, or generated APKs.
- Run `assembleDebug` or the narrowest relevant build task after edits.
- The app is primarily for personal/direct APK distribution; Play Store signing setup is not required unless publishing is added later.
- When investigating OAuth, distinguish between a deleted client, wrong client ID, wrong package/SHA-1 pairing, redirect mismatch, and test-user configuration.

## Detailed Release Documentation

See `RELEASE_GUIDE.md` for release builds, future updates, keystore recovery considerations, and signing verification.
