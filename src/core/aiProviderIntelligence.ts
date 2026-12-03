import type {
  AiProviderEntitlement,
  AiProviderModel,
  AiProviderState,
  ModelAvailabilityStatus,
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

  const quotaSource: QuotaSourceType =
    provider.remainingRequests !== null || provider.remainingTokens !== null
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
      e.verificationStatus !== 'EXPIRED' &&
      (e.validUntil === null || e.validUntil > nowMillis) &&
      entitlementCoversModel(e, model.modelId)
  );
  const subEnt = activeEnts.find(
    (e) => e.planType === 'SUBSCRIPTION' || e.planType === 'PRO_DEVELOPER_PLAN' || e.planType === 'ORGANIZATION_PLAN'
  );
  const credEnt = activeEnts.find(
    (e) => (e.planType === 'PREPAID_CREDITS' || e.planType === 'PROMOTIONAL_CREDITS') && (e.creditsRemainingUsd === null || e.creditsRemainingUsd > 0)
  );
  const freeEnt = activeEnts.find((e) => e.planType === 'FREE_PLAN');

  const entSummary = subEnt
    ? `${subEnt.planName} (${subEnt.verificationStatus})`
    : credEnt
      ? `${credEnt.planName} ($${(credEnt.creditsRemainingUsd ?? 0).toFixed(2)})`
      : freeEnt
        ? `${freeEnt.planName} (${freeEnt.verificationStatus})`
        : 'None';

  if (!provider.hasKey || provider.connectionStatus === 'INVALID_KEY') {
    return {
      status: 'INVALID_KEY',
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      pricingSummary,
      freeQuotaEligibility,
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: `No valid API key active for ${provider.displayName}.`,
    };
  }

  if (model.unavailableReason) {
    return {
      status: 'UNAVAILABLE',
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      pricingSummary,
      freeQuotaEligibility,
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: model.unavailableReason,
    };
  }

  if (
    provider.connectionStatus === 'RATE_LIMITED' ||
    provider.connectionStatus === 'QUOTA_EXHAUSTED' ||
    (provider.cooldownUntilMillis !== null && provider.cooldownUntilMillis > nowMillis)
  ) {
    return {
      status: 'RATE_LIMITED',
      eligibleForRouting: false,
      requiresPaidApproval: false,
      isBillable: freeQuotaEligibility === 'PAID_ONLY',
      pricingSummary,
      freeQuotaEligibility,
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: `Provider ${provider.displayName} is rate-limited or quota exhausted.`,
    };
  }

  if (
    (freeQuotaEligibility === 'ELIGIBLE' && provider.freeTierStatus !== 'PAID_ONLY') ||
    freeEnt !== undefined
  ) {
    return {
      status: 'READY_FREE_QUOTA',
      eligibleForRouting: true,
      requiresPaidApproval: false,
      isBillable: false,
      pricingSummary,
      freeQuotaEligibility: 'ELIGIBLE',
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: 'Usable within free quota (paid public pricing applies only to billed accounts).',
    };
  }

  if (subEnt) {
    return {
      status: 'READY_SUBSCRIPTION',
      eligibleForRouting: true,
      requiresPaidApproval: false,
      isBillable: false,
      pricingSummary,
      freeQuotaEligibility,
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: `Covered by ${subEnt.planName} (${subEnt.verificationStatus}).`,
    };
  }

  if (credEnt) {
    return {
      status: 'READY_CREDITS',
      eligibleForRouting: true,
      requiresPaidApproval: false,
      isBillable: false,
      pricingSummary,
      freeQuotaEligibility,
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: `Covered by ${credEnt.planName}.`,
    };
  }

  if (freeQuotaEligibility === 'UNKNOWN' && model.inputPricePerMillionUsd === null) {
    return {
      status: 'UNKNOWN_CHECKING',
      eligibleForRouting: false,
      requiresPaidApproval: true,
      isBillable: false,
      pricingSummary,
      freeQuotaEligibility,
      entitlementSummary: entSummary,
      remainingQuotaSummary,
      quotaSource,
      explanation: 'Pricing and free-tier eligibility not yet verified; verify or register an entitlement.',
    };
  }

  const paidCapOk =
    (provider.paidUsageEnabled && provider.paidMaxSpendUsd > 0 && provider.paidSpentUsd < provider.paidMaxSpendUsd) ||
    (model.paidUsageApproved && model.paidMaxSpendUsd > 0 && model.paidSpentUsd < model.paidMaxSpendUsd);

  return {
    status: 'PAID_APPROVAL_REQUIRED',
    eligibleForRouting: paidCapOk,
    requiresPaidApproval: !paidCapOk,
    isBillable: true,
    pricingSummary,
    freeQuotaEligibility,
    entitlementSummary: entSummary,
    remainingQuotaSummary,
    quotaSource,
    explanation: paidCapOk
      ? 'Paid usage explicitly authorized within spending cap.'
      : 'Billable model; paid usage disabled by default until explicitly authorized with a cap.',
  };
}

export function selectSmartRouteCandidate(
  providers: AiProviderState[],
  models: AiProviderModel[],
  entitlements: AiProviderEntitlement[],
  options: { requireJsonMode?: boolean; allowBillable?: boolean; minContextWindow?: number } = {},
  nowMillis: number = Date.now()
): { provider: AiProviderState; model: AiProviderModel; policy: ModelPolicyResult } | null {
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
      if (options.requireJsonMode && !model.supportsJsonMode) continue;
      if (options.minContextWindow && model.contextWindow !== null && model.contextWindow < options.minContextWindow) {
        continue;
      }
      const policy = evaluateModelPolicy(provider, model, entitlements, nowMillis);
      if (!policy.eligibleForRouting) continue;
      if (policy.isBillable && !options.allowBillable && !provider.paidUsageEnabled && !model.paidUsageApproved) {
        continue;
      }
      candidates.push({ provider, model, policy });
    }
  }

  candidates.sort((a, b) => {
    const rDiff = rankMap[a.policy.status] - rankMap[b.policy.status];
    if (rDiff !== 0) return rDiff;
    return Number(b.model.isDefault) - Number(a.model.isDefault);
  });

  return candidates[0] ?? null;
}
