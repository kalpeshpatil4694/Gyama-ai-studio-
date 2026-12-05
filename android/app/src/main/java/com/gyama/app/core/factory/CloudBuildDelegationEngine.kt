package com.gyama.app.core.factory

import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.HttpUrlConnectionAiHttpClient
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.security.ApiKeyManager
import org.json.JSONObject

data class GitHubRepoCoordinate(
    val owner: String,
    val repo: String
) {
    val slug: String get() = "$owner/$repo"

    companion object {
        private val REPO_REGEX = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
        private val WORKFLOW_REGEX = Regex("^[A-Za-z0-9_.-]{1,100}\\.ya?ml$")
        private val REF_REGEX = Regex("^[A-Za-z0-9_./-]{1,100}$")

        fun parse(ownerRepo: String): GitHubRepoCoordinate? {
            val clean = ownerRepo.trim()
                .removePrefix("https://github.com/")
                .removeSuffix(".git")
                .trim('/')
            if (!REPO_REGEX.matches(clean)) return null
            val parts = clean.split('/')
            return GitHubRepoCoordinate(parts[0], parts[1])
        }

        fun isValidWorkflowFile(fileName: String): Boolean = WORKFLOW_REGEX.matches(fileName.trim())

        fun isValidRef(ref: String): Boolean {
            val trimmed = ref.trim()
            return REF_REGEX.matches(trimmed) && !trimmed.contains("..")
        }
    }
}

enum class CloudBuildState {
    CONFIG_REQUIRED,
    DISPATCHED,
    IN_PROGRESS,
    COMPLETED_SUCCESS,
    COMPLETED_FAILURE,
    NETWORK_OR_AUTH_ERROR
}

data class CloudBuildDispatchResult(
    val state: CloudBuildState,
    val repoSlug: String,
    val workflowFile: String,
    val branch: String,
    val summary: String,
    val runId: Long? = null,
    val runUrl: String = ""
)

/**
 * Delegates Android APK / Gradle CI builds to GitHub Actions workflow_dispatch
 * when the device lacks local Android SDK / JDK.
 *
 * Security invariants:
 * - Uses only https://api.github.com (verified via ProviderSecurityValidator).
 * - Reads GitHub fine-grained PAT strictly from ApiKeyManager encrypted storage.
 * - Never logs, exports, or stores raw tokens in Room or build artifacts.
 */
