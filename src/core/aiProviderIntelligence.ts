import type {
  AiProviderEntitlement,
  AiProviderModel,
  AiProviderState,
  ModelAvailabilityStatus,
  ModelIntelligenceFilter,
  ModelIntelligenceState,
  QuotaSourceType,
} from '../types/gyama.ts';

export interface ProviderDetectionCandidate {
  providerId: string;
  displayName: string;
  confidence: 'HIGH' | 'MEDIUM' | 'LOW';
  reason: string;
}

export interface ModelPolicyResult {
  status: ModelAvailabilityStatus;
  intelligenceState: ModelIntelligenceState;
  inferenceVerified: boolean;
  retryEligible: boolean;
  quotaExposed: boolean;
  lastCheckedAt: number | null;
  lastSuccessfulInferenceAt: number | null;
  lastErrorCategory: string;
  successCount: number;
  failureCount: number;
  avgLatencyMs: number | null;
  eligibleForRouting: boolean;
  requiresPaidApproval: boolean;
  isBillable: boolean;
  pricingSummary: string;
  freeQuotaEligibility: 'ELIGIBLE' | 'PAID_ONLY' | 'UNKNOWN';
  entitlementSummary: string;
  remainingQuotaSummary: string;
  quotaSource: QuotaSourceType;
  explanation: string;
}

