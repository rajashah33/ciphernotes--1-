# 🛡️ CipherNotes - Local VS Code Execution & Architecture Manual

This guide describes how to open, build, and run the **CipherNotes** application directly from **VS Code (Visual Studio Code)** onto your physical Android device or emulator. It also contains answers describing the cryptographic and synchronization architecture of the application.

---

## 🚀 How to Run CipherNotes in VS Code

### Step 1: Exporting & Prerequisites
1. Export this project as a ZIP archive from the **Google AI Studio** applet settings or download the files.
2. Unzip the project folder onto your local machine.
3. Make sure you have the **Java Development Kit (JDK) 17** installed on your system.
4. Install **Visual Studio Code (VS Code)**.

### Step 2: Set Up VS Code Extensions
Open VS Code and install the following recommended extensions:
* **Extension Pack for Java** (Microsoft) — Provides full coding assistance and Gradle integration.
* **Kotlin** (fwcd) — Provides syntax highlighting, auto-completions, and linting for your Kotlin source files.
* **Gradle for Java** (Microsoft) — Adds a rich sidebar outlining all gradle build tasks.

### Step 3: Connect Your Android Device
To run the application directly onto your mechanical/physical device:
1. **Enable Developer Options & USB Debugging**:
   * Navigate to `Settings` -> `About phone` on your Android device.
   * Tap `Build number` **7 times** until dev mode is unlocked.
   * Go back, enter `Developer Options`, and enable **USB Debugging**.
2. **Connect via USB**:
   * Plug your device into your computer with a USB cable.
   * Accept the authorization prompt on your handset screen: *"Allow USB Debugging?"*.
3. **Verify Connection**:
   * Open your local terminal and type:
     ```bash
     adb devices
     ```
   * Your phone's serial key should appear in the terminal list as `device`.

### Step 4: Run the Automated Deploy Pipeline (One Click!)
We have pre-configured a VS Code task execution profile inside `.vscode/tasks.json` and `.vscode/launch.json`. 
1. Open the project root folder inside VS Code.
2. Press **`F5`** (or go to *Run and Debug* tab on the left sidebar, and click the green play button **"Build, Deploy & Launch App"**).
3. VS Code will automatically chain the following actions together:
   * **Task 1 (`Gradle: Install App on Device`)**: Compiles and deploys the developer build using `./gradlew installDebug`.
   * **Task 2 (`ADB: Launch Activity`)**: Fires a remote intent to launch the secure activity directly on your mobile screen using the command: `adb shell am start -n com.aistudio.ciphernotes.vdfbax/com.example.MainActivity`.

### Manual Build alternative (Using internal Terminal):
If you prefer running commands manually, open the integrated terminal in VS Code and type:
```bash
./gradlew installDebug && adb shell am start -n com.aistudio.ciphernotes.vdfbax/com.example.MainActivity
```
*(On Windows CMD/PowerShell, replace `./gradlew` with `gradlew.bat`)*

---

## ⚠️ Troubleshooting Local Setup Errors

