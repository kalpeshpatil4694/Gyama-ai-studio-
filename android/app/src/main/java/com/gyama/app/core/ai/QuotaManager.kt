package com.gyama.app.core.ai

import com.gyama.app.data.local.dao.AiQuotaUsageDao
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.IsoFields

data class MonthlyUsageTotals(
    val monthKey: String,
    val requestCount: Int,
    val totalTokens: Long,
    val estimatedCostUsd: Double
)

/**
 * Unified Quota Manager & Reset-Aware Protection Engine.
 *
 * Guarantees:
 * - Never invents provider remaining balances or reset timestamps.
 * - Explicitly tags every metric as DOCUMENTED_LIMIT, ACCOUNT_VERIFIED_LIMIT,
 *   LIVE_REMAINING_QUOTA, ESTIMATED_USAGE, NOT_EXPOSED, or UNKNOWN.
 * - Preserves usage counters when provider/model metadata is refreshed.
 * - Records cooldown timestamps on HTTP 429 / quota exhaustion to prevent retry storms.
 * - Enforces documented monthly request/token limits and automatic UTC monthly period reset.
 */
class QuotaManager(
    private val quotaUsageDao: AiQuotaUsageDao? = null
) {

    fun currentDailyPeriodKey(nowMillis: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate().toString()

    fun currentMonthlyPeriodKey(nowMillis: Long = System.currentTimeMillis()): String {
        val d = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
        return "%04d-%02d".format(d.year, d.monthValue)
    }

    fun nextUtcDayResetMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val nextDay = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate().plusDays(1)
        return nextDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    fun nextUtcMonthResetMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val nextMonth = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
            .withDayOfMonth(1)
            .plusMonths(1)
        return nextMonth.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    fun monthlyUsageTotals(
        providerId: String,
        usageRecords: List<AiQuotaUsageEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): MonthlyUsageTotals {
        val monthKey = currentMonthlyPeriodKey(nowMillis)
        val matching = usageRecords.filter {
            it.providerId == providerId && isRecordInMonthlyPeriod(it.periodKey, monthKey)
        }
        return MonthlyUsageTotals(
            monthKey = monthKey,
            requestCount = matching.sumOf { it.requestCount },
            totalTokens = matching.sumOf { it.totalTokens },
            estimatedCostUsd = matching.sumOf { it.estimatedCostUsd }
        )
    }

    suspend fun recordSuccess(
        provider: AiProviderEntity,
        keyId: String,
        modelId: String,
        taskType: AiTaskType,
        response: AiResponse,
        estimatedCostUsd: Double = 0.0,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val dao = quotaUsageDao ?: return
        val periodKey = currentDailyPeriodKey(nowMillis)
        val existing = dao.findUsageRecord(provider.id, keyId, modelId, periodKey, taskType)
        val parsed = response.parsedQuota
        val promptTok = (response.promptTokens ?: 0).toLong()
        val compTok = (response.completionTokens ?: 0).toLong()
        val totTok = (response.totalTokens ?: (promptTok + compTok).toInt()).toLong()

        val updated = if (existing == null) {
            AiQuotaUsageEntity(
                providerId = provider.id,
                keyId = keyId,
                modelId = modelId,
                periodKey = periodKey,
                taskType = taskType,
                requestCount = 1,
                promptTokens = promptTok,
                completionTokens = compTok,
                totalTokens = totTok,
                estimatedCostUsd = estimatedCostUsd,
                providerRemainingRequests = parsed?.remainingRequests,
                providerLimitRequests = parsed?.limitRequests,
                providerRemainingTokens = parsed?.remainingTokens,
                providerLimitTokens = parsed?.limitTokens,
                resetAtMillis = parsed?.resetAtMillis ?: provider.quotaResetAt?.takeIf { it > nowMillis },
                lastErrorCode = null,
                cooldownUntilMillis = null,
                updatedAt = nowMillis
            )
        } else {
            existing.copy(
                requestCount = existing.requestCount + 1,
                promptTokens = existing.promptTokens + promptTok,
                completionTokens = existing.completionTokens + compTok,
                totalTokens = existing.totalTokens + totTok,
                estimatedCostUsd = existing.estimatedCostUsd + estimatedCostUsd,
                providerRemainingRequests = parsed?.remainingRequests ?: existing.providerRemainingRequests,
                providerLimitRequests = parsed?.limitRequests ?: existing.providerLimitRequests,
                providerRemainingTokens = parsed?.remainingTokens ?: existing.providerRemainingTokens,
                providerLimitTokens = parsed?.limitTokens ?: existing.providerLimitTokens,
                resetAtMillis = parsed?.resetAtMillis ?: existing.resetAtMillis?.takeIf { it > nowMillis },
                lastErrorCode = null,
                cooldownUntilMillis = null,
                updatedAt = nowMillis
            )
        }
        dao.upsertUsage(updated)
    }

    suspend fun recordFailure(
        provider: AiProviderEntity,
        keyId: String,
        modelId: String,
        taskType: AiTaskType,
        status: ProviderHealthStatus,
        httpCode: Int?,
        parsedQuota: ParsedRateLimitHeaders?,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        val cooldownMillis: Long? = when {
            status == ProviderHealthStatus.QUOTA_EXHAUSTED ->
                parsedQuota?.resetAtMillis ?: nextUtcDayResetMillis(nowMillis)
            status == ProviderHealthStatus.RATE_LIMITED || httpCode == 429 ->
                parsedQuota?.resetAtMillis ?: (nowMillis + DEFAULT_RATE_LIMIT_COOLDOWN_MS)
            (httpCode != null && httpCode >= 500) || status == ProviderHealthStatus.NETWORK_ERROR ->
                nowMillis + DEFAULT_OUTAGE_COOLDOWN_MS
            else -> null
        }
        val dao = quotaUsageDao ?: return cooldownMillis
        val periodKey = currentDailyPeriodKey(nowMillis)
        val existing = dao.findUsageRecord(provider.id, keyId, modelId, periodKey, taskType)

        val errCode = buildString {
            append(status.name)
            if (httpCode != null) append(" ($httpCode)")
        }

        val updated = (existing ?: AiQuotaUsageEntity(
            providerId = provider.id,
            keyId = keyId,
            modelId = modelId,
            periodKey = periodKey,
            taskType = taskType
        )).copy(
            providerRemainingRequests = parsedQuota?.remainingRequests ?: existing?.providerRemainingRequests,
            providerLimitRequests = parsedQuota?.limitRequests ?: existing?.providerLimitRequests,
            providerRemainingTokens = parsedQuota?.remainingTokens ?: existing?.providerRemainingTokens,
            providerLimitTokens = parsedQuota?.limitTokens ?: existing?.providerLimitTokens,
            resetAtMillis = parsedQuota?.resetAtMillis ?: cooldownMillis ?: existing?.resetAtMillis,
            lastErrorCode = errCode,
            cooldownUntilMillis = cooldownMillis,
            updatedAt = nowMillis
        )
        dao.upsertUsage(updated)
        return cooldownMillis
    }

    fun buildQuotaSnapshot(
        provider: AiProviderEntity,
        usageRecords: List<AiQuotaUsageEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): QuotaSnapshot {
        val providerUsage = usageRecords.filter { it.providerId == provider.id }
        val activeHeaderRecords = providerUsage.filter { rec ->
            (rec.providerRemainingRequests != null || rec.providerRemainingTokens != null || rec.providerLimitRequests != null) &&
                !isUsageResetElapsed(rec, nowMillis)
        }
        val latestWithHeaders = (activeHeaderRecords.ifEmpty {
            providerUsage.filter { it.providerRemainingRequests != null || it.providerRemainingTokens != null || it.providerLimitRequests != null }
        }).maxByOrNull { it.updatedAt }

        val rpmMetric = when {
            latestWithHeaders?.providerLimitRequests != null -> QuotaMetricValue(
                label = "RPM / Req Limit",
                valueText = "${latestWithHeaders.providerLimitRequests} req",
                sourceType = QuotaSourceType.ACCOUNT_VERIFIED_LIMIT
            )
            provider.rpmLimit != null -> QuotaMetricValue(
                label = "RPM Limit",
                valueText = "${provider.rpmLimit} RPM",
                sourceType = QuotaSourceType.DOCUMENTED_LIMIT
            )
            else -> QuotaMetricValue("RPM Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val rpdMetric = if (provider.rpdLimit != null) {
            QuotaMetricValue("RPD Limit", "${provider.rpdLimit} RPD", QuotaSourceType.DOCUMENTED_LIMIT)
        } else {
            QuotaMetricValue("RPD Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val tpmMetric = when {
            latestWithHeaders?.providerLimitTokens != null -> QuotaMetricValue(
                label = "TPM / Tok Limit",
                valueText = "${latestWithHeaders.providerLimitTokens} tok",
                sourceType = QuotaSourceType.ACCOUNT_VERIFIED_LIMIT
            )
            provider.tpmLimit != null -> QuotaMetricValue(
                label = "TPM Limit",
                valueText = "${provider.tpmLimit} TPM",
                sourceType = QuotaSourceType.DOCUMENTED_LIMIT
            )
            else -> QuotaMetricValue("TPM Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val tpdMetric = if (provider.tpdLimit != null) {
            QuotaMetricValue("TPD Limit", "${provider.tpdLimit} TPD", QuotaSourceType.DOCUMENTED_LIMIT)
        } else {
            QuotaMetricValue("TPD Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val monthly = monthlyUsageTotals(provider.id, providerUsage, nowMillis)
        val monthlyReqMetric = if (provider.monthlyRequestLimit != null) {
            QuotaMetricValue(
                label = "Monthly Req (${monthly.monthKey})",
                valueText = "${monthly.requestCount}/${provider.monthlyRequestLimit}",
                sourceType = QuotaSourceType.DOCUMENTED_LIMIT
            )
        } else if (monthly.requestCount > 0) {
            QuotaMetricValue(
                label = "Monthly Req (${monthly.monthKey})",
                valueText = "${monthly.requestCount} used (Limit: NOT EXPOSED)",
                sourceType = QuotaSourceType.ESTIMATED_USAGE
            )
        } else {
            QuotaMetricValue("Monthly Req Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val monthlyTokMetric = if (provider.monthlyTokenLimit != null) {
            QuotaMetricValue(
                label = "Monthly Tokens (${monthly.monthKey})",
                valueText = "${monthly.totalTokens}/${provider.monthlyTokenLimit}",
                sourceType = QuotaSourceType.DOCUMENTED_LIMIT
            )
        } else if (monthly.totalTokens > 0L) {
            QuotaMetricValue(
                label = "Monthly Tokens (${monthly.monthKey})",
                valueText = "${monthly.totalTokens} used (Limit: NOT EXPOSED)",
                sourceType = QuotaSourceType.ESTIMATED_USAGE
            )
        } else {
            QuotaMetricValue("Monthly Token Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val remainingReqMetric = if (latestWithHeaders?.providerRemainingRequests != null && !isUsageResetElapsed(latestWithHeaders, nowMillis)) {
            val lim = latestWithHeaders.providerLimitRequests?.let { "/$it" } ?: ""
            QuotaMetricValue(
                label = "Remaining Requests",
                valueText = "${latestWithHeaders.providerRemainingRequests}$lim",
                sourceType = QuotaSourceType.LIVE_REMAINING_QUOTA
            )
        } else {
            val todayKey = currentDailyPeriodKey(nowMillis)
            val todayReq = providerUsage.filter { it.periodKey == todayKey }.sumOf { it.requestCount }
            if (todayReq > 0) {
                QuotaMetricValue(
                    label = "Remaining Requests",
                    valueText = "NOT EXPOSED (Local est. today: $todayReq)",
                    sourceType = QuotaSourceType.ESTIMATED_USAGE
                )
            } else {
                QuotaMetricValue("Remaining Requests", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
            }
        }

        val remainingTokMetric = if (latestWithHeaders?.providerRemainingTokens != null && !isUsageResetElapsed(latestWithHeaders, nowMillis)) {
            val lim = latestWithHeaders.providerLimitTokens?.let { "/$it" } ?: ""
            QuotaMetricValue(
                label = "Remaining Tokens",
                valueText = "${latestWithHeaders.providerRemainingTokens}$lim",
                sourceType = QuotaSourceType.LIVE_REMAINING_QUOTA
            )
        } else {
            QuotaMetricValue("Remaining Tokens", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED)
        }

        val accountScopedUsage = providerUsage.filter { it.modelId.isBlank() }
        val latestAccountCooldown = accountScopedUsage
            .mapNotNull { it.cooldownUntilMillis }
            .maxOrNull()
        val latestAnyCooldown = providerUsage
            .mapNotNull { it.cooldownUntilMillis }
            .maxOrNull()
        val latestAccountWithHeaders = accountScopedUsage
            .filter { it.providerRemainingRequests != null || it.providerRemainingTokens != null || it.providerLimitRequests != null }
            .maxByOrNull { it.updatedAt }

        val nextMonthReset = nextUtcMonthResetMillis(nowMillis)
        val isMonthlyReqExhausted = provider.monthlyRequestLimit != null && monthly.requestCount >= provider.monthlyRequestLimit
        val isMonthlyTokExhausted = provider.monthlyTokenLimit != null && monthly.totalTokens >= provider.monthlyTokenLimit
        val isMonthlyExhausted = isMonthlyReqExhausted || isMonthlyTokExhausted

        val activeProviderQuotaReset = provider.quotaResetAt?.takeIf { it > nowMillis }
        val activeUsageReset = providerUsage.mapNotNull { it.resetAtMillis }.filter { it > nowMillis }.maxOrNull()
        val resetAt = when {
            isMonthlyExhausted -> maxOf(activeUsageReset ?: 0L, activeProviderQuotaReset ?: 0L, nextMonthReset)
            else -> activeUsageReset ?: activeProviderQuotaReset ?: provider.quotaResetAt
        }

        val isRateLimited = (latestAnyCooldown != null && latestAnyCooldown > nowMillis) ||
            (provider.healthStatus == ProviderHealthStatus.RATE_LIMITED &&
                (activeProviderQuotaReset != null || (provider.quotaResetAt == null && latestAnyCooldown == null)))

        val accountResetTracked = latestAccountCooldown != null || provider.quotaResetAt != null
        val effectiveAccountReset = maxOf(latestAccountCooldown ?: 0L, provider.quotaResetAt ?: 0L)
        val exhaustedByProviderState = provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED &&
            (!accountResetTracked || effectiveAccountReset > nowMillis)

        val accountHeaderZero = latestAccountWithHeaders?.providerRemainingRequests == 0 &&
            !isUsageResetElapsed(latestAccountWithHeaders, nowMillis) &&
            (latestAccountCooldown == null || latestAccountCooldown > nowMillis) &&
            (provider.quotaResetAt == null || provider.quotaResetAt > nowMillis)

        val isExhausted = exhaustedByProviderState || accountHeaderZero || isMonthlyExhausted

        return QuotaSnapshot(
            rpmLimit = rpmMetric,
            rpdLimit = rpdMetric,
            tpmLimit = tpmMetric,
            tpdLimit = tpdMetric,
            remainingRequests = remainingReqMetric,
            remainingTokens = remainingTokMetric,
            monthlyRequestLimit = monthlyReqMetric,
            monthlyTokenLimit = monthlyTokMetric,
            monthlyRequestsUsed = monthly.requestCount,
            monthlyTokensUsed = monthly.totalTokens,
            resetAtMillis = resetAt,
            isExhausted = isExhausted,
            isRateLimited = isRateLimited
        )
    }

    fun canFinishWithinQuota(
        provider: AiProviderEntity,
        model: AiModelEntity,
        usageRecords: List<AiQuotaUsageEntity>,
        requestedMaxTokens: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val monthly = monthlyUsageTotals(provider.id, usageRecords, nowMillis)
        if (provider.monthlyRequestLimit != null && monthly.requestCount >= provider.monthlyRequestLimit) {
            return false
        }
        if (provider.monthlyTokenLimit != null &&
            (monthly.totalTokens >= provider.monthlyTokenLimit ||
                (requestedMaxTokens > 0 && monthly.totalTokens + requestedMaxTokens.toLong() > provider.monthlyTokenLimit))
        ) {
            return false
        }

        val scopedUsage = usageRecords.filter {
            it.providerId == provider.id && (it.modelId == model.modelId || it.modelId.isBlank())
        }
        val activeCooldown = scopedUsage
            .mapNotNull { it.cooldownUntilMillis }
            .maxOrNull()
        if (activeCooldown != null && activeCooldown > nowMillis) {
            return false
        }
        if ((provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                provider.healthStatus == ProviderHealthStatus.RATE_LIMITED) &&
            provider.quotaResetAt != null &&
            provider.quotaResetAt > nowMillis
        ) {
            return false
        }
        val latest = scopedUsage.maxByOrNull { it.updatedAt }
        if (latest != null && !isUsageResetElapsed(latest, nowMillis)) {
            if (latest.providerRemainingRequests != null && latest.providerRemainingRequests <= 0) {
                return false
            }
            if (latest.providerRemainingTokens != null && latest.providerRemainingTokens < requestedMaxTokens) {
                return false
            }
        }
        return true
    }

    private fun isUsageResetElapsed(usage: AiQuotaUsageEntity, nowMillis: Long): Boolean {
        if (usage.cooldownUntilMillis != null && usage.cooldownUntilMillis <= nowMillis) {
            return true
        }
        if (usage.resetAtMillis != null && usage.resetAtMillis <= nowMillis) {
            return true
        }
        return false
    }

    companion object {
        const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60_000L
        const val DEFAULT_OUTAGE_COOLDOWN_MS = 30_000L

        fun currentMonthlyKey(nowMillis: Long): String {
            val d = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
            return "%04d-%02d".format(d.year, d.monthValue)
        }

        fun isRecordInMonthlyPeriod(periodKey: String, monthKey: String): Boolean =
            periodKey == monthKey || periodKey.startsWith("$monthKey-")

        fun nextUtcMonthResetAt(nowMillis: Long): Long {
            val nextMonth = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
                .withDayOfMonth(1)
                .plusMonths(1)
            return nextMonth.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }

        fun currentSpendPeriodKey(paidPeriod: String, timestampMillis: Long): String {
            val d = Instant.ofEpochMilli(timestampMillis).atZone(ZoneOffset.UTC).toLocalDate()
            return when (paidPeriod.trim().uppercase()) {
                "DAILY" -> d.toString()
                "WEEKLY" -> "%04d-W%02d".format(
                    d.get(IsoFields.WEEK_BASED_YEAR),
                    d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                )
                else -> "%04d-%02d".format(d.year, d.monthValue)
            }
        }
    }
}