export const BUILT_IN_WEB_PROVIDERS: AiProviderState[] = [
  {
    id: 'google_gemini',
    displayName: 'Google Gemini (AI Studio)',
    isBuiltIn: true,
    baseUrl: 'https://generativelanguage.googleapis.com/v1beta',
    modelsEndpoint: '/models',
    apiFormat: 'GEMINI_COMPATIBLE',
    freeTierStatus: 'FREE_VERIFIED',
    connectionStatus: 'NOT_CONNECTED',
    hasKey: false,
    maskedKeyHint: null,
    isEnabled: true,
    isPaused: false,
    paidUsageEnabled: false,
    paidMaxSpendUsd: 0,
    paidSpentUsd: 0,
    paidHardCapSupported: false,
    rpmLimit: 15,
    rpdLimit: 1500,
    tpmLimit: 250000,
    remainingRequests: null,
    remainingTokens: null,
    resetAtMillis: null,
    cooldownUntilMillis: null,
    lastRefreshAt: null,
    lastError: null,
  },
  {
    id: 'groq',
    displayName: 'Groq Cloud',
    isBuiltIn: true,
    baseUrl: 'https://api.groq.com/openai/v1',
    modelsEndpoint: '/models',
    apiFormat: 'OPENAI_COMPATIBLE',
    freeTierStatus: 'FREE_VERIFIED',
    connectionStatus: 'NOT_CONNECTED',
    hasKey: false,
    maskedKeyHint: null,
    isEnabled: true,
    isPaused: false,
    paidUsageEnabled: false,
    paidMaxSpendUsd: 0,
    paidSpentUsd: 0,
    paidHardCapSupported: false,
    rpmLimit: 30,
    rpdLimit: 1000,
    tpmLimit: 12000,
    remainingRequests: null,
    remainingTokens: null,
    resetAtMillis: null,
    cooldownUntilMillis: null,
    lastRefreshAt: null,
    lastError: null,
  },
  {
    id: 'cerebras',
    displayName: 'Cerebras Inference',
    isBuiltIn: true,
    baseUrl: 'https://api.cerebras.ai/v1',
    modelsEndpoint: '/models',
    apiFormat: 'OPENAI_COMPATIBLE',
    freeTierStatus: 'FREE_VERIFIED',
    connectionStatus: 'NOT_CONNECTED',
    hasKey: false,
    maskedKeyHint: null,
    isEnabled: true,
    isPaused: false,
    paidUsageEnabled: false,
    paidMaxSpendUsd: 0,
    paidSpentUsd: 0,
    paidHardCapSupported: false,
    rpmLimit: 30,
    rpdLimit: 14400,
    tpmLimit: 60000,
    remainingRequests: null,
    remainingTokens: null,
    resetAtMillis: null,
    cooldownUntilMillis: null,
    lastRefreshAt: null,
    lastError: null,
  },
  {
    id: 'openrouter_free',
    displayName: 'OpenRouter',
    isBuiltIn: true,
    baseUrl: 'https://openrouter.ai/api/v1',
    modelsEndpoint: '/models',
    apiFormat: 'OPENAI_COMPATIBLE',
    freeTierStatus: 'FREE_LIMITED',
    connectionStatus: 'NOT_CONNECTED',
    hasKey: false,
    maskedKeyHint: null,
    isEnabled: true,
    isPaused: false,
    paidUsageEnabled: false,
    paidMaxSpendUsd: 0,
    paidSpentUsd: 0,
    paidHardCapSupported: true,
    rpmLimit: 20,
    rpdLimit: 50,
    tpmLimit: null,
    remainingRequests: null,
    remainingTokens: null,
    resetAtMillis: null,
    cooldownUntilMillis: null,
    lastRefreshAt: null,
    lastError: null,
  },
  {
    id: 'openai',
    displayName: 'OpenAI',
    isBuiltIn: true,
    baseUrl: 'https://api.openai.com/v1',
    modelsEndpoint: '/models',
    apiFormat: 'OPENAI_COMPATIBLE',
    freeTierStatus: 'PAID_ONLY',
    connectionStatus: 'NOT_CONNECTED',
    hasKey: false,
    maskedKeyHint: null,
    isEnabled: false,
    isPaused: false,
    paidUsageEnabled: false,
    paidMaxSpendUsd: 0,
    paidSpentUsd: 0,
    paidHardCapSupported: true,
    rpmLimit: null,
    rpdLimit: null,
    tpmLimit: null,
    remainingRequests: null,
    remainingTokens: null,
    resetAtMillis: null,
    cooldownUntilMillis: null,
    lastRefreshAt: null,
    lastError: null,
  },
  {
    id: 'anthropic',
    displayName: 'Anthropic Claude',
    isBuiltIn: true,
    baseUrl: 'https://api.anthropic.com/v1',
    modelsEndpoint: '/models',
    apiFormat: 'ANTHROPIC_COMPATIBLE',
    freeTierStatus: 'PAID_ONLY',
    connectionStatus: 'NOT_CONNECTED',
    hasKey: false,
    maskedKeyHint: null,
    isEnabled: false,
    isPaused: false,
    paidUsageEnabled: false,
    paidMaxSpendUsd: 0,
    paidSpentUsd: 0,
    paidHardCapSupported: true,
    rpmLimit: null,
    rpdLimit: null,
    tpmLimit: null,
    remainingRequests: null,
    remainingTokens: null,
    resetAtMillis: null,
    cooldownUntilMillis: null,
    lastRefreshAt: null,
    lastError: null,
  },
];

export function maskApiKey(secret: string): string {
  const clean = secret.trim();
  if (clean.length <= 4) return '••••';
  return `••••${clean.slice(-4)}`;
}

export function redactApiSecrets(message: string, rawSecret?: string): string {
  let out = message;
  if (rawSecret && rawSecret.trim()) {
    out = out.split(rawSecret.trim()).join('[REDACTED]');
  }
  return out.replace(
    /(Bearer\s+[A-Za-z0-9._\-+/=]{8,}|AIza[A-Za-z0-9_\-]{16,}|gsk_[A-Za-z0-9_\-]{12,}|sk-[A-Za-z0-9_\-]{12,}|csk-[A-Za-z0-9_\-]{12,}|github_pat_[A-Za-z0-9_\-]{12,})/gi,
    '[REDACTED]'
  );
}