### 1. Error: `no main manifest attribute, in ... gradle-wrapper.jar`
* **Why this happens**: This occurs if you attempt to launch or run the `.jar` file directly using `java -jar gradle-wrapper.jar`. 
* **The Solution**: **Do not run the `.jar` archive directly!** 
  * The `gradle-wrapper.jar` is a background helper library. It is designed to be executed only by calling the build scripts located in the root folder of the project.
  * In the Command Prompt or PowerShell at the **root directory** of your project (e.g. `C:\Users\Raja\Downloads\ciphernotes\`), run:
    ```cmd
    gradlew.bat assembleDebug
    ```
    or in VS Code, simply press **`F5`** to launch the automated build task, which calls this script for you correctly.

### 2. Supported SDK Configurations (Downgraded to Android 14 / API 34)
* **What we did**: Because you have Android SDK Platforms **33 and 34** installed on your PC, we have changed the `compileSdk` and `targetSdk` configurations in `app/build.gradle.kts` to target **API 34** directly.
* **How we did it**: We downgraded the specific dependency versions (e.g., `androidx.core:core-ktx` and `androidx.activity:activity-compose`) inside the version catalog (`gradle/libs.versions.toml`) to their corresponding stable releases that support compiling under Android SDK Platform 34.
* **The Result**: You do not have to download SDK 36! The project will load, build, and deploy locally using your existing, offline **Android SDK Platform 34** immediately.

---

## 🔒 Deep Dive: Cryptographic & Architecture FAQs

### 1. How are you encrypting and decrypting files?
* **Algorithm**: Standard **AES-256** (Advanced Encryption Standard with a 256-bit key length).
* **Underlying Engine**: We utilize **Zip4j** to manage the compression and encryption process. Inside `NoteRepository.kt`:
  * Every stream or document draft is encoded into a high-security ZIP archive.
  * We configure a custom `ZipParameters` scheme specifying:
    ```kotlin
    isEncryptFiles = true
    encryptionMethod = EncryptionMethod.AES
    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
    ```
  * During decryption, `ZipFile` queries the password dynamically and processes the extraction using stream copy pipelines so that raw files are never stored in plain-text over storage permanently.

### 2. What is the Flow of Save?
```
[User Types Content] ➔ [Click "Save"]
                       │
                       ▼ (Runs in IO Coroutine Scope)
[Create transient SQLite record with identifier & title status "isSynced = false"]
                       │
                       ▼ 
[Generate ZipFile container at: /data/user/0/com.aistudio.ciphernotes.vdfbax/no_backup/secure_notes/id.zip]
                       │
                       ▼
[Write content stream to internal encrypted payload using the Master Pin as AES keys]
                       │
                       ▼ (If Google Drive is connected)
[Perform asynchronous background sync upload to standard Google App folder]
```

### 3. How is the Master Password stored?
* To achieve an ultra-secure local architecture, the **Master Pin/Password is NOT saved anywhere in clear text**.
* **Key Derivation (PBKDF2)**: Instead, We store a high-entropy **HMAC-SHA256 fingerprint hash** of your master password inside Google's standard security vault: `EncryptedSharedPreferences`.
* **Zero-Knowledge verification**: When you enter your password on the AuthScreen:
  * We compute the salted hash of your entry and compare it against the value stored in the hardware-backed keystore vault.
  * If it matches, the password is temporarily cached in transient memory (`StateFlow` inside the active JVM memory pool) to support session editing, and discarded entirely when the app is closed or locked. No hard disk signature exists!

### 4. Which Editor is used?
* We use a highly responsive, custom-crafted **Jetpack Compose Text Editor** built using standard Compose structures (`OutlinedTextField` with a dedicated `VisualTransformation` engine).
* It includes features built completely in Kotlin Compose:
  * Dynamic word and character counting indicators.
  * Real-time **Visual Text Search & Highlight** engine using standard annotated styles.
  * Quick Font-cycler allowing you to instantly switch between dynamic Sans, Monospace, Serif, and cursive styles.

### 5. Does Google Drive syncing not require a GD Project creation/JSON?
* Google Drive authorization uses Google Play services' Android authorization flow and requests the `drive.file` scope. This app does not read an OAuth client ID from `strings.xml`, and does not use a Web OAuth client or Google Services JSON for this flow.
* Configure Google Cloud with the Android package name and signing-certificate SHA-1 for each build certificate you distribute. The Drive API must be enabled and the OAuth consent screen configured for the intended audience.

### 6. Guide: Connecting your Google Cloud Project "ZipherDrive" to the App (Debug & Release)

Create an Android OAuth client for each signing certificate used by the app. Each client is matched to the app's package name and certificate SHA-1; its client ID is not added to the app.

#### Step A: Configure your Google Cloud Project (ZipherDrive)
1. Go to the [Google Cloud Console](https://console.cloud.google.com).
2. Select your project **ZipherDrive** from the top-left project dropdown.
3. Search for **Google Drive API** and click **Enable**.
4. Navigate to **APIs & Services > OAuth consent screen**:
   * Complete the app details and configure its audience.
   * The app requests the `https://www.googleapis.com/auth/drive.file` scope. Configure the consent screen and verification requirements for that scope.
   * If the app is in Testing, add the Google accounts that will test it as test users.
5. Navigate to **APIs & Services > Credentials** and create an **OAuth client ID** with application type **Android** for each signing certificate:
   * Package name: `com.aistudio.ciphernotes.vdfbax`
   * SHA-1: the fingerprint for that build's signing certificate.
   * Create separate Android clients for debug, direct-release, or Play App Signing certificates as applicable.

---

### 7. Are you zipping the file or the folder?
* We **zip the files individually**, not folders.
* Each secure record in your SQLite database correspond directly to a single encrypted `.zip` archive on your local disk containing its exact payload (e.g., `note.txt` for textual formats, or the original custom file signature e.g., `my_photo.png` for imported external records).
* Doing so keeps the database highly structured and allows the app to perform granular synchronization operations.

### 7. What is the Flow of file Decryption & Opening?
```
[User Taps Note/File Row] ➔ [Check Cached session PIN]
                            │
                            ▼ (If missing ➔ Prompt PIN)
[Read ZIP headers & identify embedded name (e.g. note.txt vs image.jpg)]
       │
       ├─► (If "note.txt") ➔ [Extract text payload directly to active State memory & open Editor]
       │
       └─► (If other file) ➔ [Extract payload into Cache folder: cache/decrypted_shares/filename]
                              │
                              ▼
                           [Resolve secure FileProvider Uri: content://com.example.fileprovider/...]
                              │
                              ▼
                           [Launch Android Intent.ACTION_VIEW requesting system-default application launcher]
```

---

## 🛠️ Self-Contained Verification

To check if everything compiled correctly and is ready to be loaded inside VS Code, we run standard verification checks. Enjoy secure note management locally!
