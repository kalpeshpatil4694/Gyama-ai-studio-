package com.gyama.app.core.security

/**
 * Encrypted local API key vault backed by SecurePrefs (EncryptedSharedPreferences).
 *
 * SECURITY GUARANTEES & HONEST CLIENT-SIDE LIMITATIONS:
 * - Raw API keys are stored ONLY in encrypted local preferences (never in Room SQLite,
 *   never exported in backups, never logged, never hardcoded in source/APK/BuildConfig).
 * - UI layers receive only masked hints (e.g. "••••a9f2") and never the full saved secret.
 * - Client-side limitation: On any mobile device, keys stored locally can potentially be
 *   extracted on a rooted/compromised device or via memory inspection. Always use free-tier
 *   keys with zero billing enabled and revoke keys immediately if your phone is compromised.
 */
interface SecretKeyStore {
    fun putSecret(keyId: String, secret: String)
    fun getSecret(keyId: String): String?
    fun removeSecret(keyId: String)
}

class EncryptedSecretKeyStore(private val securePrefs: SecurePrefs) : SecretKeyStore {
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

    fun saveKey(keyId: String, rawSecret: String): Result<String> {
        val cleaned = rawSecret.trim()
        if (cleaned.length < 8 || cleaned.length > 512) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }
        if (cleaned.any { it == '\r' || it == '\n' }) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }
        store.putSecret(keyId, cleaned)
        return Result.success(maskSecret(cleaned))
    }

    fun replaceKey(keyId: String, newRawSecret: String): Result<String> =
        saveKey(keyId, newRawSecret)

    fun deleteKey(keyId: String) {
        store.removeSecret(keyId)
    }

    /**
     * Retrieves secret strictly for outgoing HTTPS authorization headers.
     * Must NEVER be displayed in UI, logged, or serialized into exports.
     */
    internal fun getSecretForTransport(keyId: String): String? =
        store.getSecret(keyId)?.takeIf { it.isNotBlank() }

    fun hasKey(keyId: String): Boolean =
        !store.getSecret(keyId).isNullOrBlank()

    companion object {
        fun maskSecret(secret: String): String {
            val clean = secret.trim()
            if (clean.length <= 4) return "••••"
            val tail = clean.takeLast(4)
            return "••••$tail"
        }
    }
}
