package com.gyama.app.core.security

/**
 * Encrypted local API key vault backed by SecurePrefs (EncryptedSharedPreferences).
 *
 * SECURITY GUARANTEES & HONEST CLIENT-SIDE LIMITATIONS:
 * - Raw API keys are stored ONLY in encrypted local preferences (never in Room SQLite,
 *   never exported in backups, never logged, never hardcoded in source/APK/BuildConfig).
 * - Fails closed if encrypted storage is unavailable; NEVER falls back to plaintext storage.
 * - UI layers receive only masked hints (e.g. "••••a9f2") and never the full saved secret.
 * - Client-side limitation: On any mobile device, keys stored locally can potentially be
 *   extracted on a rooted/compromised device or via memory inspection. Always use free-tier
 *   keys with zero billing enabled and revoke keys immediately if your phone is compromised.
 */
interface SecretKeyStore {
    fun isAvailable(): Boolean = true
    fun putSecret(keyId: String, secret: String)
    fun getSecret(keyId: String): String?
    fun removeSecret(keyId: String)
}

class EncryptedSecretKeyStore(private val securePrefs: SecurePrefs) : SecretKeyStore {
    override fun isAvailable(): Boolean = securePrefs.isEncryptionAvailable

    override fun putSecret(keyId: String, secret: String) {
        securePrefs.putString(storageKey(keyId), secret)
    }

    override fun getSecret(keyId: String): String? =
        securePrefs.getString(storageKey(keyId))

    override fun removeSecret(keyId: String) {
        securePrefs.remove(storageKey(keyId))
    }

    private fun storageKey(keyId: String): String = "ai_secret_$keyId"
}

class ApiKeyManager(private val store: SecretKeyStore) {

    fun isSecureStorageAvailable(): Boolean = runCatching { store.isAvailable() }.getOrDefault(false)

    fun saveKey(keyId: String, rawSecret: String): Result<String> {
        if (!isSecureStorageAvailable()) {
            return Result.failure(SecureStorageUnavailableException("err_secure_storage_unavailable"))
        }
        val cleanKeyId = keyId.trim()
        if (cleanKeyId.isEmpty() || cleanKeyId.length > 64) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }
        val cleaned = rawSecret.trim()
        if (cleaned.length < 8 || cleaned.length > 512) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }
        if (cleaned.any { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }
        return try {
            store.putSecret(cleanKeyId, cleaned)
            Result.success(maskSecret(cleaned))
        } catch (_: SecureStorageUnavailableException) {
            Result.failure(SecureStorageUnavailableException("err_secure_storage_unavailable"))
        } catch (_: Exception) {
            Result.failure(SecureStorageUnavailableException("err_secure_storage_unavailable"))
        }
    }

    fun replaceKey(keyId: String, newRawSecret: String): Result<String> =
        saveKey(keyId, newRawSecret)

    fun deleteKey(keyId: String): Result<Unit> {
        if (!isSecureStorageAvailable()) {
            return Result.failure(SecureStorageUnavailableException("err_secure_storage_unavailable"))
        }
        return try {
            store.removeSecret(keyId)
            Result.success(Unit)
        } catch (_: Exception) {
            Result.failure(SecureStorageUnavailableException("err_secure_storage_unavailable"))
        }
    }

    /**
     * Retrieves secret strictly for outgoing HTTPS authorization headers.
     * Must NEVER be displayed in UI, logged, or serialized into exports.
     */
    internal fun getSecretForTransport(keyId: String): String? {
        if (!isSecureStorageAvailable()) return null
        return runCatching { store.getSecret(keyId)?.trim()?.takeIf { it.length >= 8 } }
            .getOrNull()
    }

    fun hasKey(keyId: String): Boolean = getSecretForTransport(keyId) != null

    companion object {
        private val TOKEN_PATTERN = Regex(
            "(Bearer\\s+[A-Za-z0-9._\\-+/=]{8,}|AIza[A-Za-z0-9_\\-]{16,}|gsk_[A-Za-z0-9_\\-]{12,}|sk-[A-Za-z0-9_\\-]{12,}|ghp_[A-Za-z0-9_\\-]{12,}|github_pat_[A-Za-z0-9_\\-]{12,})",
            RegexOption.IGNORE_CASE
        )

        fun maskSecret(secret: String): String {
            val clean = secret.trim()
            if (clean.length <= 4) return "••••"
            val tail = clean.takeLast(4)
            return "••••$tail"
        }

        /**
         * Strips any accidentally echoed API key or bearer token from error strings
         * before displaying in UI or persisting into Room error logs.
         */
        fun redactSecrets(message: String, rawSecret: String? = null): String {
            var sanitized = message
            if (!rawSecret.isNullOrBlank()) {
                sanitized = sanitized.replace(rawSecret, "[REDACTED]")
            }
            sanitized = TOKEN_PATTERN.replace(sanitized, "[REDACTED]")
            return sanitized
        }
    }
}
