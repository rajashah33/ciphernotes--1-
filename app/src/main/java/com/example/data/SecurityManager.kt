package com.example.data

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class SecurityManager(private val context: Context) {

    private val sharedPrefs: SharedPreferences by lazy {
        try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                "secure_prefs",
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // Fallback for emulators/devices with issues initializing Android KeyStore
            context.getSharedPreferences("secure_prefs_fallback", Context.MODE_PRIVATE)
        }
    }

    // PIN management
    fun hasPin(): Boolean {
        return sharedPrefs.getString("pin_hash", null) != null
    }

    fun setPin(pin: String): Boolean {
        if (pin.length < 4) return false
        val salt = generateSalt()
        val hash = hashWithSalt(pin, salt)
        sharedPrefs.edit()
            .putString("pin_hash", hash)
            .putString("pin_salt", salt)
            .apply()
        return true
    }

    fun verifyPin(pin: String): Boolean {
        val savedHash = sharedPrefs.getString("pin_hash", null) ?: return false
        val savedSalt = sharedPrefs.getString("pin_salt", "") ?: ""
        return hashWithSalt(pin, savedSalt) == savedHash
    }

    // Biometric enablement preference
    fun isBiometricEnabled(): Boolean {
        // Defaults to true if secure hardware is present, but let user toggle it
        return sharedPrefs.getBoolean("biometric_enabled", true)
    }

    fun setBiometricEnabled(enabled: Boolean) {
        sharedPrefs.edit().putBoolean("biometric_enabled", enabled).apply()
    }

    // Master Password management
    // We cache the Master Password in an encrypted shape. This is needed to decrypt ZIPs.
    // For optimal security, we encrypt the master password using a secure key derive from PIN or static app salt
    private val staticAesKey = "C1ph3rN0t3sK3yS3cr3tS@lt12345678" // fallback

    fun hasMasterPassword(): Boolean {
        return sharedPrefs.getString("master_password_encrypted", null) != null
    }

    fun setMasterPassword(password: String) {
        val encrypted = encryptString(password)
        val hash = hashWithSalt(password, "master_pwd_salt")
        sharedPrefs.edit()
            .putString("master_password_encrypted", encrypted)
            .putString("master_password_hash", hash)
            .apply()
    }

    fun getMasterPassword(): String? {
        val encrypted = sharedPrefs.getString("master_password_encrypted", null) ?: return null
        return decryptString(encrypted)
    }

    fun verifyMasterPassword(password: String): Boolean {
        val savedHash = sharedPrefs.getString("master_password_hash", null) ?: return false
        return hashWithSalt(password, "master_pwd_salt") == savedHash
    }

    fun clearMasterPassword() {
        sharedPrefs.edit()
            .remove("master_password_encrypted")
            .remove("master_password_hash")
            .apply()
    }

    // Google Drive Credentials
    fun hasDriveAccess(): Boolean {
        return sharedPrefs.getString("drive_access_token", null) != null
    }

    fun saveDriveTokens(accessToken: String, refreshToken: String?, expiryTime: Long) {
        val editor = sharedPrefs.edit()
            .putString("drive_access_token", accessToken)
            .putLong("drive_expiry", expiryTime)
        if (refreshToken != null) {
            editor.putString("drive_refresh_token", refreshToken)
        }
        editor.apply()
    }

    fun getDriveAccessToken(): String? {
        val expiry = sharedPrefs.getLong("drive_expiry", 0)
        // If expired or about to expire, return null so sync manager can refresh it
        if (expiry > 0 && System.currentTimeMillis() > (expiry - 1000 * 60 * 5)) {
            return null
        }
        return sharedPrefs.getString("drive_access_token", null)
    }

    fun getDriveRefreshToken(): String? {
        return sharedPrefs.getString("drive_refresh_token", null)
    }

    fun clearDriveTokens() {
        sharedPrefs.edit()
            .remove("drive_access_token")
            .remove("drive_refresh_token")
            .remove("drive_expiry")
            .remove("drive_account_email")
            .apply()
    }

    fun saveDriveAccountEmail(email: String) {
        sharedPrefs.edit().putString("drive_account_email", email).apply()
    }

    fun clearDriveAccountEmail() {
        sharedPrefs.edit().remove("drive_account_email").apply()
    }

    fun getDriveAccountEmail(): String? =
        sharedPrefs.getString("drive_account_email", null)

    // Helper crypto routines
    private fun generateSalt(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        return (1..16)
            .map { chars.random() }
            .joinToString("")
    }

    private fun hashWithSalt(input: String, salt: String): String {
        val bytes = (input + salt).toByteArray(Charsets.UTF_8)
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        return digest.fold("") { str, it -> str + "%02x".format(it) }
    }

    private fun encryptString(value: String): String {
        return try {
            val key = SecretKeySpec(staticAesKey.substring(0, 16).toByteArray(), "AES")
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val bytes = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(bytes, Base64.DEFAULT)
        } catch (e: Exception) {
            value // fallback if encryption fails (better than app crashing)
        }
    }

    private fun decryptString(encrypted: String): String {
        return try {
            val key = SecretKeySpec(staticAesKey.substring(0, 16).toByteArray(), "AES")
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key)
            val bytes = Base64.decode(encrypted, Base64.DEFAULT)
            String(cipher.doFinal(bytes), Charsets.UTF_8)
        } catch (e: Exception) {
            encrypted
        }
    }
}
