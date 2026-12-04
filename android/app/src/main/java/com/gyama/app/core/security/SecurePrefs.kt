package com.gyama.app.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Thrown whenever Android Keystore / EncryptedSharedPreferences cannot be initialized
 * or accessed. GYAMA strictly fails closed and NEVER downgrades to plaintext storage.
 */
class SecureStorageUnavailableException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * Encrypted local preference store for API keys and sensitive settings.
 *
 * SECURITY POLICY:
 * - Strictly backed by AndroidX EncryptedSharedPreferences (AES256_SIV keys + AES256_GCM values).
 * - Fails closed if Keystore / EncryptedSharedPreferences cannot initialize.
 * - NEVER falls back to plaintext SharedPreferences.
 * - Automatically removes any legacy plaintext fallback file if present.
 * - Never logs secrets, keys, tokens, or raw preference values.
 */
class SecurePrefs internal constructor(
    prefsFactory: () -> SharedPreferences,
    legacyCleanup: () -> Unit = {}
) {
    private val encryptedPrefs: SharedPreferences?
    val isEncryptionAvailable: Boolean
    val initializationError: String?

    init {
        runCatching { legacyCleanup() }
        var created: SharedPreferences? = null
        var errorReason: String? = null
        try {
            created = prefsFactory()
        } catch (ex: Exception) {
            created = null
            errorReason = ex::class.java.simpleName.ifBlank { "SecurityInitError" }
        }
        encryptedPrefs = created
        isEncryptionAvailable = created != null
        initializationError = errorReason
    }

    constructor(context: Context) : this(
        prefsFactory = {
            val appContext = context.applicationContext
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        },
        legacyCleanup = {
            // Remove any legacy plaintext preference file so secrets cannot linger on disk
            context.applicationContext.deleteSharedPreferences(LEGACY_PLAINTEXT_FILE_NAME)
        }
    )

    private fun requireEncryptedPrefs(): SharedPreferences {
        return encryptedPrefs ?: throw SecureStorageUnavailableException(
            "Encrypted key storage is unavailable on this device (${initializationError ?: "KeystoreUnavailable"}). Refusing plaintext fallback."
        )
    }

    fun putString(key: String, value: String) {
        val prefs = requireEncryptedPrefs()
        try {
            val committed = prefs.edit().putString(key, value).commit()
            if (!committed) {
                throw SecureStorageUnavailableException("Failed to commit encrypted preference securely.")
            }
        } catch (ex: SecureStorageUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            throw SecureStorageUnavailableException("Encrypted storage write failed.", ex)
        }
    }

    fun getString(key: String): String? {
        val prefs = requireEncryptedPrefs()
        return try {
            prefs.getString(key, null)
        } catch (ex: Exception) {
            throw SecureStorageUnavailableException("Encrypted storage read failed.", ex)
        }
    }

    fun remove(key: String) {
        val prefs = requireEncryptedPrefs()
        try {
            val committed = prefs.edit().remove(key).commit()
            if (!committed) {
                throw SecureStorageUnavailableException("Failed to commit encrypted preference removal securely.")
            }
        } catch (ex: SecureStorageUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            throw SecureStorageUnavailableException("Encrypted storage delete failed.", ex)
        }
    }

    fun clearAll() {
        val prefs = requireEncryptedPrefs()
        try {
            val committed = prefs.edit().clear().commit()
            if (!committed) {
                throw SecureStorageUnavailableException("Failed to commit encrypted preferences clear securely.")
            }
        } catch (ex: SecureStorageUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            throw SecureStorageUnavailableException("Encrypted storage clear failed.", ex)
        }
    }

    companion object {
        const val FILE_NAME = "gyama_secure_prefs"
        const val LEGACY_PLAINTEXT_FILE_NAME = "gyama_private_prefs"
    }
}
