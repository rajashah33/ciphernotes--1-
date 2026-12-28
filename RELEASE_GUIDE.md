# CipherNotes Release Guide

## Package

- Application ID: `com.aistudio.ciphernotes.vdfbax`
- Release keystore: `ciphernotes-release.jks`
- Key alias: `upload`
- JKS validity: 10,000 days

The keystore and passwords must be kept and backed up securely. Losing them means APK updates signed with this key cannot be installed over existing installations.

## Repository Safety

The following patterns are ignored by Git:

```gitignore
*.jks
*.keystore
```

Do not commit:

- The JKS file
- Keystore passwords
- Key passwords
- `keystore.properties` containing passwords

Keep an encrypted backup of `ciphernotes-release.jks` and store both passwords in a password manager.

## Debug APK

Build and install a development APK:

```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

The debug APK is signed automatically with the Android debug keystore.

## Release APK

Set the keystore environment variables in the current PowerShell session:

```powershell
$env:KEYSTORE_PATH = "$PWD\ciphernotes-release.jks"
$env:STORE_PASSWORD = "keystore-password"
$env:KEY_PASSWORD = "key-password"
```

Use the actual password values. Both variables must be set for every new terminal session.

Build the release APK:

```powershell
.\gradlew.bat assembleRelease
```

The output is:

```text
app\build\outputs\apk\release\app-release.apk
```

Install it on a connected device:

```powershell
adb install -r app\build\outputs\apk\release\app-release.apk
```

## Future Updates

Reuse the same JKS file and the `upload` key alias for every future APK update.

Before building an update, increment `versionCode` and preferably `versionName` in `app/build.gradle.kts`.

Example:

```kotlin
versionCode = 2
versionName = "1.1"
```

Keep the package name unchanged:

```kotlin
applicationId = "com.aistudio.ciphernotes.vdfbax"
```

Changing the package name or signing certificate requires installing as a separate or replacement app.

## Replacing the Signing Certificate

If a new JKS or a different key is used for an APK update, Android will reject the update as a signature mismatch.

Uninstall and reinstall only when data migration is not required:

```powershell
adb uninstall com.aistudio.ciphernotes.vdfbax
adb install app\build\outputs\apk\release\app-release.apk
```

Uninstalling removes the app's local data.

## View the Keystore Certificate

Verify the JKS and certificate details:

```powershell
keytool -list -v `
  -keystore ciphernotes-release.jks `
  -alias upload
```

Enter the keystore password when prompted. Retain the certificate SHA-1 or SHA-256 fingerprint if the app is later configured with Google OAuth or another signing-dependent service.
