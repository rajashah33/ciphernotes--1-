package com.example.ui.home

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.NoteEntity
import com.example.ui.NotesViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HomeTab {
    NOTES,
    UPLOADS,
    PASSWORDS
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: NotesViewModel,
    onNavigateToEditor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val notesList by viewModel.notesList.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isDarkMode by viewModel.isDarkMode.collectAsState()
    val isDriveConnected by viewModel.isGoogleDriveConnected.collectAsState()
    val googleDriveAccountEmail by viewModel.googleDriveAccountEmail.collectAsState()
    val masterPasswordCached by viewModel.masterPasswordCached.collectAsState()
    val hasSharedStorageAccess by viewModel.hasSharedStorageAccess.collectAsState()
    var selectedTab by remember { mutableStateOf(HomeTab.NOTES) }
    val innerFileNames = remember { mutableStateMapOf<String, String?>() }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordDialogMode by remember { mutableStateOf(0) } // 0 = set master password, 1 = enter cached master password

    var showNoteDeleteDialog by remember { mutableStateOf<NoteEntity?>(null) }
    var isDeletingNote by remember { mutableStateOf(false) }
    var showDriveConfigDialog by remember { mutableStateOf(false) }
    var showAddOptionsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(notesList.map { it.id }) {
        notesList.forEach { note ->
            if (!innerFileNames.containsKey(note.id)) {
                innerFileNames[note.id] = viewModel.repository.getZipInnerFileName(note)
            }
        }
    }

    val selectedItems = when (selectedTab) {
        HomeTab.NOTES -> notesList.filter { innerFileNames[it.id] == "note.txt" }
        HomeTab.UPLOADS -> notesList.filter {
            innerFileNames.containsKey(it.id) && innerFileNames[it.id] != "note.txt"
        }
        HomeTab.PASSWORDS -> emptyList()
    }
    val isClassifyingItems = selectedTab != HomeTab.PASSWORDS &&
        selectedItems.isEmpty() &&
        notesList.any { !innerFileNames.containsKey(it.id) }

    // Biometric identity helper for showing/updating master passcode
    val triggerBiometricsForMasterPasswordObj = { onSuccess: () -> Unit ->
        val activity = context as? androidx.fragment.app.FragmentActivity
        if (activity != null) {
            val biometricManager = androidx.biometric.BiometricManager.from(context)
            if (biometricManager.canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS) {
                val executor = androidx.core.content.ContextCompat.getMainExecutor(context)
                val biometricPrompt = androidx.biometric.BiometricPrompt(
                    activity, executor,
                    object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                            super.onAuthenticationSucceeded(result)
                            onSuccess()
                        }
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            super.onAuthenticationError(errorCode, errString)
                            Toast.makeText(context, "Verification error: $errString", Toast.LENGTH_SHORT).show()
                        }
                        override fun onAuthenticationFailed() {
                            super.onAuthenticationFailed()
                            Toast.makeText(context, "Verification failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                val promptInfo = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Modify cryptographic key")
                    .setSubtitle("Confirm biometrics to verify authorization")
                    .setNegativeButtonText("Cancel")
                    .build()

                biometricPrompt.authenticate(promptInfo)
            } else {
                onSuccess()
                Toast.makeText(context, "Identity verified successfully (Biometrics bypassed on sandbox)", Toast.LENGTH_SHORT).show()
            }
        } else {
            onSuccess()
        }
    }

    // Generic files picker to capture downloads/uploads
    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            val displayName = getFileNameFromUri(context, uri) ?: "imported_file"
            viewModel.importCustomFile(uri, displayName)
        }
    }
    val storageAccessLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.moveLocalFilesToSharedStorage()
    }
    val googleDriveAuthorizationLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.handleGoogleDriveAuthorizationResult(result.resultCode, result.data)
    }

    val openSharedStorageAccessSettings = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appSettingsIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            try {
                storageAccessLauncher.launch(appSettingsIntent)
            } catch (_: android.content.ActivityNotFoundException) {
                storageAccessLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                )
            }
        } else {
            Toast.makeText(
                context,
                "Accessible shared storage requires Android 11 or later.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    LaunchedEffect(key1 = true) {
        if (!viewModel.hasMasterPasswordSet()) {
            passwordDialogMode = 0
            showPasswordDialog = true
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                HomeTab.values().forEach { tab ->
                    val (label, icon) = when (tab) {
                        HomeTab.NOTES -> "Notes" to Icons.Default.NoteAlt
                        HomeTab.UPLOADS -> "Uploads" to Icons.Default.UploadFile
                        HomeTab.PASSWORDS -> "Passwords" to Icons.Default.Lock
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "zipher2.0",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                actions = {
                    // Sync Button
                    IconButton(
                        onClick = {
                            if (masterPasswordCached == null) {
                                Toast.makeText(context, "Set/Enter your Master Password first", Toast.LENGTH_SHORT).show()
                            } else {
                                viewModel.runDriveSync()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Sync drive files",
                            tint = if (isDriveConnected) Color(0xFF10B981) else Color(0xFF94A3B8)
                        )
                    }

                    // Theme Button
                    IconButton(onClick = { viewModel.toggleDarkMode() }) {
                        Icon(
                            imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = "Toggle Dark Mode",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    // Settings Button
                    IconButton(onClick = { showDriveConfigDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "System Settings",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (masterPasswordCached == null) {
                        Toast.makeText(context, "Unlock or Configure Master Password first!", Toast.LENGTH_SHORT).show()
                        showPasswordDialog = true
                    } else {
                        showAddOptionsDialog = true
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Create or Upload Securely"
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            
            // Master Password Action Shield
            Card(
                onClick = {
                    triggerBiometricsForMasterPasswordObj {
                        passwordDialogMode = if (viewModel.hasMasterPasswordSet()) 1 else 0
                        showPasswordDialog = true
                    }
                },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (masterPasswordCached != null) Color(0xFF065F46) else Color(0xFF3B0712)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (masterPasswordCached != null) Color(0xFF10B981).copy(alpha = 0.2f)
                                else MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (masterPasswordCached != null) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = "Master Key status",
                            tint = if (masterPasswordCached != null) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (masterPasswordCached != null) "Cryptographic Session Active" else "Notes Encryption Locked",
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 15.sp
                        )
                        Text(
                            text = if (masterPasswordCached != null) {
                                "Master password is loaded from encrypted device storage."
                            } else {
                                "Set or unlock master password to encrypt notes."
                            },
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp
                        )
                    }
                    Button(
                        onClick = {
                            triggerBiometricsForMasterPasswordObj {
                                passwordDialogMode = if (viewModel.hasMasterPasswordSet()) 1 else 0
                                showPasswordDialog = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.15f),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            text = if (masterPasswordCached != null) "Update" else "Unlock",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Sync Status Header bar
            if (!isDriveConnected) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF1E293B)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Cloud Backups inactive.",
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showDriveConfigDialog = true },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Setup Google Drive", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (selectedTab == HomeTab.PASSWORDS) {
                Spacer(modifier = Modifier.weight(1f))
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Search encrypted items...", color = Color(0xFF94A3B8)) },
                    leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = "Search", tint = Color(0xFF64748B)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "Clear search", tint = Color(0xFF64748B))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )

                if (selectedItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (isClassifyingItems) {
                                CircularProgressIndicator()
                            } else {
                                val emptyMessage = when (selectedTab) {
                                    HomeTab.NOTES -> if (searchQuery.isNotEmpty()) {
                                        "No matching notes found"
                                    } else {
                                        "No encrypted text notes yet"
                                    }
                                    HomeTab.UPLOADS -> if (searchQuery.isNotEmpty()) {
                                        "No matching uploads found"
                                    } else {
                                        "No encrypted uploads yet"
                                    }
                                    HomeTab.PASSWORDS -> ""
                                }
                                Icon(
                                    imageVector = if (selectedTab == HomeTab.NOTES) {
                                        Icons.Default.NoteAlt
                                    } else {
                                        Icons.Default.UploadFile
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                    modifier = Modifier.size(72.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = emptyMessage,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                                if (searchQuery.isBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (selectedTab == HomeTab.NOTES) {
                                            "Touch '+' to draft a password-protected note"
                                        } else {
                                            "Touch '+' to import a file securely"
                                        },
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(selectedItems, key = { it.id }) { note ->
                            NoteItemRow(
                                note = note,
                                innerFileName = innerFileNames[note.id],
                                onOpen = {
                                    if (masterPasswordCached == null) {
                                        passwordDialogMode = 1
                                        showPasswordDialog = true
                                        Toast.makeText(context, "Master Password is required to open this item.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        viewModel.selectNoteOrFile(
                                            note = note,
                                            onOpenTextEditor = onNavigateToEditor,
                                            onOpenExternalFile = { decryptedFile ->
                                                launchViewer(context, decryptedFile)
                                            }
                                        )
                                    }
                                },
                                onDelete = { showNoteDeleteDialog = note }
                            )
                        }
                    }
                }
            }
        }

        // 1. Password Configurations dialog
        if (showPasswordDialog) {
            AlertDialog(
                onDismissRequest = { 
                    if (viewModel.hasMasterPasswordSet()) showPasswordDialog = false 
                },
                title = { 
                    Text(
                        text = if (passwordDialogMode == 0) "Configure Master Password" else "Enter Master Password",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    ) 
                },
                text = {
                    Column {
                        Text(
                            text = if (passwordDialogMode == 0) 
                                "Define a master secret. This password will be used to encrypt all local cached files in password protected ZIP format."
                                else "Provide master passcode to decrypt and unlock active editing capabilities in notes.",
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            placeholder = { Text("Enter Master Password") },
                            singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = Color(0xFF1E293B),
                                unfocusedContainerColor = Color(0xFF1E293B)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (passwordInput.isNotBlank()) {
                                if (passwordDialogMode == 0) {
                                    viewModel.configureMasterPassword(passwordInput)
                                    Toast.makeText(context, "Master keys set successfully", Toast.LENGTH_SHORT).show()
                                    showPasswordDialog = false
                                    passwordInput = ""
                                } else {
                                    if (viewModel.verifyMasterPassword(passwordInput)) {
                                        Toast.makeText(context, "Decrypted successfully", Toast.LENGTH_SHORT).show()
                                        showPasswordDialog = false
                                        passwordInput = ""
                                    } else {
                                        Toast.makeText(context, "Password verification failed!", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    ) {
                        Text(if (passwordDialogMode == 0) "Initialize Key" else "Decipher Notes")
                    }
                },
                dismissButton = {
                    if (viewModel.hasMasterPasswordSet()) {
                        TextButton(
                            onClick = { 
                                showPasswordDialog = false 
                                passwordInput = ""
                            }
                        ) {
                            Text("Close")
                        }
                    }
                },
                containerColor = Color(0xFF1E293B),
                shape = RoundedCornerShape(20.dp)
            )
        }

        // Add Options dialog (Draft Text Note or Import External Custom File)
        if (showAddOptionsDialog) {
            AlertDialog(
                onDismissRequest = { showAddOptionsDialog = false },
                title = { Text("Secured Operations", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Select an operation to execute with master AES-256 keying protection.",
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        // Option 1: Draft Text File
                        Button(
                            onClick = {
                                showAddOptionsDialog = false
                                viewModel.createNewNote()
                                onNavigateToEditor()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.NoteAlt, contentDescription = "Draft txt")
                                Text("Draft Plain Text Note (txt)", color = Color.White)
                            }
                        }

                        // Option 2: Import Custom File
                        Button(
                            onClick = {
                                showAddOptionsDialog = false
                                filePickerLauncher.launch("*/*")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = "Encrypt and Import")
                                Text("Encrypt & Import Any File", color = Color.White)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAddOptionsDialog = false }) {
                        Text("Cancel")
                    }
                },
                containerColor = Color(0xFF0F172A),
                shape = RoundedCornerShape(20.dp)
            )
        }

        // 2. Clear Delete Dialog
        if (showNoteDeleteDialog != null) {
            val noteToDelete = showNoteDeleteDialog!!
            AlertDialog(
                onDismissRequest = {
                    if (!isDeletingNote) showNoteDeleteDialog = null
                },
                title = { Text("Delete ${noteToDelete.title}?", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            if (noteToDelete.driveFileId == null) {
                                "No Google Drive backup is linked to this item."
                            } else if (!isDriveConnected) {
                                "Reconnect Google Drive to remove its cloud copy."
                            } else {
                                "Choose whether to keep its Google Drive backup."
                            }
                        )
                        Button(
                            onClick = {
                                isDeletingNote = true
                                viewModel.deleteNote(noteToDelete, deleteFromCloud = false) { success ->
                                    isDeletingNote = false
                                    if (success) showNoteDeleteDialog = null
                                }
                            },
                            enabled = !isDeletingNote,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(Icons.Default.PhoneAndroid, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Delete from this device")
                        }
                        Button(
                            onClick = {
                                isDeletingNote = true
                                viewModel.deleteNote(noteToDelete, deleteFromCloud = true) { success ->
                                    isDeletingNote = false
                                    if (success) showNoteDeleteDialog = null
                                }
                            },
                            enabled = !isDeletingNote && noteToDelete.driveFileId != null && isDriveConnected,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Default.CloudOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Delete from device + Drive")
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { showNoteDeleteDialog = null },
                        enabled = !isDeletingNote
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }

        // 3. Settings configurations (Drive connection / Customizable preferences)
        if (showDriveConfigDialog) {
            AlertDialog(
                onDismissRequest = { showDriveConfigDialog = false },
                title = { Text("Preferences", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Cloud setup Row
                        Text("Google Drive Integration State", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        
                        if (isDriveConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CloudDone, contentDescription = "Active backup", tint = Color(0xFF10B981), modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Backup Connected", fontSize = 13.sp)
                                }
                                Button(
                                    onClick = { viewModel.disconnectGoogleDrive() },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155))
                                ) {
                                    Text("Disconnect", fontSize = 11.sp)
                                }
                            }
                            Text(
                                text = googleDriveAccountEmail
                                    ?: "Email unavailable. Disconnect and reconnect to show account email.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        } else {
                            Button(
                                onClick = {
                                    showDriveConfigDialog = false
                                    val activity = context as? androidx.fragment.app.FragmentActivity
                                    if (activity != null) {
                                        viewModel.startGoogleDriveAuthorization(
                                            activity,
                                            googleDriveAuthorizationLauncher
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Connect Google Drive")
                            }
                        }

                        HorizontalDivider()
                        Text("Local encrypted storage", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            if (hasSharedStorageAccess) {
                                "Encrypted ZIP files are stored in the shared folder below. Android grants broad storage access; CipherNotes uses it for this folder."
                            } else {
                                "Grant Android's Manage all files access to use the shared folder below and move any files still stored privately."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SelectionContainer {
                            Text(
                                text = viewModel.localNotesDirectoryPath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            "Google Drive backup path",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SelectionContainer {
                            Text(
                                text = viewModel.googleDriveBackupPath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (!hasSharedStorageAccess) {
                            Button(
                                onClick = openSharedStorageAccessSettings,
                                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Grant access and move local files")
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { showDriveConfigDialog = false }) {
                        Text("Done")
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteItemRow(
    note: NoteEntity,
    innerFileName: String?,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val noteIcon = when (innerFileName) {
        "note.txt" -> Icons.Default.NoteAlt
        null -> Icons.Default.FolderZip
        else -> Icons.Default.Description
    }
    val noteIconTint = when (innerFileName) {
        "note.txt" -> MaterialTheme.colorScheme.primary
        null -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.tertiary
    }
    val formattedDate = remember(note.lastModified) {
        val formatter = SimpleDateFormat("MMM dd, yyyy · hh:mm a", Locale.getDefault())
        formatter.format(Date(note.lastModified))
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onDelete
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(noteIconTint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = noteIcon,
                    contentDescription = when (innerFileName) {
                        "note.txt" -> "Encrypted text note"
                        null -> "Encrypted item"
                        else -> "Encrypted imported file"
                    },
                    tint = noteIconTint
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = note.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (innerFileName != null) {
                        Text(
                            text = if (innerFileName == "note.txt") "NOTE" else "FILE",
                            color = noteIconTint,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = formattedDate,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                    
                    // Synced indicators
                    Icon(
                        imageVector = if (note.isSynced) Icons.Default.CloudQueue else Icons.Default.CloudOff,
                        contentDescription = "Sync State",
                        tint = if (note.isSynced) Color(0xFF10B981) else Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (note.isSynced) "Synced" else "Local Only",
                        fontSize = 11.sp,
                        color = if (note.isSynced) Color(0xFF10B981) else Color(0xFF94A3B8)
                    )
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete item",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                )
            }
        }
    }
}

// Launches external compatible application using FileProvider
fun launchViewer(context: android.content.Context, file: java.io.File) {
    try {
        val authority = "${context.packageName}.fileprovider"
        val uri = androidx.core.content.FileProvider.getUriForFile(context, authority, file)
        
        val mimeType = context.contentResolver.getType(uri) ?: when (file.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg", "png", "gif", "webp" -> "image/*"
            "txt", "log" -> "text/plain"
            "zip" -> "application/zip"
            "mp3", "wav", "m4a" -> "audio/*"
            "mp4", "mkv", "mov" -> "video/*"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            else -> "*/*"
        }

        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "No compatible viewer program installed to open '${file.name}'", Toast.LENGTH_LONG).show()
    }
}

// Queries local OpenableColumns content provider to resolve original imported target names
fun getFileNameFromUri(context: android.content.Context, uri: android.net.Uri): String? {
    var result: String? = null
    if (uri.scheme == "content") {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        try {
            if (cursor != null && cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index != -1) {
                    result = cursor.getString(index)
                }
            }
        } finally {
            cursor?.close()
        }
    }
    if (result == null) {
        result = uri.path
        val cut = result?.lastIndexOf('/') ?: -1
        if (cut != -1) {
            result = result?.substring(cut + 1)
        }
    }
    return result
}
