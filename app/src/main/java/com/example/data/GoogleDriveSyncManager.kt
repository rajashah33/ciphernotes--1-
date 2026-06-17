package com.example.data

import android.content.Context
import android.util.Log
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GoogleDriveSyncManager(
    private val context: Context,
    private val securityManager: SecurityManager
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // Configuration - user can define client id in secrets
    private val clientId = "849c0b43-a95b-495e-8870-d206e8d3c39a.apps.googleusercontent.com" // custom client id
    
    // In secure mode we back up either to actual Google Drive or to a local simulate cloud space (Sandbox)
    // when real Google API is not yet registered.
    var isSandboxMode: Boolean
        get() = !securityManager.hasDriveAccess() || securityManager.getDriveAccessToken() == "sandbox_token"
        set(value) {
            if (value) {
                securityManager.saveDriveTokens("sandbox_token", "sandbox_refresh", System.currentTimeMillis() + 100 * 365 * 24 * 3600 * 1000L)
            } else {
                securityManager.clearDriveTokens()
            }
        }

    fun getOAuthUrl(): String {
        val redirectUri = "https://accounts.google.com/o/oauth2/approval"
        return "https://accounts.google.com/o/oauth2/v2/auth?" +
                "client_id=$clientId&" +
                "redirect_uri=$redirectUri&" +
                "response_type=code&" +
                "scope=https://www.googleapis.com/auth/drive.file&" +
                "access_type=offline&" +
                "prompt=consent"
    }

    suspend fun exchangeCodeForToken(code: String): Boolean = withContext(Dispatchers.IO) {
        if (code == "sandbox") {
            isSandboxMode = true
            return@withContext true
        }

        val mediaType = "application/x-www-form-urlencoded".toMediaType()
        val requestBody = "code=$code&" +
                "client_id=$clientId&" +
                "redirect_uri=https://accounts.google.com/o/oauth2/approval&" +
                "grant_type=authorization_code"
        
        val request = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(requestBody.toRequestBody(mediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext false
                    val json = JSONObject(bodyString)
                    val accessToken = json.getString("access_token")
                    val refreshToken = json.optString("refresh_token", "")
                    val expiresIn = json.getLong("expires_in")
                    val expiryTime = System.currentTimeMillis() + (expiresIn * 1000)
                    
                    securityManager.saveDriveTokens(accessToken, refreshToken, expiryTime)
                    return@withContext true
                }
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Error exchanging code", e)
        }
        return@withContext false
    }

    private suspend fun getFreshestAccessToken(): String? = withContext(Dispatchers.IO) {
        val token = securityManager.getDriveAccessToken()
        if (token != null) return@withContext token

        if (isSandboxMode) return@withContext "sandbox_token"

        val refreshToken = securityManager.getDriveRefreshToken() ?: return@withContext null
        return@withContext refreshAccessToken(refreshToken)
    }

    private suspend fun refreshAccessToken(refreshToken: String): String? = withContext(Dispatchers.IO) {
        val mediaType = "application/x-www-form-urlencoded".toMediaType()
        val requestBody = "client_id=$clientId&" +
                "refresh_token=$refreshToken&" +
                "grant_type=refresh_token"

        val request = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(requestBody.toRequestBody(mediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    val json = JSONObject(bodyString)
                    val accessToken = json.getString("access_token")
                    val expiresIn = json.getLong("expires_in")
                    val expiryTime = System.currentTimeMillis() + (expiresIn * 1000)
                    
                    securityManager.saveDriveTokens(accessToken, null, expiryTime)
                    return@withContext accessToken
                }
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Error refreshing token", e)
        }
        return@withContext null
    }

    // Creates our specific folder inside the parent folder or returns its ID
    private suspend fun getOrCreateBackupsFolder(token: String): String? = withContext(Dispatchers.IO) {
        if (isSandboxMode) return@withContext "sandbox_folder_id"

        // Step 1: Search if folder exists
        val queryUrl = "https://www.googleapis.com/drive/v3/files?" +
                "q=name='CipherNotes_Backups'+and+mimeType='application/vnd.google-apps.folder'+and+trashed=false&" +
                "spaces=drive"
        
        val searchRequest = Request.Builder()
            .url(queryUrl)
            .header("Authorization", "Bearer $token")
            .build()

        try {
            client.newCall(searchRequest).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: ""
                    val json = JSONObject(bodyString)
                    val files = json.getJSONArray("files")
                    if (files.length() > 0) {
                        return@withContext files.getJSONObject(0).getString("id")
                    }
                }
            }

            // Step 2: If folder does not exist, create it
            val createUrl = "https://www.googleapis.com/drive/v3/files"
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val metadata = JSONObject().apply {
                put("name", "CipherNotes_Backups")
                put("mimeType", "application/vnd.google-apps.folder")
            }

            val createRequest = Request.Builder()
                .url(createUrl)
                .header("Authorization", "Bearer $token")
                .post(metadata.toString().toRequestBody(mediaType))
                .build()

            client.newCall(createRequest).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: ""
                    val json = JSONObject(bodyString)
                    return@withContext json.getString("id")
                }
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Error in folder check/create", e)
        }
        return@withContext null
    }

    // Upload note file to Drive
    // If driveFileId is provided, it updates it. Else searches for same name, or uploads as new.
    suspend fun uploadZipFile(file: File, remoteFileId: String? = null): String? = withContext(Dispatchers.IO) {
        Log.d("GDriveSync", "Uploading file: ${file.name}")
        if (isSandboxMode) {
            // Simulator Mode: copy file to clean cloud-sandbox folder in local storage
            val sandboxDir = File(context.filesDir, "gdrive_sandbox")
            if (!sandboxDir.exists()) sandboxDir.mkdirs()
            val destination = File(sandboxDir, file.name)
            try {
                file.copyTo(destination, overwrite = true)
                Log.d("GDriveSync", "Sandbox upload success: ${destination.absolutePath}")
                return@withContext "sandbox_file_${file.name.hashCode()}"
            } catch (e: Exception) {
                Log.e("GDriveSync", "Sandbox upload failed", e)
                return@withContext null
            }
        }

        val token = getFreshestAccessToken() ?: return@withContext null
        val folderId = getOrCreateBackupsFolder(token) ?: return@withContext null

        try {
            // Construct Google Drive Multipart request
            val boundary = "CipherNotesBoundary"
            val metadata = JSONObject().apply {
                put("name", file.name)
                // If remoteFileId is not set, we add it to our backup folder
                if (remoteFileId == null) {
                    put("parents", JSONArray().put(folderId))
                }
            }

            val metadataPart = "--$boundary\r\n" +
                    "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
                    "$metadata\r\n"

            val fileHeader = "--$boundary\r\n" +
                    "Content-Type: application/zip\r\n\r\n"

            val fileFooter = "\r\n--$boundary--\r\n"

            // Write multipart to temporary file or buffer to avoid high memory usage
            val requestBody = object : RequestBody() {
                override fun contentType() = "multipart/related; boundary=$boundary".toMediaType()

                override fun writeTo(sink: okio.BufferedSink) {
                    sink.writeUtf8(metadataPart)
                    sink.writeUtf8(fileHeader)
                    sink.write(file.readBytes())
                    sink.writeUtf8(fileFooter)
                }
            }

            val request = if (remoteFileId != null) {
                // Update file
                Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files/$remoteFileId?uploadType=multipart")
                    .header("Authorization", "Bearer $token")
                    .patch(requestBody)
                    .build()
            } else {
                // Create file
                Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
                    .header("Authorization", "Bearer $token")
                    .post(requestBody)
                    .build()
            }

            client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    val json = JSONObject(bodyString)
                    return@withContext json.getString("id")
                } else {
                    Log.e("GDriveSync", "Upload failed with: ${response.code} -> $bodyString")
                }
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Exception in GDrive upload", e)
        }
        return@withContext null
    }

    // Download note file from Drive to a target local location
    suspend fun downloadZipFile(remoteFileId: String, destFile: File): Boolean = withContext(Dispatchers.IO) {
        if (isSandboxMode) {
            val sandboxDir = File(context.filesDir, "gdrive_sandbox")
            val source = sandboxDir.walk().find { it.name.hashCode().toString() == remoteFileId.removePrefix("sandbox_file_") || it.name == destFile.name }
            if (source != null && source.exists()) {
                try {
                    source.copyTo(destFile, overwrite = true)
                    return@withContext true
                } catch (e: Exception) {
                    Log.e("GDriveSync", "Sandbox download exception", e)
                }
            }
            return@withContext false
        }

        val token = getFreshestAccessToken() ?: return@withContext false
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$remoteFileId?alt=media")
            .header("Authorization", "Bearer $token")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    response.body?.byteStream()?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    return@withContext true
                }
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Download file exception", e)
        }
        return@withContext false
    }

    // Lists all .zip files inside backups folder for comparison/bi-directional sync
    suspend fun listRemoteZipFiles(): List<RemoteNoteFile> = withContext(Dispatchers.IO) {
        if (isSandboxMode) {
            val sandboxDir = File(context.filesDir, "gdrive_sandbox")
            if (!sandboxDir.exists()) return@withContext emptyList()
            return@withContext sandboxDir.listFiles()?.filter { it.name.endsWith(".zip") }?.map {
                RemoteNoteFile(
                    id = "sandbox_file_${it.name.hashCode()}",
                    name = it.name,
                    lastModified = it.lastModified()
                )
            } ?: emptyList()
        }

        val token = getFreshestAccessToken() ?: return@withContext emptyList()
        val folderId = getOrCreateBackupsFolder(token) ?: return@withContext emptyList()

        val url = "https://www.googleapis.com/drive/v3/files?" +
                "q=name+contains+'.zip'+and+'$folderId'+in+parents+and+trashed=false&" +
                "fields=files(id,name,modifiedTime)"

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .build()

        val results = mutableListOf<RemoteNoteFile>()
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: ""
                    val json = JSONObject(bodyString)
                    val files = json.getJSONArray("files")
                    for (i in 0 until files.length()) {
                        val fileJson = files.getJSONObject(i)
                        val rfcTime = fileJson.optString("modifiedTime", "")
                        val timestamp = try {
                            // Quick approximation: convert RFC3339 to epoch millis
                            java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                                .parse(rfcTime.substring(0, 19))?.time ?: System.currentTimeMillis()
                        } catch (e: Exception) {
                            System.currentTimeMillis()
                        }
                        results.add(
                            RemoteNoteFile(
                                id = fileJson.getString("id"),
                                name = fileJson.getString("name"),
                                lastModified = timestamp
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Error listing files", e)
        }
        return@withContext results
    }
}

data class RemoteNoteFile(
    val id: String,
    val name: String,
    val lastModified: Long
)
