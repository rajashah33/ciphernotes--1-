package com.example.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class NotesViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        const val MAX_HISTORY_ENTRIES = 50
        const val MAX_HISTORY_CHARACTERS = 1_000_000
    }

    private val db = AppDatabase.getDatabase(application)
    private val securityManager = SecurityManager(application)
    private val syncManager = GoogleDriveSyncManager(application, securityManager)
    val repository = NoteRepository(application, db.noteDao(), syncManager, securityManager)
    val localNotesDirectoryPath: String
        get() = repository.localNotesDirectoryPath
    private val _hasSharedStorageAccess = MutableStateFlow(repository.hasSharedStorageAccess())
    val hasSharedStorageAccess: StateFlow<Boolean> = _hasSharedStorageAccess.asStateFlow()

    // Lock/Unlock State
    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    // Configuration Check flows
    private val _hasPinSet = MutableStateFlow(securityManager.hasPin())
    val hasPinSet: StateFlow<Boolean> = _hasPinSet.asStateFlow()

    private val _hasMasterPinCached = MutableStateFlow<String?>(securityManager.getMasterPassword())
    val masterPasswordCached: StateFlow<String?> = _hasMasterPinCached.asStateFlow()

    private val _isBiometricEnabled = MutableStateFlow(securityManager.isBiometricEnabled())
    val isBiometricEnabled: StateFlow<Boolean> = _isBiometricEnabled.asStateFlow()

    // Preferences
    private val _isDarkMode = MutableStateFlow(true) // defaults to dark mode
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val editorPreferences = application.getSharedPreferences("editor_preferences", Context.MODE_PRIVATE)
    private val _editorFontSize = MutableStateFlow(
        editorPreferences.getFloat("font_size_sp", 16f).coerceIn(12f, 32f)
    )
    val editorFontSize: StateFlow<Float> = _editorFontSize.asStateFlow()

    private val _showLineNumbers = MutableStateFlow(
        editorPreferences.getBoolean("show_line_numbers", false)
    )
    val showLineNumbers: StateFlow<Boolean> = _showLineNumbers.asStateFlow()

    private val _wordWrapEnabled = MutableStateFlow(
        editorPreferences.getBoolean("word_wrap_enabled", true)
    )
    val wordWrapEnabled: StateFlow<Boolean> = _wordWrapEnabled.asStateFlow()

    private val undoHistory = ArrayDeque<String>()
    private val redoHistory = ArrayDeque<String>()
    private val _canUndoContent = MutableStateFlow(false)
    val canUndoContent: StateFlow<Boolean> = _canUndoContent.asStateFlow()
    private val _canRedoContent = MutableStateFlow(false)
    val canRedoContent: StateFlow<Boolean> = _canRedoContent.asStateFlow()

    // GDrive integration Status
    private val _isGoogleDriveConnected = MutableStateFlow(securityManager.hasDriveAccess())
    val isGoogleDriveConnected: StateFlow<Boolean> = _isGoogleDriveConnected.asStateFlow()
    private val _googleDriveAccountEmail =
        MutableStateFlow(securityManager.getDriveAccountEmail())
    val googleDriveAccountEmail: StateFlow<String?> = _googleDriveAccountEmail.asStateFlow()
    val googleDriveBackupPath: String
        get() = syncManager.driveBackupPath

    // Search and Notes Lists
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedNote = MutableStateFlow<NoteEntity?>(null)
    val selectedNote: StateFlow<NoteEntity?> = _selectedNote.asStateFlow()

    private val _noteContentState = MutableStateFlow("")
    val noteContentState: StateFlow<String> = _noteContentState.asStateFlow()

    // UI Status / Message flow
    private val _statusMessage = MutableSharedFlow<String>()
    val statusMessage: SharedFlow<String> = _statusMessage.asSharedFlow()

    // GD Upload Banners
    val googleDriveUploadBanner: SharedFlow<String> = repository.uploadEvents

    // Dynamic search filtering
    val notesList: StateFlow<List<NoteEntity>> = combine(
        repository.allNotes,
        _searchQuery
    ) { notes, query ->
        if (query.isBlank()) {
            notes
        } else {
            notes.filter { it.title.contains(query, ignoreCase = true) }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    init {
        // Automatically check if PIN has changed or biometrics toggled
        viewModelScope.launch {
            _hasPinSet.value = securityManager.hasPin()
            _isGoogleDriveConnected.value = securityManager.hasDriveAccess()
            if (securityManager.hasDriveAccess()) {
                if (securityManager.getDriveAccessToken() == "sandbox_token") {
                    if (securityManager.getDriveAccountEmail().isNullOrBlank()) {
                        securityManager.saveDriveAccountEmail("Demo Backup Account")
                        _googleDriveAccountEmail.value = "Demo Backup Account"
                    }
                } else if (securityManager.getDriveAccountEmail().isNullOrBlank()) {
                    syncManager.fetchConnectedAccountEmail { email ->
                        if (email != null) {
                            _googleDriveAccountEmail.value = email
                        }
                    }
                }
            }
        }
        if (_hasSharedStorageAccess.value) {
            moveLocalFilesToSharedStorage()
        }
    }

    fun moveLocalFilesToSharedStorage() {
        _hasSharedStorageAccess.value = repository.hasSharedStorageAccess()
        if (!_hasSharedStorageAccess.value) {
            viewModelScope.launch {
                _statusMessage.emit("Allow Manage all files access to use the accessible local folder.")
            }
            return
        }

        viewModelScope.launch {
            try {
                val movedCount = repository.moveNotesToSharedStorage()
                _statusMessage.emit(
                    if (movedCount == 0) {
                        "Accessible local folder is ready: ${repository.localNotesDirectoryPath}"
                    } else {
                        "Moved $movedCount encrypted file(s) to ${repository.localNotesDirectoryPath}"
                    }
                )
            } catch (e: Exception) {
                Log.e("NotesViewModel", "Failed moving encrypted notes to shared storage", e)
                _statusMessage.emit(e.message ?: "Could not move encrypted files to shared storage.")
            }
        }
    }

    // Lock Actions
    fun lockApp() {
        _isUnlocked.value = false
        // Purge sensitive in-memory cached values on lock
        _noteContentState.value = ""
        _selectedNote.value = null
        clearEditHistory()
    }

    fun unlockAppWithPin(pin: String): Boolean {
        if (securityManager.verifyPin(pin)) {
            _isUnlocked.value = true
            return true
        }
        return false
    }

    fun setAppPin(pin: String): Boolean {
        val success = securityManager.setPin(pin)
        if (success) {
            _hasPinSet.value = true
        }
        return success
    }

    fun hasMasterPasswordSet(): Boolean {
        return securityManager.hasMasterPassword()
    }

    // Set Master credentials
    fun configureMasterPassword(password: String) {
        securityManager.setMasterPassword(password)
        _hasMasterPinCached.value = password
    }

    fun verifyMasterPassword(password: String): Boolean {
        val isCorrect = securityManager.verifyMasterPassword(password)
        if (isCorrect) {
            _hasMasterPinCached.value = password
        }
        return isCorrect
    }

    fun clearMasterPassword() {
        securityManager.clearMasterPassword()
        _hasMasterPinCached.value = null
    }

    // Themes & editor preferences
    fun toggleDarkMode() {
        _isDarkMode.value = !_isDarkMode.value
    }

    fun adjustEditorFontSize(delta: Float) {
        val newSize = (_editorFontSize.value + delta).coerceIn(12f, 32f)
        _editorFontSize.value = newSize
        editorPreferences.edit().putFloat("font_size_sp", newSize).apply()
    }

    fun setShowLineNumbers(show: Boolean) {
        _showLineNumbers.value = show
        editorPreferences.edit().putBoolean("show_line_numbers", show).apply()
    }

    fun setWordWrapEnabled(enabled: Boolean) {
        _wordWrapEnabled.value = enabled
        editorPreferences.edit().putBoolean("word_wrap_enabled", enabled).apply()
    }

    private fun addToHistory(history: ArrayDeque<String>, content: String) {
        if (content.length > MAX_HISTORY_CHARACTERS) return
        history.addLast(content)
        while (
            history.size > MAX_HISTORY_ENTRIES ||
            history.sumOf { it.length } > MAX_HISTORY_CHARACTERS
        ) {
            history.removeFirst()
        }
    }

    private fun updateHistoryAvailability() {
        _canUndoContent.value = undoHistory.isNotEmpty()
        _canRedoContent.value = redoHistory.isNotEmpty()
    }

    private fun clearEditHistory() {
        undoHistory.clear()
        redoHistory.clear()
        updateHistoryAvailability()
    }

    fun undoNoteContent(): String? {
        if (undoHistory.isEmpty()) return null
        addToHistory(redoHistory, _noteContentState.value)
        _noteContentState.value = undoHistory.removeLast()
        updateHistoryAvailability()
        return _noteContentState.value
    }

    fun redoNoteContent(): String? {
        if (redoHistory.isEmpty()) return null
        addToHistory(undoHistory, _noteContentState.value)
        _noteContentState.value = redoHistory.removeLast()
        updateHistoryAvailability()
        return _noteContentState.value
    }

    // Sync Actions
    fun connectGoogleDrive(code: String) {
        viewModelScope.launch {
            _statusMessage.emit("Use the browser authorization flow to connect Google Drive.")
        }
    }

    fun startGoogleDriveAuthorization(
        activity: Activity,
        launcher: ActivityResultLauncher<IntentSenderRequest>
    ) {
        syncManager.startAuthorization(activity, launcher) { success ->
            handleGoogleDriveAuthorizationResult(success)
        }
    }

    fun handleGoogleDriveAuthorizationResult(success: Boolean) {
        if (success) {
            _googleDriveAccountEmail.value = securityManager.getDriveAccountEmail()
            _isGoogleDriveConnected.value = true
            viewModelScope.launch {
                _statusMessage.emit("Google Drive synced successfully!")
            }
            runDriveSync()
        } else {
            viewModelScope.launch {
                _statusMessage.emit("Failed to authorize Google Drive.")
            }
        }
    }

    fun handleGoogleDriveAuthorizationResult(resultCode: Int, intent: Intent?) {
        syncManager.handleAuthorizationResult(resultCode, intent) { success ->
            handleGoogleDriveAuthorizationResult(success)
        }
    }

    fun enableSandboxMode() {
        syncManager.isSandboxMode = true
        securityManager.saveDriveAccountEmail("Demo Backup Account")
        _googleDriveAccountEmail.value = "Demo Backup Account"
        _isGoogleDriveConnected.value = true
        viewModelScope.launch {
            _statusMessage.emit("Demo Backup Account enabled correctly!")
            runDriveSync()
        }
    }

    fun disconnectGoogleDrive() {
        securityManager.clearDriveTokens()
        _googleDriveAccountEmail.value = null
        _isGoogleDriveConnected.value = false
        viewModelScope.launch {
            _statusMessage.emit("Google Drive disconnected.")
        }
    }

    fun runDriveSync() {
        val masterPwd = _hasMasterPinCached.value
        if (masterPwd == null) {
            viewModelScope.launch {
                _statusMessage.emit("Please unlock or set your Master Password to sync.")
            }
            return
        }

        viewModelScope.launch {
            _statusMessage.emit("Syncing with Google Drive...")
            when (val result = repository.syncWithGoogleDrive(masterPwd)) {
                is SyncResult.Success -> {
                    _statusMessage.emit("Sync complete! Uploaded: ${result.uploaded}, Downloaded: ${result.downloaded}")
                }
                is SyncResult.Error -> {
                    _statusMessage.emit(result.message)
                }
            }
        }
    }

    // Note Editor Operations
    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun createNewNote() {
        clearEditHistory()
        _selectedNote.value = null
        _noteContentState.value = ""
    }

    fun selectNote(note: NoteEntity) {
        val masterPwd = _hasMasterPinCached.value
        if (masterPwd == null) {
            viewModelScope.launch {
                _statusMessage.emit("Master Password required to decrypt.")
            }
            return
        }

        viewModelScope.launch {
            try {
                val content = repository.loadNoteContent(note, masterPwd)
                clearEditHistory()
                _selectedNote.value = note
                _noteContentState.value = content
            } catch (e: Exception) {
                _statusMessage.emit(e.message ?: "Failed to open document")
            }
        }
    }

    fun updateNoteContent(content: String) {
        val previousContent = _noteContentState.value
        if (content == previousContent) return
        addToHistory(undoHistory, previousContent)
        redoHistory.clear()
        _noteContentState.value = content
        updateHistoryAvailability()
    }

    fun saveActiveNote(title: String, content: String, onComplete: (Boolean) -> Unit = {}) {
        val masterPwd = _hasMasterPinCached.value
        if (masterPwd == null) {
            viewModelScope.launch {
                _statusMessage.emit("Set or enter your Master Password prior to encrypting.")
                onComplete(false)
            }
            return
        }

        if (title.isBlank()) {
            viewModelScope.launch {
                _statusMessage.emit("Title cannot be empty.")
                onComplete(false)
            }
            return
        }

        viewModelScope.launch {
            try {
                val note = repository.saveNote(
                    _selectedNote.value?.id,
                    title,
                    content,
                    masterPwd
                )
                _selectedNote.value = note
                _statusMessage.emit("Note encrypted and saved successfully!")
                onComplete(true)
            } catch (e: Exception) {
                _statusMessage.emit("Encryption Save failed!")
                onComplete(false)
            }
        }
    }

    fun deleteNote(note: NoteEntity, deleteFromCloud: Boolean, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            try {
                repository.deleteNote(note, deleteFromCloud)
                if (_selectedNote.value?.id == note.id) {
                    clearEditHistory()
                    _selectedNote.value = null
                    _noteContentState.value = ""
                }
                _statusMessage.emit(
                    if (deleteFromCloud) "Deleted from this device and Google Drive."
                    else "Deleted locally. The Drive backup remains and may return after syncing."
                )
                onComplete(true)
            } catch (exception: Exception) {
                Log.e("NotesViewModel", "Note deletion failed", exception)
                _statusMessage.emit(exception.message ?: "Failed to delete note.")
                onComplete(false)
            }
        }
    }

    // Import a custom file, encrypting it with the current Master Password
    fun importCustomFile(uri: android.net.Uri, displayName: String) {
        val masterPwd = _hasMasterPinCached.value
        if (masterPwd == null) {
            viewModelScope.launch {
                _statusMessage.emit("Unlock or set your Master Password before importing files.")
            }
            return
        }

        val contentResolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            try {
                contentResolver.openInputStream(uri)?.use { inputStream ->
                    val note = repository.saveCustomFile(
                        noteId = null,
                        title = displayName,
                        inputStream = inputStream,
                        originalFileName = displayName,
                        masterPassword = masterPwd
                    )
                    _statusMessage.emit("Securely encrypted file: '$displayName'")
                    runDriveSync()
                } ?: run {
                    _statusMessage.emit("Unable to open selected file stream.")
                }
            } catch (e: Exception) {
                Log.e("NotesViewModel", "Import custom file failed", e)
                _statusMessage.emit("Failed to import & encrypt file: ${e.message}")
            }
        }
    }

    // Determine lock type and open in Text Editor or external launcher
    fun selectNoteOrFile(
        note: NoteEntity,
        onOpenTextEditor: () -> Unit,
        onOpenExternalFile: (java.io.File) -> Unit
    ) {
        val masterPwd = _hasMasterPinCached.value
        if (masterPwd == null) {
            viewModelScope.launch {
                _statusMessage.emit("Master Password required to decrypt.")
            }
            return
        }

        viewModelScope.launch {
            try {
                val innerFileName = repository.getZipInnerFileName(note, masterPwd)
                if (innerFileName == "note.txt") {
                    val content = repository.loadNoteContent(note, masterPwd)
                    clearEditHistory()
                    _selectedNote.value = note
                    _noteContentState.value = content
                    onOpenTextEditor()
                } else if (innerFileName != null) {
                    val file = repository.extractCustomFile(note, masterPwd)
                    onOpenExternalFile(file)
                } else {
                    _statusMessage.emit("Encrypted ZIP archive is empty or invalid.")
                }
            } catch (e: Exception) {
                _statusMessage.emit(e.message ?: "Failed to decrypt secure file.")
            }
        }
    }
}
