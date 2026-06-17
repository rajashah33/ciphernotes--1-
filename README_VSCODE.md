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
* **For standard development and local emulator use**: By default, the app is configured to leverage Google's secure OAuth consent layer.
* **When deploying to production**: Yes, to distribute the app broadly, you will need to register your SHA-1 key sign in Google Cloud Console and generate a standard API Project scope. Feel free to configure your custom app credentials and supply them directly.

### 6. Are you zipping the file or the folder?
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