class CloudBuildDelegationEngine(
    private val apiKeyManager: ApiKeyManager,
    private val httpClient: AiHttpClient = HttpUrlConnectionAiHttpClient()
) {
    fun hasConfiguredToken(): Boolean = apiKeyManager.hasKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID)

    suspend fun dispatchAndroidBuildWorkflow(
        ownerRepo: String,
        workflowFile: String = "build-android-apk.yml",
        branchRef: String = "main",
        inputs: Map<String, String> = emptyMap()
    ): CloudBuildDispatchResult {
        val coord = GitHubRepoCoordinate.parse(ownerRepo)
            ?: return CloudBuildDispatchResult(
                state = CloudBuildState.CONFIG_REQUIRED,
                repoSlug = ownerRepo.trim(),
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "Invalid GitHub repository format. Use owner/repo (e.g. myorg/myapp)."
            )

        if (!GitHubRepoCoordinate.isValidWorkflowFile(workflowFile)) {
            return CloudBuildDispatchResult(
                state = CloudBuildState.CONFIG_REQUIRED,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "Invalid workflow filename. Expected .yml or .yaml file."
            )
        }

        if (!GitHubRepoCoordinate.isValidRef(branchRef)) {
            return CloudBuildDispatchResult(
                state = CloudBuildState.CONFIG_REQUIRED,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "Invalid Git branch reference."
            )
        }

        val pat = apiKeyManager.getSecretForTransport(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID)
            ?: return CloudBuildDispatchResult(
                state = CloudBuildState.CONFIG_REQUIRED,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "GitHub Actions PAT not configured. Save a fine-grained PAT in Encrypted Vault first."
            )

        val dispatchUrl =
            "https://api.github.com/repos/${coord.owner}/${coord.repo}/actions/workflows/${workflowFile.trim()}/dispatches"
        val urlValidation = ProviderSecurityValidator.validateHttpsUrl(dispatchUrl)
        if (!urlValidation.isValid) {
            return CloudBuildDispatchResult(
                state = CloudBuildState.CONFIG_REQUIRED,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "Blocked non-HTTPS or unsafe GitHub API URL."
            )
        }

        val bodyJson = JSONObject().apply {
            put("ref", branchRef.trim())
            if (inputs.isNotEmpty()) {
                put("inputs", JSONObject(inputs))
            }
        }.toString()

        val headers = mapOf(
            "Authorization" to "Bearer $pat",
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28"
        )

        val response = httpClient.postJson(dispatchUrl, headers, bodyJson).getOrElse { ex ->
            val safeErr = ApiKeyManager.redactSecrets(ex.message ?: "Network error", pat)
            return CloudBuildDispatchResult(
                state = CloudBuildState.NETWORK_OR_AUTH_ERROR,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "Cloud CI dispatch failed: $safeErr"
            )
        }

        return if (response.statusCode == 204 || response.statusCode in 200..299) {
            val latest = fetchLatestWorkflowRun(coord, workflowFile.trim(), branchRef.trim())
            CloudBuildDispatchResult(
                state = CloudBuildState.DISPATCHED,
                repoSlug = coord.slug,
                workflowFile = workflowFile.trim(),
                branch = branchRef.trim(),
                summary = "GitHub Actions workflow dispatched cleanly on ${coord.slug} (${branchRef.trim()}).",
                runId = latest?.runId,
                runUrl = latest?.runUrl.orEmpty()
            )
        } else {
            val safeBody = ApiKeyManager.redactSecrets(response.body.take(200), pat)
            CloudBuildDispatchResult(
                state = CloudBuildState.NETWORK_OR_AUTH_ERROR,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "GitHub API HTTP ${response.statusCode}: $safeBody"
            )
        }
    }

    suspend fun fetchLatestWorkflowRun(
        coord: GitHubRepoCoordinate,
        workflowFile: String = "build-android-apk.yml",
        branchRef: String = "main"
    ): CloudBuildDispatchResult? {
        val pat = apiKeyManager.getSecretForTransport(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID) ?: return null
        if (!GitHubRepoCoordinate.isValidWorkflowFile(workflowFile) || !GitHubRepoCoordinate.isValidRef(branchRef)) {
            return null
        }
        val runsUrl =
            "https://api.github.com/repos/${coord.owner}/${coord.repo}/actions/workflows/${workflowFile.trim()}/runs?branch=${branchRef.trim()}&per_page=1"
        val resp = httpClient.get(
            url = runsUrl,
            headers = mapOf(
                "Authorization" to "Bearer $pat",
                "Accept" to "application/vnd.github+json",
                "X-GitHub-Api-Version" to "2022-11-28"
            )
        ).getOrNull() ?: return null
        if (resp.statusCode !in 200..299) return null

        return runCatching {
            val root = JSONObject(resp.body)
            val first = root.optJSONArray("workflow_runs")?.optJSONObject(0) ?: return null
            val status = first.optString("status")
            val conclusion = first.optString("conclusion")
            val runId = first.optLong("id", 0L).takeIf { it > 0L }
            val htmlUrl = first.optString("html_url")
            val mappedState = when {
                status == "completed" && conclusion == "success" -> CloudBuildState.COMPLETED_SUCCESS
                status == "completed" -> CloudBuildState.COMPLETED_FAILURE
                else -> CloudBuildState.IN_PROGRESS
            }
            CloudBuildDispatchResult(
                state = mappedState,
                repoSlug = coord.slug,
                workflowFile = workflowFile,
                branch = branchRef,
                summary = "Workflow run #$runId: status=$status conclusion=${conclusion.ifBlank { "pending" }}",
                runId = runId,
                runUrl = htmlUrl
            )
        }.getOrNull()
    }
}
