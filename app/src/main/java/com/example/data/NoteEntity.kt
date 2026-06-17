package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String, // Usually a unique ID or clean filename
    val title: String,          // Human-readable title
    val localFilePath: String,  // Absolute path to the local password-protected zip file
    val lastModified: Long,     // Last edit timestamp
    val isSynced: Boolean,      // Synced status with Google Drive
    val syncedTime: Long = 0,   // Timestamp of remote backup
    val driveFileId: String? = null // GDrive unique identifier
) : Serializable
