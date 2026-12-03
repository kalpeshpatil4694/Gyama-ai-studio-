import React, { useMemo, useState } from 'react';
import {
  CheckCircle2,
  KeyRound,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  Zap,
} from 'lucide-react';
import type {
  AiProviderEntitlement,
  AiProviderModel,
  AiProviderState,
  AppLanguage,
  ModelAvailabilityStatus,
} from '../types/gyama';
import {
  evaluateModelPolicy,
  identifyProviderFromApiKey,
  selectSmartRouteCandidate,
} from '../core/aiProviderIntelligence';

function statusBadgeClasses(status: ModelAvailabilityStatus): string {
  switch (status) {
    case 'READY_FREE_QUOTA':
    case 'READY_SUBSCRIPTION':
    case 'READY_CREDITS':
      return 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400 border-emerald-500/30';
    case 'UNKNOWN_CHECKING':
      return 'bg-amber-500/15 text-amber-600 dark:text-amber-400 border-amber-500/30';
    default:
      return 'bg-red-500/15 text-red-600 dark:text-red-400 border-red-500/30';
  }
}

export function AiProvidersView({
  lang,
  providers,
  models,
  entitlements,
  onOnboardKey,
  onRemoveKey,
  onTestConnection,
  onRefreshModels,
  onAddEntitlement,
  onDeleteEntitlement,
  onTogglePaidPolicy,
  onDisableAllPaid,
  onToggleModelEnabled,
  onUpdateModelPricing,
}: {
  lang: AppLanguage;
  providers: AiProviderState[];
  models: AiProviderModel[];
  entitlements: AiProviderEntitlement[];
  onOnboardKey: (providerId: string | null, rawKey: string) => Promise<string>;
  onRemoveKey: (providerId: string) => void;
  onTestConnection: (providerId: string) => Promise<string>;
  onRefreshModels: (providerId: string) => Promise<string>;
  onAddEntitlement: (
    providerId: string,
    planType: AiProviderEntitlement['planType'],
    planName: string,
    creditsUsd: number | null
  ) => void;
  onDeleteEntitlement: (id: string) => void;
  onTogglePaidPolicy: (providerId: string, enabled: boolean, maxSpendUsd: number) => void;
  onDisableAllPaid: () => void;
  onToggleModelEnabled: (modelId: string, enabled: boolean) => void;
  onUpdateModelPricing: (
    modelId: string,
    inputPrice: number | null,
    outputPrice: number | null,
    freeEligible: boolean | null
  ) => void;
}) {
  const [rawKey, setRawKey] = useState('');
  const [overrideProviderId, setOverrideProviderId] = useState<string>('');
  const [busyProviderId, setBusyProviderId] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [entPlanName, setEntPlanName] = useState('');
  const [entPlanType, setEntPlanType] = useState<AiProviderEntitlement['planType']>('FREE_PLAN');
  const [entCredits, setEntCredits] = useState('');
  const [entTargetProvider, setEntTargetProvider] = useState('google_gemini');
  const [capInput, setCapInput] = useState('5.00');

  const detected = useMemo(() => identifyProviderFromApiKey(rawKey), [rawKey]);
  const chosenProviderId = overrideProviderId || detected[0]?.providerId || '';
  const anyPaidEnabled = providers.some((p) => p.paidUsageEnabled);
  const smartRoutePreview = useMemo(
    () => selectSmartRouteCandidate(providers, models, entitlements),
    [providers, models, entitlements]
  );

  const handleUniversalSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (rawKey.trim().length < 8) return;
    setBusyProviderId('universal');
    const msg = await onOnboardKey(chosenProviderId || null, rawKey);
    setStatusMessage(msg);
    setRawKey('');
    setBusyProviderId(null);
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            {lang === 'mr' ? 'सार्वत्रिक AI प्रदाते व मॉडेल्स' : 'Universal AI Provider & Model Intelligence'}
          </h1>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            {lang === 'mr'
              ? 'API Key मेमरीमध्येच सुरक्षित राहते (बॅकअप किंवा localStorage मध्ये कधीही जतन होत नाही).'
              : 'API keys remain strictly in memory during this browser session (never written to localStorage or backups).'}
          </p>
        </div>
        {anyPaidEnabled && (
          <button
            type="button"
            onClick={onDisableAllPaid}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-red-600 hover:bg-red-700 text-white text-xs font-semibold cursor-pointer"
          >
            <ShieldAlert className="w-4 h-4" />
            <span>{lang === 'mr' ? 'सर्व सशुल्क वापर बंद करा' : 'Disable All Paid Usage'}</span>
          </button>
        )}
      </div>

      {/* Universal Key Setup */}
      <form
        onSubmit={handleUniversalSubmit}
        className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-blue-500/40 space-y-4"
      >
        <div className="flex items-center gap-2 text-sm font-semibold text-blue-600 dark:text-blue-400">
          <KeyRound className="w-4 h-4" />
          <span>
            {lang === 'mr'
              ? 'एकच API Key पेस्ट करा (स्वयंचलित ओळख व मॉडेल शोध)'
              : 'Quick Setup: Paste Any Provider API Key'}
          </span>
        </div>
        <div className="grid sm:grid-cols-3 gap-3">
          <input
            type="password"
            value={rawKey}
            onChange={(e) => setRawKey(e.target.value)}
            placeholder="AIza..., gsk_..., csk-..., sk-or-..., sk-ant-..., sk-..."
            className="sm:col-span-2 px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
          />
          <select
            value={chosenProviderId}
            onChange={(e) => setOverrideProviderId(e.target.value)}
            className="px-3 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
          >
            <option value="">{lang === 'mr' ? 'स्वयंचलित ओळख' : 'Auto-detect'}</option>
            {providers.map((p) => (
              <option key={p.id} value={p.id}>
                {p.displayName}
              </option>
            ))}
          </select>
        </div>
        {detected.length > 0 && (
          <div className="text-xs font-mono text-slate-600 dark:text-slate-400">
            Detected: {detected.map((d) => `${d.displayName} (${d.confidence})`).join(' · ')}
          </div>
        )}
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-slate-500 dark:text-slate-400">
            {smartRoutePreview ? (
              <span className="inline-flex items-center gap-1.5 text-emerald-600 dark:text-emerald-400 font-medium">
                <Zap className="w-3.5 h-3.5" />
                Smart Route Ready: {smartRoutePreview.provider.displayName} · {smartRoutePreview.model.modelId} (
                {smartRoutePreview.policy.status})
              </span>
            ) : (
              <span>Smart Route: Waiting for an active key & eligible free/covered model.</span>
            )}
          </div>
          <button
            type="submit"
            disabled={rawKey.trim().length < 8 || busyProviderId !== null}
            className="px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 disabled:opacity-50 text-white text-xs font-semibold cursor-pointer"
          >
            {busyProviderId === 'universal' ? 'Checking...' : 'Detect, Validate & Discover'}
          </button>
        </div>
      </form>

      {statusMessage && (
        <div className="p-3.5 rounded-lg bg-slate-100 dark:bg-[#111827] border border-slate-300 dark:border-slate-700 text-xs font-mono text-slate-800 dark:text-slate-200">
          {statusMessage}
        </div>
      )}

      {/* Entitlement Registration */}
      <div className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-3">
        <div className="flex items-center gap-2 text-sm font-semibold text-slate-900 dark:text-white">
          <ShieldCheck className="w-4 h-4 text-emerald-500" />
          <span>Register Subscription, Free Plan, or Prepaid Credits (USER_DECLARED_NOT_VERIFIED)</span>
        </div>
        <div className="grid sm:grid-cols-5 gap-2.5">
          <select
            value={entTargetProvider}
            onChange={(e) => setEntTargetProvider(e.target.value)}
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-xs"
          >
            {providers.map((p) => (
              <option key={p.id} value={p.id}>
                {p.displayName}
              </option>
            ))}
          </select>
          <select
            value={entPlanType}
            onChange={(e) => setEntPlanType(e.target.value as AiProviderEntitlement['planType'])}
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-xs"
          >
            <option value="FREE_PLAN">FREE_PLAN</option>
            <option value="PRO_DEVELOPER_PLAN">PRO_DEVELOPER_PLAN</option>
            <option value="SUBSCRIPTION">SUBSCRIPTION</option>
            <option value="PREPAID_CREDITS">PREPAID_CREDITS</option>
            <option value="PROMOTIONAL_CREDITS">PROMOTIONAL_CREDITS</option>
            <option value="ORGANIZATION_PLAN">ORGANIZATION_PLAN</option>
          </select>
          <input
            type="text"
            value={entPlanName}
            onChange={(e) => setEntPlanName(e.target.value)}
            placeholder="Plan name"
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-xs"
          />
          <input
            type="number"
            step="0.01"
            value={entCredits}
            onChange={(e) => setEntCredits(e.target.value)}
            placeholder="Credits USD (opt)"
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-xs"
          />
          <button
            type="button"
            onClick={() => {
              onAddEntitlement(
                entTargetProvider,
                entPlanType,
                entPlanName.trim() || entPlanType,
                entCredits.trim() ? Number(entCredits) : null
              );
              setEntPlanName('');
              setEntCredits('');
            }}
            className="px-3 py-2 rounded-lg bg-slate-900 dark:bg-blue-600 text-white text-xs font-medium cursor-pointer"
          >
            Save Entitlement
          </button>
        </div>
        {entitlements.length > 0 && (
          <div className="flex flex-wrap gap-2 pt-1">
            {entitlements.map((e) => (
              <span
                key={e.id}
                className="inline-flex items-center gap-2 px-2.5 py-1 rounded-md bg-slate-100 dark:bg-[#0B111E] border border-slate-200 dark:border-slate-700 text-xs"
              >
                <span>
                  {e.providerId}: {e.planName} ({e.verificationStatus})
                  {e.creditsRemainingUsd !== null ? ` · $${e.creditsRemainingUsd.toFixed(2)}` : ''}
                </span>
                <button
                  type="button"
                  onClick={() => onDeleteEntitlement(e.id)}
                  className="text-slate-400 hover:text-red-500 cursor-pointer"
                >
                  <Trash2 className="w-3 h-3" />
                </button>
              </span>
            ))}
          </div>
        )}
      </div>

      {/* Providers & Discovered Models */}
      <div className="space-y-4">
        {providers.map((provider) => {
          const pModels = models.filter((m) => m.providerId === provider.id);
          const evals = pModels.map((m) => ({
            model: m,
            policy: evaluateModelPolicy(provider, m, entitlements),
          }));
          const readyCount = evals.filter((e) => e.policy.eligibleForRouting).length;
          const checkingCount = evals.filter((e) => e.policy.status === 'UNKNOWN_CHECKING').length;
          const blockedCount = evals.length - readyCount - checkingCount;

          return (
            <div
              key={provider.id}
              className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-4"
            >
              <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2.5">
                    <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                      {provider.displayName}
                    </h2>
                    <span className="text-xs font-mono px-2 py-0.5 rounded bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-300">
                      {provider.connectionStatus}
                    </span>
                    {provider.maskedKeyHint && (
                      <span className="text-xs font-mono text-emerald-600 dark:text-emerald-400">
                        Key {provider.maskedKeyHint}
                      </span>
                    )}
                  </div>
                  <div className="mt-1 text-xs text-slate-500 dark:text-slate-400 font-mono">
                    Tier: {provider.freeTierStatus} · Models: {pModels.length} discovered · {readyCount} ready ·{' '}
                    {checkingCount} checking · {blockedCount} blocked
                  </div>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    disabled={!provider.hasKey || busyProviderId !== null}
                    onClick={async () => {
                      setBusyProviderId(provider.id);
                      setStatusMessage(await onTestConnection(provider.id));
                      setBusyProviderId(null);
                    }}
                    className="px-3 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium disabled:opacity-40 cursor-pointer"
                  >
                    Test Connection
                  </button>
                  <button
                    type="button"
                    disabled={!provider.hasKey || busyProviderId !== null}
                    onClick={async () => {
                      setBusyProviderId(provider.id);
                      setStatusMessage(await onRefreshModels(provider.id));
                      setBusyProviderId(null);
                    }}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium disabled:opacity-40 cursor-pointer"
                  >
                    <RefreshCw className="w-3.5 h-3.5" />
                    <span>Refresh Models</span>
                  </button>
                  {provider.hasKey && (
                    <button
                      type="button"
                      onClick={() => onRemoveKey(provider.id)}
                      className="px-3 py-1.5 rounded-lg border border-red-300 dark:border-red-900/60 text-xs text-red-600 dark:text-red-400 cursor-pointer"
                    >
                      Remove Key
                    </button>
                  )}
                </div>
              </div>

              {/* Explicit Paid Policy Controls */}
              <div className="flex flex-wrap items-center gap-3 text-xs bg-slate-50 dark:bg-[#0B111E] p-3 rounded-lg border border-slate-200 dark:border-slate-800">
                <span className="font-medium text-slate-700 dark:text-slate-300">
                  Paid Cap Policy: {provider.paidUsageEnabled ? `Authorized ($${provider.paidMaxSpendUsd})` : 'DISABLED (Zero Unauthorized Paid Usage)'}
                </span>
                <input
                  type="number"
                  step="0.5"
                  value={capInput}
                  onChange={(e) => setCapInput(e.target.value)}
                  className="w-20 px-2 py-1 rounded border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111827] text-xs"
                />
                <button
                  type="button"
                  onClick={() => onTogglePaidPolicy(provider.id, !provider.paidUsageEnabled, Number(capInput) || 5)}
                  className="px-2.5 py-1 rounded border border-slate-300 dark:border-slate-700 font-medium cursor-pointer"
                >
                  {provider.paidUsageEnabled ? 'Disable Paid' : 'Authorize Paid Cap'}
                </button>
                {!provider.paidHardCapSupported && (
                  <span className="text-amber-600 dark:text-amber-400">
                    Note: Provider does not enforce API hard caps; local cap estimate only.
                  </span>
                )}
              </div>

              {pModels.length > 0 && (
                <div className="grid md:grid-cols-2 gap-3">
                  {evals.map(({ model, policy }) => (
                    <div
                      key={model.id}
                      className="p-3.5 rounded-lg bg-slate-50 dark:bg-[#0B111E] border border-slate-200 dark:border-slate-800 space-y-1.5"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <div className="text-sm font-semibold text-slate-900 dark:text-white truncate">
                            {model.displayName}
                          </div>
                          <div className="text-xs font-mono text-slate-500 dark:text-slate-400 truncate">
                            {model.modelId} {model.contextWindow ? `· ${Math.round(model.contextWindow / 1000)}k ctx` : '· ctx: UNKNOWN'}
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => onToggleModelEnabled(model.id, !model.isEnabled)}
                          className="text-xs px-2 py-0.5 rounded border border-slate-300 dark:border-slate-700 cursor-pointer"
                        >
                          {model.isEnabled ? 'Enabled' : 'Disabled'}
                        </button>
                      </div>
                      <div
                        className={`inline-flex items-center gap-1 px-2 py-0.5 rounded border text-[11px] font-mono ${statusBadgeClasses(
                          policy.status
                        )}`}
                      >
                        <CheckCircle2 className="w-3 h-3" />
                        <span>{policy.status}</span>
                      </div>
                      <p className="text-xs text-slate-600 dark:text-slate-400">{policy.explanation}</p>
                      <div className="text-[11px] font-mono text-slate-500 dark:text-slate-400 space-y-0.5">
                        <div>Pricing: {policy.pricingSummary} · Free Quota: {policy.freeQuotaEligibility}</div>
                        <div>Entitlement: {policy.entitlementSummary} · {policy.remainingQuotaSummary} [{policy.quotaSource}]</div>
                      </div>
                      <div className="pt-1 flex items-center gap-2">
                        <button
                          type="button"
                          onClick={() => onUpdateModelPricing(model.id, 0, 0, true)}
                          className="text-[11px] text-blue-600 dark:text-blue-400 hover:underline cursor-pointer"
                        >
                          Mark Free-Quota Eligible
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}