export function identifyProviderFromApiKey(rawSecret: string): ProviderDetectionCandidate[] {
  const key = rawSecret.trim();
  if (!key) return [];
  if (key.startsWith('AIza')) {
    return [{ providerId: 'google_gemini', displayName: 'Google Gemini (AI Studio)', confidence: 'HIGH', reason: 'AIza... key prefix' }];
  }
  if (key.startsWith('gsk_')) {
    return [{ providerId: 'groq', displayName: 'Groq Cloud', confidence: 'HIGH', reason: 'gsk_... key prefix' }];
  }
  if (key.startsWith('csk-')) {
    return [{ providerId: 'cerebras', displayName: 'Cerebras Inference', confidence: 'HIGH', reason: 'csk-... key prefix' }];
  }
  if (key.startsWith('sk-or-')) {
    return [{ providerId: 'openrouter_free', displayName: 'OpenRouter', confidence: 'HIGH', reason: 'sk-or-... key prefix' }];
  }
  if (key.startsWith('sk-ant-')) {
    return [{ providerId: 'anthropic', displayName: 'Anthropic Claude', confidence: 'HIGH', reason: 'sk-ant-... key prefix' }];
  }
  if (key.startsWith('sk-proj-') || key.startsWith('sk-')) {
    return [{ providerId: 'openai', displayName: 'OpenAI', confidence: key.startsWith('sk-proj-') ? 'HIGH' : 'MEDIUM', reason: 'OpenAI sk-... prefix' }];
  }
  return [{ providerId: 'google_gemini', displayName: 'Custom / Unprefixed Key', confidence: 'LOW', reason: 'Select target provider manually' }];
}

function entitlementCoversModel(ent: AiProviderEntitlement, modelId: string): boolean {
  const csv = ent.includedModelsCsv.trim();
  if (!csv || csv === '*') return true;
  const clean = modelId.trim().toLowerCase();
  return csv
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean)
    .some((p) => p === '*' || clean === p || (p.endsWith('*') && clean.startsWith(p.slice(0, -1))));
}

export function isLikelyNonChatModelId(modelId: string): boolean {
  const clean = modelId.trim().toLowerCase();
  if (!clean) return false;
  return (
    clean.includes('whisper') ||
    clean.includes('tts') ||
    clean.includes('prompt-guard') ||
    clean.includes('llama-guard') ||
    clean.includes('safeguard') ||
    clean.includes('guard') ||
    clean.includes('embed') ||
    clean.includes('rerank') ||
    clean.includes('moderation') ||
    clean.includes('dall-e') ||
    clean.includes('imagen') ||
    clean.includes('veo') ||
    clean.includes('lyria') ||
    clean.includes('realtime') ||
    clean.includes('audio-preview') ||
    clean.includes('transcribe') ||
    clean.includes('speech')
  );
}

