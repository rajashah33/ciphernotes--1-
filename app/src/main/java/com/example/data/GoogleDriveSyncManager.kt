package com.example.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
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
    val driveBackupPath: String
        get() = if (isSandboxMode) {
            File(context.filesDir, "gdrive_sandbox").absolutePath
        } else {
            "Google Drive / zipher2.0_Backups"
        }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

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

    fun startAuthorization(
        activity: Activity,
        launcher: ActivityResultLauncher<IntentSenderRequest>,
        callback: (Boolean) -> Unit
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(Scope("https://www.googleapis.com/auth/drive.file"))
            )
            .build()

        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    result.pendingIntent?.let {
                        launcher.launch(IntentSenderRequest.Builder(it.intentSender).build())
                    }
                } else {
                    saveAuthorizationResult(result.accessToken, callback)
                }
            }
            .addOnFailureListener { exception ->
                Log.e("GDriveSync", "Authorization failed", exception)
                callback(false)
            }
    }

    fun handleAuthorizationResult(
        resultCode: Int,
        intent: Intent?,
        callback: (Boolean) -> Unit
    ) {
        if (resultCode == android.app.Activity.RESULT_CANCELED) {
            Log.w("GDriveSync", "Authorization canceled")
            callback(false)
            return
        }

        try {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(intent)
            val grantedScopes = result.grantedScopes
            Log.d("GDriveSync", "Granted scopes: $grantedScopes")
            saveAuthorizationResult(result.accessToken, callback)
        } catch (exception: ApiException) {
            Log.e(
                "GDriveSync",
                "Authorization result failed: statusCode=${exception.statusCode}, message=${exception.message}",
                exception
            )
            callback(false)
        } catch (exception: Exception) {
            Log.e("GDriveSync", "Authorization result parsing failed", exception)
            callback(false)
        }
    }

    private fun saveAuthorizationResult(accessToken: String?, callback: ((Boolean) -> Unit)? = null) {
        if (accessToken.isNullOrBlank()) {
            callback?.invoke(false)
            return
        }

        securityManager.saveDriveTokens(
            accessToken,
            null,
            System.currentTimeMillis() + 55 * 60 * 1000
        )
        securityManager.clearDriveAccountEmail()
        fetchAccountEmail(accessToken) {
            callback?.invoke(true)
        }
    }

    fun fetchConnectedAccountEmail(onComplete: (String?) -> Unit) {
        val accessToken = securityManager.getDriveAccessToken()
        if (accessToken.isNullOrBlank() || accessToken == "sandbox_token") {
            onComplete(securityManager.getDriveAccountEmail())
            return
        }

        fetchAccountEmail(accessToken, onComplete)
    }

    private fun fetchAccountEmail(accessToken: String, onComplete: (String?) -> Unit) {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/about?fields=user%28emailAddress%29")
            .header("Authorization", "Bearer $accessToken")
            .build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e("GDriveSync", "Could not retrieve the connected Google account email from Drive", e)
                onComplete(null)
            }

            override fun onResponse(call: Call, response: Response) {
                var accountEmail: String? = null
                try {
                    response.use {
                        if (!it.isSuccessful) {
                            Log.e(
                                "GDriveSync",
                                "Could not retrieve the connected Google account email from Drive: HTTP ${it.code}"
                            )
                        } else {
                            val responseBody = it.body?.string().orEmpty()
                            try {
                                val email = JSONObject(responseBody)
                                    .optJSONObject("user")
                                    ?.optString("emailAddress", "")
                                    ?.takeIf(String::isNotBlank)
                                if (email == null) {
                                    Log.w("GDriveSync", "Drive account response did not include an email")
                                } else {
                                    accountEmail = email
                                    securityManager.saveDriveAccountEmail(email)
                                }
                            } catch (e: org.json.JSONException) {
                                Log.e("GDriveSync", "Could not parse the connected Google account email from Drive", e)
                            }
                        }
                    }
                } catch (e: IOException) {
                    Log.e("GDriveSync", "Could not read the Drive account email response", e)
                } finally {
                    onComplete(accountEmail)
                }
            }
        })
    }

    private suspend fun getFreshestAccessToken(): String? = withContext(Dispatchers.IO) {
        val token = securityManager.getDriveAccessToken()
        if (token != null) return@withContext token

        if (isSandboxMode) return@withContext "sandbox_token"

        val refreshToken = securityManager.getDriveRefreshToken() ?: return@withContext null
        return@withContext refreshAccessToken(refreshToken)
    }

    private suspend fun refreshAccessToken(refreshToken: String): String? = withContext(Dispatchers.IO) {
        securityManager.clearDriveTokens()
        Log.w("GDriveSync", "Native Google authorization access token expired; re-authorize required")
        null
    }

    // Creates our specific folder inside the parent folder or returns its ID
    private suspend fun getOrCreateBackupsFolder(token: String): String? = withContext(Dispatchers.IO) {
        if (isSandboxMode) return@withContext "sandbox_folder_id"

        // Step 1: Search if folder exists
        val queryUrl = "https://www.googleapis.com/drive/v3/files?" +
                "q=name='zipher2.0_Backups'+and+mimeType='application/vnd.google-apps.folder'+and+trashed=false&" +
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
                put("name", "zipher2.0_Backups")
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
    suspend fun uploadZipFile(
        file: File,
        remoteFileId: String? = null,
        remoteFileName: String = file.name
    ): String? = withContext(Dispatchers.IO) {
        val uploadName = File(remoteFileName).name
        if (uploadName.isBlank() || uploadName == "." || uploadName == "..") {
            Log.e("GDriveSync", "Refusing invalid remote filename: $remoteFileName")
            return@withContext null
        }
        Log.d("GDriveSync", "Uploading file as: $uploadName")
        if (isSandboxMode) {
            // Simulator Mode: copy file to clean cloud-sandbox folder in local storage
            val sandboxDir = File(context.filesDir, "gdrive_sandbox")
            if (!sandboxDir.exists()) sandboxDir.mkdirs()
            val destination = File(sandboxDir, uploadName)
            val existingDestination = remoteFileId?.let { id ->
                sandboxDir.listFiles()?.firstOrNull {
                    "sandbox_file_${it.name.hashCode()}" == id
                }
            }
            try {
                file.copyTo(destination, overwrite = true)
                if (
                    existingDestination != null &&
                    existingDestination.absolutePath != destination.absolutePath &&
                    !existingDestination.delete() &&
                    existingDestination.exists()
                ) {
                    destination.delete()
                    Log.e("GDriveSync", "Could not rename existing sandbox backup")
                    return@withContext null
                }
                Log.d("GDriveSync", "Sandbox upload success: ${destination.absolutePath}")
                return@withContext "sandbox_file_${uploadName.hashCode()}"
            } catch (e: Exception) {
                Log.e("GDriveSync", "Sandbox upload failed", e)
                return@withContext null
            }
        }

        val token = getFreshestAccessToken() ?: return@withContext null
        val folderId = getOrCreateBackupsFolder(token) ?: return@withContext null

        try {
            // Construct Google Drive Multipart request
            val boundary = "zipher2.0Boundary"
            val metadata = JSONObject().apply {
                put("name", uploadName)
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

    suspend fun deleteRemoteFile(remoteFileId: String): Boolean = withContext(Dispatchers.IO) {
        if (!securityManager.hasDriveAccess()) {
            Log.e("GDriveSync", "Cannot delete Drive file without an active Drive connection")
            return@withContext false
        }

        if (securityManager.getDriveAccessToken() == "sandbox_token") {
            val sandboxDir = File(context.filesDir, "gdrive_sandbox")
            val destination = sandboxDir.listFiles()
                ?.firstOrNull { "sandbox_file_${it.name.hashCode()}" == remoteFileId }
                ?: return@withContext true
            return@withContext destination.delete() || !destination.exists()
        }

        val token = getFreshestAccessToken() ?: return@withContext false
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$remoteFileId")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful || response.code == 404) {
                    return@withContext true
                }
                Log.e("GDriveSync", "Remote delete failed with: ${response.code} -> ${response.body?.string().orEmpty()}")
            }
        } catch (e: Exception) {
            Log.e("GDriveSync", "Exception deleting Drive file", e)
        }
        return@withContext false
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
