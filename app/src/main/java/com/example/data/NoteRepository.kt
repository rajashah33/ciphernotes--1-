package com.example.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File
import java.util.UUID

class NoteRepository(
    private val context: Context,
    private val noteDao: NoteDao,
    private val syncManager: GoogleDriveSyncManager,
    private val securityManager: SecurityManager
) {
    // Standard secure notes directory
    private val secureNotesDir = File(context.filesDir, "notes_secure").apply {
        if (!exists()) mkdirs()
    }

    // Hot flow of event banners for completed Google Drive uploads
    private val _uploadEvents = MutableSharedFlow<String>(extraBufferCapacity = 5)
    val uploadEvents: SharedFlow<String> = _uploadEvents.asSharedFlow()

    val allNotes: Flow<List<NoteEntity>> = noteDao.getAllNotesFlow()

    // Encrypts string note, zips it with password using Zip4J, and saves locally in filesDir
    suspend fun saveNote(
        noteId: String?,
        title: String,
        content: String,
        masterPassword: String
    ): NoteEntity = withContext(Dispatchers.IO) {
        val id = noteId ?: UUID.randomUUID().toString()
        val cleanTitle = title.trim().ifEmpty { "Untitled" }
        // Ensure name finishes with .zip
        val fileName = "$id.zip"
        val zipFile = File(secureNotesDir, fileName)

        // Delete previous if editing
        if (zipFile.exists()) {
            zipFile.delete()
        }

        // 1. Write encrypted ZIP
        try {
            val zip = ZipFile(zipFile, masterPassword.toCharArray())
            val parameters = ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                fileNameInZip = "note.txt"
            }
            // Stream content directly to zip - never written in plain text to storage!
            zip.addStream(content.byteInputStream(Charsets.UTF_8), parameters)
        } catch (e: Exception) {
            Log.e("NoteRepository", "Zip creation failed", e)
            throw e
        }

        val noteEntity = NoteEntity(
            id = id,
            title = cleanTitle,
            localFilePath = zipFile.absolutePath,
            lastModified = System.currentTimeMillis(),
            isSynced = false
        )

        // Update local database
        noteDao.insertNote(noteEntity)

        // 2. Trigger auto-upload to Google Drive
        triggerAutoUpload(noteEntity, masterPassword)

        return@withContext noteEntity
    }

    // Inspects zip entries to retrieve the filename of the inner payload
    suspend fun getZipInnerFileName(note: NoteEntity, masterPassword: String): String? = withContext(Dispatchers.IO) {
        val zipFile = File(note.localFilePath)
        if (!zipFile.exists()) return@withContext null
        try {
            val zip = ZipFile(zipFile, masterPassword.toCharArray())
            val headers = zip.fileHeaders
            if (headers.isNotEmpty()) {
                return@withContext headers[0].fileName
            }
        } catch (e: Exception) {
            Log.e("NoteRepository", "Error viewing zip headers", e)
        }
        return@withContext null
    }

    // Decrypts custom inner file and extracts it to standard sharing temporary space
    suspend fun extractCustomFile(note: NoteEntity, masterPassword: String): File = withContext(Dispatchers.IO) {
        val zipFile = File(note.localFilePath)
        if (!zipFile.exists()) {
            throw Exception("Local secure ZIP file not found!")
        }

        try {
            val zip = ZipFile(zipFile, masterPassword.toCharArray())
            if (zip.isEncrypted) {
                zip.setPassword(masterPassword.toCharArray())
            }
            val headers = zip.fileHeaders
            if (headers.isEmpty()) {
                throw Exception("ZIP is empty")
            }
            val targetHeader = headers[0] // Get the first encrypted payload
            
            val shareDir = File(context.cacheDir, "decrypted_shares").apply {
                if (!exists()) mkdirs()
            }
            // Delete previous cached extracted assets so we only keep the active file decrypted in storage
            shareDir.listFiles()?.forEach { it.delete() }
            
            val decryptedFile = File(shareDir, targetHeader.fileName)
            
            zip.getInputStream(targetHeader).use { input ->
                decryptedFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            return@withContext decryptedFile
        } catch (e: Exception) {
            Log.e("NoteRepository", "Failed to extract custom file", e)
            throw Exception("Invalid Master Password or corrupted ZIP archive.")
        }
    }

    // Encrypts and adds an external custom file stream to a secure ZIP
    suspend fun saveCustomFile(
        noteId: String?,
        title: String,
        inputStream: java.io.InputStream,
        originalFileName: String,
        masterPassword: String
    ): NoteEntity = withContext(Dispatchers.IO) {
        val id = noteId ?: UUID.randomUUID().toString()
        val zipFileName = "$id.zip"
        val zipFile = File(secureNotesDir, zipFileName)

        if (zipFile.exists()) {
            zipFile.delete()
        }

        try {
            val zip = ZipFile(zipFile, masterPassword.toCharArray())
            val parameters = ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                fileNameInZip = originalFileName
            }
            zip.addStream(inputStream, parameters)
        } catch (e: Exception) {
            Log.e("NoteRepository", "Zip creation failed for custom file", e)
            throw e
        }

        val noteEntity = NoteEntity(
            id = id,
            title = title,
            localFilePath = zipFile.absolutePath,
            lastModified = System.currentTimeMillis(),
            isSynced = false
        )

        noteDao.insertNote(noteEntity)

        triggerAutoUpload(noteEntity, masterPassword)

        return@withContext noteEntity
    }

    // Reads zipped note with password, returns plain-text string
    suspend fun loadNoteContent(note: NoteEntity, masterPassword: String): String = withContext(Dispatchers.IO) {
        val zipFile = File(note.localFilePath)
        if (!zipFile.exists()) {
            throw Exception("Local secure ZIP file not found!")
        }

        try {
            val zip = ZipFile(zipFile, masterPassword.toCharArray())
            if (zip.isEncrypted) {
                zip.setPassword(masterPassword.toCharArray())
            }
            val header = zip.getFileHeader("note.txt") 
                ?: throw Exception("Secure content not found in ZIP archive.")
            
            zip.getInputStream(header).use { input ->
                return@withContext input.bufferedReader(Charsets.UTF_8).readText()
            }
        } catch (e: Exception) {
            Log.e("NoteRepository", "Failed to decrypt secure ZIP", e)
            throw Exception("Invalid Master Password or corrupted ZIP archive.")
        }
    }

    // Delete notes local + remote if possible
    suspend fun deleteNote(note: NoteEntity) = withContext(Dispatchers.IO) {
        val file = File(note.localFilePath)
        if (file.exists()) {
            file.delete()
        }
        noteDao.deleteNote(note)
    }

    // Auto-uploads note in background helper
    private suspend fun triggerAutoUpload(note: NoteEntity, password: String) {
        if (!securityManager.hasDriveAccess()) return

        val localFile = File(note.localFilePath)
        if (!localFile.exists()) return

        try {
            val remoteId = syncManager.uploadZipFile(localFile, note.driveFileId)
            if (remoteId != null) {
                val updatedNote = note.copy(
                    isSynced = true,
                    syncedTime = System.currentTimeMillis(),
                    driveFileId = remoteId
                )
                noteDao.insertNote(updatedNote)
                _uploadEvents.emit(note.title)
                Log.d("NoteRepository", "Auto upload complete for Note: ${note.title}")
            }
        } catch (e: Exception) {
            Log.e("NoteRepository", "Auto-upload exception", e)
        }
    }

    // Absolute bidirection Google Drive Sync
    suspend fun syncWithGoogleDrive(masterPassword: String): SyncResult = withContext(Dispatchers.IO) {
        if (!securityManager.hasDriveAccess()) {
            return@withContext SyncResult.Error("Google Drive is not connected.")
        }

        try {
            val remoteFiles = syncManager.listRemoteZipFiles()
            val localNotes = noteDao.getAllNotes()

            var downloaded = 0
            var uploaded = 0

            // 1. Sync remote backups to local
            for (remote in remoteFiles) {
                // If remote is not found in local db, download it
                val correspondingLocal = localNotes.find { 
                    it.driveFileId == remote.id || "${it.id}.zip" == remote.name 
                }

                if (correspondingLocal == null) {
                    val targetFile = File(secureNotesDir, remote.name)
                    val success = syncManager.downloadZipFile(remote.id, targetFile)
                    if (success) {
                        val id = remote.name.removeSuffix(".zip")
                        // Peek title inside zip metadata or default
                        val noteEntity = NoteEntity(
                            id = id,
                            title = remote.name.replace(".zip", ""),
                            localFilePath = targetFile.absolutePath,
                            lastModified = remote.lastModified,
                            isSynced = true,
                            syncedTime = System.currentTimeMillis(),
                            driveFileId = remote.id
                        )
                        noteDao.insertNote(noteEntity)
                        downloaded++
                    }
                } else if (remote.lastModified > correspondingLocal.lastModified) {
                    // Remote has newer edits: download & overwrite
                    val targetFile = File(correspondingLocal.localFilePath)
                    val success = syncManager.downloadZipFile(remote.id, targetFile)
                    if (success) {
                        val updated = correspondingLocal.copy(
                            lastModified = remote.lastModified,
                            isSynced = true,
                            syncedTime = System.currentTimeMillis()
                        )
                        noteDao.insertNote(updated)
                        downloaded++
                    }
                }
            }

            // 2. Sync local files to Remote
            for (local in localNotes) {
                val file = File(local.localFilePath)
                if (!file.exists()) continue

                val correspondingRemote = remoteFiles.find { 
                    it.id == local.driveFileId || it.name == file.name 
                }

                if (correspondingRemote == null || local.lastModified > correspondingRemote.lastModified) {
                    // Upload or Update
                    val remoteId = syncManager.uploadZipFile(file, local.driveFileId ?: correspondingRemote?.id)
                    if (remoteId != null) {
                        val updated = local.copy(
                            isSynced = true,
                            syncedTime = System.currentTimeMillis(),
                            driveFileId = remoteId
                        )
                        noteDao.insertNote(updated)
                        uploaded++
                        _uploadEvents.emit(local.title)
                    }
                }
            }

            return@withContext SyncResult.Success(uploaded = uploaded, downloaded = downloaded)
        } catch (e: Exception) {
            Log.e("NoteRepository", "Gdrive Bidirectional Sync logic exception", e)
            return@withContext SyncResult.Error("Sync error: ${e.message}")
        }
    }
}

sealed interface SyncResult {
    data class Success(val uploaded: Int, val downloaded: Int) : SyncResult
    data class Error(val message: String) : SyncResult
}