export function classifyDiscoveredWebModel(
  provider: AiProviderState,
  rawItem: Record<string, unknown>,
  existing?: AiProviderModel,
  idx: number = 0
): AiProviderModel | null {
  const rawId = String(rawItem.id ?? rawItem.name ?? '').replace(/^models\//, '').trim();
  if (!rawId) return null;
  const cleanLower = rawId.toLowerCase();
  const genMethods = Array.isArray(rawItem.supportedGenerationMethods)
    ? (rawItem.supportedGenerationMethods as unknown[]).map((m) => String(m))
    : null;
  const geminiChatCapable =
    genMethods === null || genMethods.some((m) => m === 'generateContent' || m === 'streamGenerateContent');
  const nonChatById = isLikelyNonChatModelId(rawId);
  const isChatCapable = geminiChatCapable && !nonChatById;

  const pricing = rawItem.pricing as Record<string, unknown> | undefined;
  const inPriceRaw = pricing?.prompt !== undefined ? Number(pricing.prompt) * 1_000_000 : null;
  const outPriceRaw = pricing?.completion !== undefined ? Number(pricing.completion) * 1_000_000 : null;
  const inPrice = inPriceRaw !== null && Number.isFinite(inPriceRaw) ? inPriceRaw : existing?.inputPricePerMillionUsd ?? null;
  const outPrice = outPriceRaw !== null && Number.isFinite(outPriceRaw) ? outPriceRaw : existing?.outputPricePerMillionUsd ?? null;

  const isFreeOpenRouter =
    provider.id === 'openrouter_free' &&
    (rawId.endsWith(':free') || (inPrice === 0 && (outPrice ?? 0) === 0));
  const hasPositivePaidPrice = (inPrice !== null && inPrice > 0) || (outPrice !== null && outPrice > 0);
  const autoFreeOnVerifiedProvider =
    provider.id !== 'openrouter_free' &&
    (provider.freeTierStatus === 'FREE_VERIFIED' || provider.freeTierStatus === 'FREE_LIMITED') &&
    isChatCapable &&
    !hasPositivePaidPrice;

  const freeVerified = isFreeOpenRouter || autoFreeOnVerifiedProvider || Boolean(existing?.isFreeVerified);

  const family =
    cleanLower.includes('gpt-oss')
      ? 'GPT-OSS'
      : cleanLower.includes('gemini')
        ? 'Gemini'
        : cleanLower.includes('llama')
          ? 'Llama'
          : cleanLower.includes('qwen')
            ? 'Qwen'
            : cleanLower.includes('deepseek')
              ? 'DeepSeek'
              : cleanLower.includes('gemma')
                ? 'Gemma'
                : cleanLower.includes('kimi')
                  ? 'Kimi'
                  : existing?.modelFamily ?? '';

  return {
    id: `${provider.id}::${rawId}`,
    providerId: provider.id,
    modelId: rawId,
    displayName: String(rawItem.displayName ?? rawItem.display_name ?? rawItem.name ?? rawId),
    modelFamily: family,
    contextWindow:
      Number(rawItem.context_window ?? rawItem.context_length ?? rawItem.inputTokenLimit ?? 0) ||
      existing?.contextWindow ||
      null,
    maxOutputTokens:
      Number(rawItem.max_output_tokens ?? rawItem.outputTokenLimit ?? 0) ||
      existing?.maxOutputTokens ||
      null,
    inputPricePerMillionUsd: inPrice,
    outputPricePerMillionUsd: outPrice,
    freeTierEligible:
      freeVerified ? true : provider.freeTierStatus === 'PAID_ONLY' ? false : existing?.freeTierEligible ?? null,
    isFreeVerified: freeVerified,
    isEnabled: existing ? existing.isEnabled && isChatCapable : isChatCapable,
    isDefault: existing ? existing.isDefault : idx === 0 && isChatCapable,
    isDiscovered: true,
    isChatCapable,
    supportedEndpoint: provider.apiFormat === 'GEMINI_COMPATIBLE' ? ':generateContent' : '/chat/completions',
    supportsStreaming: existing?.supportsStreaming ?? isChatCapable,
    supportsJsonMode: existing?.supportsJsonMode ?? isChatCapable,
    supportsTools: existing?.supportsTools ?? false,
    supportsVision: existing?.supportsVision ?? (cleanLower.includes('vision') || cleanLower.includes('gemini')),
    supportsAudio: cleanLower.includes('whisper') || cleanLower.includes('tts') || cleanLower.includes('audio'),
    supportsEmbeddings: cleanLower.includes('embed'),
    supportsReasoning: cleanLower.includes('gpt-oss') || cleanLower.includes('r1') || cleanLower.includes('qwq') || cleanLower.includes('thinking'),
    paidUsageApproved: existing?.paidUsageApproved ?? false,
    paidMaxSpendUsd: existing?.paidMaxSpendUsd ?? 0,
    paidSpentUsd: existing?.paidSpentUsd ?? 0,
    lastVerifiedAt: Date.now(),
    lastTestStatus: existing?.lastTestStatus ?? 'NOT_CONNECTED',
    lastCheckedAt: existing?.lastCheckedAt ?? null,
    lastSuccessfulInferenceAt: existing?.lastSuccessfulInferenceAt ?? null,
    lastErrorCategory: existing?.lastErrorCategory === 'MODEL_RETIRED' ? '' : existing?.lastErrorCategory ?? '',
    retryEligible: existing?.lastErrorCategory === 'MODEL_RETIRED' ? true : existing?.retryEligible ?? isChatCapable,
    successCount: existing?.successCount ?? 0,
    failureCount: existing?.failureCount ?? 0,
    avgLatencyMs: existing?.avgLatencyMs ?? null,
    cooldownUntilMillis: existing?.cooldownUntilMillis ?? null,
    lastTestError: existing?.lastErrorCategory === 'MODEL_RETIRED' ? null : existing?.lastTestError ?? null,
    unavailableReason: existing?.lastErrorCategory === 'MODEL_RETIRED' ? null : existing?.unavailableReason ?? null,
  };
}

export function evaluateModelPolicy(
  provider: AiProviderState,
  model: AiProviderModel,
  entitlements: AiProviderEntitlement[] = [],
  nowMillis: number = Date.now()
): ModelPolicyResult {
  const pricingSummary =
    model.inputPricePerMillionUsd === 0 && (model.outputPricePerMillionUsd ?? 0) === 0
      ? '$0 / 1M tok'
      : model.inputPricePerMillionUsd !== null
        ? `$${model.inputPricePerMillionUsd.toFixed(3)} in / $${(model.outputPricePerMillionUsd ?? model.inputPricePerMillionUsd).toFixed(3)} out per 1M`
        : 'UNKNOWN';

  const freeQuotaEligibility: ModelPolicyResult['freeQuotaEligibility'] =
    model.freeTierEligible === true || model.isFreeVerified
      ? 'ELIGIBLE'
      : model.freeTierEligible === false || provider.freeTierStatus === 'PAID_ONLY'
        ? 'PAID_ONLY'
        : 'UNKNOWN';

  const quotaExposed = provider.remainingRequests !== null || provider.remainingTokens !== null;
  const quotaSource: QuotaSourceType =
    quotaExposed
      ? 'LIVE_REMAINING_QUOTA'
      : provider.rpmLimit !== null || provider.rpdLimit !== null
        ? 'DOCUMENTED_LIMIT'
        : 'NOT_EXPOSED';

  const remainingQuotaSummary =
    provider.remainingRequests !== null
      ? `Remaining req: ${provider.remainingRequests}`
      : provider.rpmLimit !== null || provider.rpdLimit !== null
        ? `Doc limit: ${provider.rpmLimit ?? '?'} RPM / ${provider.rpdLimit ?? '?'} RPD (Live: NOT EXPOSED)`
        : 'NOT EXPOSED';

  const activeEnts = entitlements.filter(
    (e) =>
      e.providerId === provider.id &&
      (e.verificationStatus === 'API_VERIFIED' || e.verificationStatus === 'USER_DECLARED_NOT_VERIFIED') &&
      (e.validUntil === null || e.validUntil > nowMillis) &&
      entitlementCoversModel(e, model.modelId)
  );
  const subEnt = activeEnts.find(
    (e) => e.planType === 'SUBSCRIPTION' || e.planType === 'PRO_DEVELOPER_PLAN' || e.planType === 'ORGANIZATION_PLAN'
  );
  const credEnt = activeEnts.find(
    (e) =>
      (e.planType === 'PREPAID_CREDITS' || e.planType === 'PROMOTIONAL_CREDITS') &&
      e.creditsRemainingUsd !== null &&
      e.creditsRemainingUsd > 0
  );
  const freeEnt = activeEnts.find((e) => e.planType === 'FREE_PLAN');

  const entSummary = subEnt
    ? `${subEnt.planName} (${subEnt.verificationStatus})`
    : credEnt
      ? `${credEnt.planName} ($${(credEnt.creditsRemainingUsd ?? 0).toFixed(2)})`
      : freeEnt
        ? `${freeEnt.planName} (${freeEnt.verificationStatus})`
        : 'None';

  const lastCheckedAt = model.lastCheckedAt ?? null;
  const lastSuccessfulInferenceAt = model.lastSuccessfulInferenceAt ?? null;
  const inferenceVerified = lastSuccessfulInferenceAt !== null;
  const lastErrorCategory = model.lastErrorCategory ?? '';
  const successCount = model.successCount ?? 0;
  const failureCount = model.failureCount ?? 0;
  const avgLatencyMs = model.avgLatencyMs ?? null;
  const baseTelemetry = {
    inferenceVerified,
    quotaExposed,
    lastCheckedAt,
    lastSuccessfulInferenceAt,
    lastErrorCategory,
    successCount,
    failureCount,
    avgLatencyMs,
    pricingSummary,
    entitlementSummary: entSummary,
    remainingQuotaSummary,
    quotaSource,
  };

  if (model.isChatCapable === false || isLikelyNonChatModelId(model.modelId)) {
    return {
      ...baseTelemetry,
      status: 'UNSUPPORTED_CAPABILITY',
      intelligenceState: 'UNSUPPORTED_CAPABILITY',
      retryEligible: false,
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: false,
      freeQuotaEligibility,
      explanation: 'Non-chat / specialized endpoint (Whisper, TTS, guardrail, or embeddings) excluded from chat routing.',
    };
  }

  if (!provider.hasKey || provider.connectionStatus === 'INVALID_KEY') {
    return {
      ...baseTelemetry,
      status: 'INVALID_KEY',
      intelligenceState: 'INVALID_CREDENTIALS',
      retryEligible: false,
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      freeQuotaEligibility,
      explanation: `No valid API key active for ${provider.displayName}.`,
    };
  }

  if (model.unavailableReason || lastErrorCategory === 'MODEL_RETIRED' || lastErrorCategory === 'INVALID_REQUEST') {
    return {
      ...baseTelemetry,
      status: 'UNAVAILABLE',
      intelligenceState: 'BLOCKED',
      retryEligible: model.retryEligible ?? false,
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      freeQuotaEligibility,
      explanation: model.unavailableReason || `Model blocked (${lastErrorCategory}).`,
    };
  }

  if (model.cooldownUntilMillis && model.cooldownUntilMillis > nowMillis) {
    const isRate = lastErrorCategory === 'RATE_LIMIT_429';
    return {
      ...baseTelemetry,
      status: isRate ? 'RATE_LIMITED' : 'UNAVAILABLE',
      intelligenceState: isRate ? 'RATE_LIMITED' : 'TEMPORARILY_UNAVAILABLE',
      retryEligible: true,
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      freeQuotaEligibility,
      explanation: isRate
        ? `Model ${model.modelId} is cooling down after HTTP 429; sibling models remain unaffected.`
        : `Model ${model.modelId} temporarily unavailable (${lastErrorCategory || 'OUTAGE'}); retry eligible after cooldown.`,
    };
  }

  const hasExpiredProviderCooldown = provider.cooldownUntilMillis !== null && provider.cooldownUntilMillis <= nowMillis;
  if (
    (provider.cooldownUntilMillis !== null && provider.cooldownUntilMillis > nowMillis) ||
    (!hasExpiredProviderCooldown &&
      (provider.connectionStatus === 'RATE_LIMITED' || provider.connectionStatus === 'QUOTA_EXHAUSTED'))
  ) {
    return {
      ...baseTelemetry,
      status: 'RATE_LIMITED',
      intelligenceState: 'RATE_LIMITED',
      retryEligible: true,
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      freeQuotaEligibility,
      explanation: `Provider ${provider.displayName} is rate-limited or quota exhausted.`,
    };
  }

  if (
    (freeQuotaEligibility === 'ELIGIBLE' && provider.freeTierStatus !== 'PAID_ONLY') ||
    freeEnt !== undefined
  ) {
    return {
      ...baseTelemetry,
      status: 'READY_FREE_QUOTA',
      intelligenceState: inferenceVerified ? 'ACTIVE' : 'CHECKING',
      retryEligible: true,
      eligibleForRouting: true,
      requiresPaidApproval: false,
      isBillable: false,
      freeQuotaEligibility: 'ELIGIBLE',
      explanation: inferenceVerified
        ? 'Verified-free model with successful live inference.'
        : 'Usable within free quota (live inference not yet verified).',
    };
  }

  if (subEnt) {
    return {
      ...baseTelemetry,
      status: 'READY_SUBSCRIPTION',
      intelligenceState: inferenceVerified ? 'ACTIVE' : 'CHECKING',
      retryEligible: true,
      eligibleForRouting: true,
      requiresPaidApproval: false,
      isBillable: false,
      freeQuotaEligibility,
      explanation: `Covered by ${subEnt.planName} (${subEnt.verificationStatus}).`,
    };
  }

  if (credEnt) {
    return {
      ...baseTelemetry,
      status: 'READY_CREDITS',
      intelligenceState: inferenceVerified ? 'ACTIVE' : 'CHECKING',
      retryEligible: true,
      eligibleForRouting: true,
      requiresPaidApproval: false,
      isBillable: false,
      freeQuotaEligibility,
      explanation: `Covered by ${credEnt.planName}.`,
    };
  }

  if (freeQuotaEligibility === 'UNKNOWN' && model.inputPricePerMillionUsd === null) {
    return {
      ...baseTelemetry,
      status: 'UNKNOWN_CHECKING',
      intelligenceState: 'UNKNOWN_COST',
      retryEligible: true,
      eligibleForRouting: false,
      requiresPaidApproval: true,
      isBillable: false,
      freeQuotaEligibility,
      explanation: 'Pricing and free-tier eligibility not yet verified; verify or register an entitlement.',
    };
  }

  const paidCapOk =
    (provider.paidUsageEnabled && provider.paidMaxSpendUsd > 0 && provider.paidSpentUsd < provider.paidMaxSpendUsd) ||
    (model.paidUsageApproved && model.paidMaxSpendUsd > 0 && model.paidSpentUsd < model.paidMaxSpendUsd);

  return {
    ...baseTelemetry,
    status: 'PAID_APPROVAL_REQUIRED',
    intelligenceState: paidCapOk ? (inferenceVerified ? 'ACTIVE' : 'CHECKING') : 'PAID_APPROVAL_REQUIRED',
    retryEligible: paidCapOk,
    eligibleForRouting: paidCapOk,
    requiresPaidApproval: !paidCapOk,
    isBillable: true,
    freeQuotaEligibility,
    explanation: paidCapOk
      ? 'Paid usage explicitly authorized within spending cap.'
      : 'Billable model; paid usage disabled by default until explicitly authorized with a cap.',
  };
}

export function matchesWebIntelligenceFilter(
  policy: ModelPolicyResult,
  filter: ModelIntelligenceFilter
): boolean {
  switch (filter) {
    case 'ALL':
      return true;
    case 'ACTIVE':
      return policy.intelligenceState === 'ACTIVE';
    case 'CHECKING':
      return (
        policy.intelligenceState === 'CHECKING' ||
        policy.intelligenceState === 'UNKNOWN_COST' ||
        policy.status === 'UNKNOWN_CHECKING'
      );
    case 'RATE_LIMITED':
      return policy.intelligenceState === 'RATE_LIMITED' || policy.status === 'RATE_LIMITED';
    case 'UNAVAILABLE':
      return (
        policy.intelligenceState === 'BLOCKED' ||
        policy.intelligenceState === 'TEMPORARILY_UNAVAILABLE' ||
        policy.intelligenceState === 'INVALID_CREDENTIALS' ||
        policy.intelligenceState === 'UNSUPPORTED_CAPABILITY'
      );
    case 'PAID_OR_CREDITS':
      return (
        policy.intelligenceState === 'PAID_APPROVAL_REQUIRED' ||
        policy.status === 'PAID_APPROVAL_REQUIRED' ||
        policy.status === 'READY_CREDITS' ||
        policy.status === 'READY_SUBSCRIPTION' ||
        policy.isBillable
      );
  }
}

export function selectOrderedSmartRouteCandidates(
  providers: AiProviderState[],
  models: AiProviderModel[],
  entitlements: AiProviderEntitlement[],
  options: { requireJsonMode?: boolean; allowBillable?: boolean; minContextWindow?: number } = {},
  nowMillis: number = Date.now()
): Array<{ provider: AiProviderState; model: AiProviderModel; policy: ModelPolicyResult }> {
  const rankMap: Record<ModelAvailabilityStatus, number> = {
    READY_FREE_QUOTA: 0,
    READY_SUBSCRIPTION: 1,
    READY_CREDITS: 2,
    PAID_APPROVAL_REQUIRED: 3,
    UNKNOWN_CHECKING: 9,
    UNAVAILABLE: 9,
    INVALID_KEY: 9,
    RATE_LIMITED: 9,
    UNSUPPORTED_CAPABILITY: 9,
  };

  const candidates: Array<{ provider: AiProviderState; model: AiProviderModel; policy: ModelPolicyResult }> = [];
  for (const provider of providers) {
    if (!provider.isEnabled || provider.isPaused || !provider.hasKey) continue;
    for (const model of models) {
      if (model.providerId !== provider.id || !model.isEnabled) continue;
      if (model.isChatCapable === false || isLikelyNonChatModelId(model.modelId)) continue;
      if (options.requireJsonMode && !model.supportsJsonMode) continue;
      if (options.minContextWindow && model.contextWindow !== null && model.contextWindow < options.minContextWindow) {
        continue;
      }
      const policy = evaluateModelPolicy(provider, model, entitlements, nowMillis);
      if (!policy.eligibleForRouting) continue;
      if (policy.isBillable) {
        if (!options.allowBillable) continue;
        if (policy.requiresPaidApproval) continue;
        const hasProviderCap =
          provider.paidUsageEnabled &&
          provider.paidMaxSpendUsd > 0 &&
          provider.paidSpentUsd < provider.paidMaxSpendUsd;
        const hasModelCap =
          model.paidUsageApproved &&
          model.paidMaxSpendUsd > 0 &&
          model.paidSpentUsd < model.paidMaxSpendUsd;
        if (!hasProviderCap && !hasModelCap) continue;
      }
      candidates.push({ provider, model, policy });
    }
  }

  candidates.sort((a, b) => {
    const rDiff = rankMap[a.policy.status] - rankMap[b.policy.status];
    if (rDiff !== 0) return rDiff;
    const inferDiff = Number(b.policy.inferenceVerified) - Number(a.policy.inferenceVerified);
    if (inferDiff !== 0) return inferDiff;
    const defDiff = Number(b.model.isDefault) - Number(a.model.isDefault);
    if (defDiff !== 0) return defDiff;
    const scoreA = (a.policy.successCount - a.policy.failureCount * 2);
    const scoreB = (b.policy.successCount - b.policy.failureCount * 2);
    if (scoreA !== scoreB) return scoreB - scoreA;
    return (a.policy.avgLatencyMs ?? 999999) - (b.policy.avgLatencyMs ?? 999999);
  });

  return candidates;
}

export function selectSmartRouteCandidate(
  providers: AiProviderState[],
  models: AiProviderModel[],
  entitlements: AiProviderEntitlement[],
  options: { requireJsonMode?: boolean; allowBillable?: boolean; minContextWindow?: number } = {},
  nowMillis: number = Date.now()
): { provider: AiProviderState; model: AiProviderModel; policy: ModelPolicyResult } | null {
  return selectOrderedSmartRouteCandidates(providers, models, entitlements, options, nowMillis)[0] ?? null;
}
