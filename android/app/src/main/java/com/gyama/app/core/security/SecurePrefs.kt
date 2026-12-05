package com.gyama.app.core.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Thrown whenever Android Keystore / AES-GCM encryption cannot be initialized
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
 * - Strictly backed by hardware-assisted AndroidKeyStore (256-bit AES/GCM/NoPadding)
 *   and SHA-256 key-name digesting inside private SharedPreferences (`gyama_secure_prefs`).
 * - Fails closed if AndroidKeyStore / Cipher cannot initialize or commit returns false.
 * - NEVER falls back to plaintext SharedPreferences.
 * - Automatically removes any legacy plaintext fallback file if present.
 * - Never logs secrets, keys, tokens, or raw preference values.
 */
class SecurePrefs internal constructor(
    prefsFactory: () -> SharedPreferences,
    private val keyProvider: (() -> SecretKey)? = null,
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
            keyProvider?.invoke()
            created = prefsFactory()
        } catch (ex: Exception) {
            created = null
            errorReason = ex::class.java.simpleName.ifBlank { "SecurityInitError" }
        }
        encryptedPrefs = created
        isEncryptionAvailable = created != null
        initializationError = errorReason
    }

    internal constructor(
        prefsFactory: () -> SharedPreferences,
        legacyCleanup: () -> Unit = {}
    ) : this(prefsFactory = prefsFactory, keyProvider = null, legacyCleanup = legacyCleanup)

    constructor(context: Context) : this(
        prefsFactory = {
            context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        },
        keyProvider = {
            getOrCreateKeystoreSecretKey(KEYSTORE_ALIAS)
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

    private fun storageEntryKey(key: String): String {
        if (keyProvider == null) return key
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "$KEY_PREFIX$digest"
    }

    fun putString(key: String, value: String) {
        val prefs = requireEncryptedPrefs()
        try {
            val encodedValue = keyProvider?.let { provider ->
                encryptAesGcm(provider(), value, key)
            } ?: value
            val committed = prefs.edit().putString(storageEntryKey(key), encodedValue).commit()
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
            val stored = prefs.getString(storageEntryKey(key), null) ?: return null
            keyProvider?.let { provider ->
                decryptAesGcm(provider(), stored, key)
            } ?: stored
        } catch (ex: SecureStorageUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            throw SecureStorageUnavailableException("Encrypted storage read failed.", ex)
        }
    }

    fun remove(key: String) {
        val prefs = requireEncryptedPrefs()
        try {
            val committed = prefs.edit().remove(storageEntryKey(key)).commit()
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
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "gyama_api_key_vault_v1"
        private const val KEY_PREFIX = "k_"
        private const val VALUE_PREFIX = "v1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        internal fun encryptAesGcm(secretKey: SecretKey, plaintext: String, associatedKey: String): String {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            cipher.updateAAD(associatedKey.toByteArray(StandardCharsets.UTF_8))
            val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            return "$VALUE_PREFIX$ivB64:$ctB64"
        }

        internal fun decryptAesGcm(secretKey: SecretKey, encoded: String, associatedKey: String): String {
            if (!encoded.startsWith(VALUE_PREFIX)) {
                throw SecureStorageUnavailableException("Stored value is not valid GYAMA AES-GCM ciphertext.")
            }
            val payload = encoded.removePrefix(VALUE_PREFIX)
            val sep = payload.indexOf(':')
            if (sep <= 0 || sep >= payload.length - 1) {
                throw SecureStorageUnavailableException("Malformed encrypted payload envelope.")
            }
            val iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP)
            val ct = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(associatedKey.toByteArray(StandardCharsets.UTF_8))
            return String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        }

        private fun getOrCreateKeystoreSecretKey(alias: String): SecretKey {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            if (existing != null) return existing

            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(spec)
            return generator.generateKey()
        }
    }
}
