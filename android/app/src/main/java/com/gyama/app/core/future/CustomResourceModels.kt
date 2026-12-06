package com.gyama.app.core.future

import com.gyama.app.data.local.entity.ResourcePlatformScope
import com.gyama.app.data.local.entity.ResourceRegisterCategory

/**
 * User-added resource metadata. Only public, non-secret information belongs here:
 * endpoints, capability descriptions and officially documented free-tier conditions.
 * API keys / tokens must never be stored in this model — they live in the encrypted vault.
 */
data class CustomResourceDraft(
    val id: String? = null,
    val name: String,
    val category: String = ResourceRegisterCategory.COMPUTE_CI.name,
    val serviceType: String = "",
    val endpointUrl: String = "",
    val freeTierConditions: String = "",
    val capabilities: List<String> = emptyList(),
    val platformScope: String = ResourcePlatformScope.REMOTE_SERVICE.name,
    val quotaLimit: Long? = null,
    val quotaRemaining: Long? = null,
    val quotaResetAt: Long? = null,
    val expiresAt: Long? = null,
    val notes: String = ""
)

enum class CustomResourceValidationError {
    EMPTY_NAME,
    NAME_TOO_LONG,
    INVALID_ENDPOINT,
    INVALID_CATEGORY,
    INVALID_PLATFORM_SCOPE,
    NEGATIVE_QUOTA,
    SECRET_DETECTED
}

data class CustomResourceValidationResult(
    val isValid: Boolean,
    val error: CustomResourceValidationError? = null
)

object CustomResourceValidator {

    private val secretPattern = Regex(
        "(sk-[A-Za-z0-9_-]{12,}|gsk_[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9_-]{12,}|" +
            "github_pat_[A-Za-z0-9_-]{12,}|AIza[A-Za-z0-9_-]{16,}|Bearer\\s+[A-Za-z0-9._-]{12,})"
    )

    fun validate(draft: CustomResourceDraft): CustomResourceValidationResult {
        val name = draft.name.trim()
        if (name.isEmpty()) return CustomResourceValidationResult(false, CustomResourceValidationError.EMPTY_NAME)
        if (name.length > 120) return CustomResourceValidationResult(false, CustomResourceValidationError.NAME_TOO_LONG)

        val endpoint = draft.endpointUrl.trim()
        if (endpoint.isNotEmpty() && !endpoint.startsWith("https://")) {
            return CustomResourceValidationResult(false, CustomResourceValidationError.INVALID_ENDPOINT)
        }
        if (!ResourceRegisterCategory.entries.any { it.name == draft.category }) {
            return CustomResourceValidationResult(false, CustomResourceValidationError.INVALID_CATEGORY)
        }
        if (!ResourcePlatformScope.entries.any { it.name == draft.platformScope }) {
            return CustomResourceValidationResult(false, CustomResourceValidationError.INVALID_PLATFORM_SCOPE)
        }
        val quotas = listOfNotNull(draft.quotaLimit, draft.quotaRemaining, draft.quotaResetAt, draft.expiresAt)
        if (quotas.any { it < 0L }) {
            return CustomResourceValidationResult(false, CustomResourceValidationError.NEGATIVE_QUOTA)
        }
        val searchable = listOf(
            draft.name,
            draft.serviceType,
            draft.endpointUrl,
            draft.freeTierConditions,
            draft.capabilities.joinToString(","),
            draft.notes
        ).joinToString(" ")
        if (secretPattern.containsMatchIn(searchable)) {
            return CustomResourceValidationResult(false, CustomResourceValidationError.SECRET_DETECTED)
        }
        return CustomResourceValidationResult(true)
    }
}
