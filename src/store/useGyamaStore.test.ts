import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  calculateProjectCompletion,
  deriveProjectStatus,
  parseProjectsBackupJson,
  sanitizeInput,
  validateProjectFields,
} from './useGyamaStore.ts';
import {
  BUILT_IN_WEB_PROVIDERS,
  classifyDiscoveredWebModel,
  evaluateModelPolicy,
  identifyProviderFromApiKey,
  maskApiKey,
  matchesWebIntelligenceFilter,
  redactApiSecrets,
  selectOrderedSmartRouteCandidates,
  selectSmartRouteCandidate,
} from '../core/aiProviderIntelligence.ts';
import type { AiProviderEntitlement, AiProviderModel, GyamaProject } from '../types/gyama.ts';

describe('GYAMA Web Control Center core helpers', () => {
  it('sanitizes control characters while preserving Marathi Unicode text', () => {
    assert.equal(sanitizeInput('  ज्ञानमा\u0000\u0007 प्रकल्प  '), 'ज्ञानमा प्रकल्प');
    assert.equal(sanitizeInput('Hello\x1FWorld'), 'HelloWorld');
  });

  it('validates project field lengths and required name accurately', () => {
    assert.equal(validateProjectFields('   ', '', ''), 'errNameRequired');
    assert.equal(validateProjectFields('A', '', ''), 'errNameShort');
    assert.equal(validateProjectFields('A'.repeat(121), '', ''), 'errNameLong');
    assert.equal(validateProjectFields('Valid', 'D'.repeat(2001), ''), 'errDescLong');
    assert.equal(validateProjectFields('Valid', '', 'R'.repeat(5001)), 'errReqLong');
    assert.equal(validateProjectFields('GYAMA Control', 'Desc', 'Req'), null);
  });

  it('computes honest completion percentage and derives project status from tasks', () => {
    const baseProject: GyamaProject = {
      id: 'p1',
      name: 'Demo',
      description: '',
      requirements: '',
      status: 'PLANNING',
      priority: 'MEDIUM',
      tasks: [],
      createdAt: 1,
      updatedAt: 1,
    };

    assert.equal(calculateProjectCompletion(baseProject), 0);
    assert.equal(deriveProjectStatus('PLANNING', []), 'PLANNING');

    const mixedTasks = [
      { id: 't1', title: 'One', status: 'DONE' as const, createdAt: 1, updatedAt: 1 },
      { id: 't2', title: 'Two', status: 'IN_PROGRESS' as const, createdAt: 1, updatedAt: 1 },
      { id: 't3', title: 'Three', status: 'TODO' as const, createdAt: 1, updatedAt: 1 },
    ];
    assert.equal(calculateProjectCompletion({ ...baseProject, tasks: mixedTasks }), 33);
    assert.equal(deriveProjectStatus('PLANNING', mixedTasks), 'IN_PROGRESS');

    const allDone = mixedTasks.map((t) => ({ ...t, status: 'DONE' as const }));
    assert.equal(calculateProjectCompletion({ ...baseProject, tasks: allDone }), 100);
    assert.equal(deriveProjectStatus('IN_PROGRESS', allDone), 'COMPLETED');
    assert.equal(deriveProjectStatus('ON_HOLD', allDone), 'ON_HOLD');
  });

  it('parses valid Marathi JSON backups safely and rejects malformed payloads', () => {
    const validJson = JSON.stringify({
      app: 'GYAMA Web Control Center',
      version: '2.1.0',
      projects: [
        {
          id: 'p1',
          name: 'ज्ञानमा अ‍ॅप',
          description: 'वर्णन',
          requirements: 'ऑफलाइन',
          priority: 'HIGH',
          tasks: [{ id: 't1', title: 'कार्य १', status: 'DONE', createdAt: 1, updatedAt: 1 }],
          createdAt: 1,
          updatedAt: 1,
        },
        { id: 'bad', name: 'X' }, // too short -> filtered out
      ],
      assistantNotes: [{ id: 'n1', content: 'टीप १', createdAt: 1 }],
    });

    const parsed = parseProjectsBackupJson(validJson);
    assert.equal(parsed.ok, true);
    assert.equal(parsed.projects.length, 1);
    assert.equal(parsed.projects[0].name, 'ज्ञानमा अ‍ॅप');
    assert.equal(parsed.projects[0].status, 'COMPLETED');
    assert.equal(parsed.assistantNotes?.length, 1);

    assert.equal(parseProjectsBackupJson('{not valid json').ok, false);
    assert.equal(parseProjectsBackupJson('{"projects": "not-an-array"}').ok, false);
  });

  it('identifies providers, masks/redacts secrets, and evaluates free quota, entitlements & smart routing', () => {
    assert.equal(identifyProviderFromApiKey('AIzaSyTest1234567890')[0].providerId, 'google_gemini');
    assert.equal(identifyProviderFromApiKey('gsk_abc123456789')[0].providerId, 'groq');
    assert.equal(identifyProviderFromApiKey('sk-or-v1-12345678')[0].providerId, 'openrouter_free');
    assert.equal(identifyProviderFromApiKey('sk-ant-api03-12345')[0].providerId, 'anthropic');

    assert.equal(maskApiKey('gsk_secret_9876'), '••••9876');
    const redacted = redactApiSecrets('Failed auth with gsk_secret_1234567890', 'gsk_secret_1234567890');
    assert.equal(redacted.includes('gsk_secret_1234567890'), false);

    const gemini = { ...BUILT_IN_WEB_PROVIDERS.find((p) => p.id === 'google_gemini')!, hasKey: true, connectionStatus: 'CONNECTED' as const };
    const openai = { ...BUILT_IN_WEB_PROVIDERS.find((p) => p.id === 'openai')!, hasKey: true, isEnabled: true, connectionStatus: 'CONNECTED' as const };

    const paidPricedFreeModel: AiProviderModel = {
      id: 'google_gemini::gemini-2.5-flash',
      providerId: 'google_gemini',
      modelId: 'gemini-2.5-flash',
      displayName: 'Gemini 2.5 Flash',
      modelFamily: 'Gemini 2.5',
      contextWindow: 1048576,
      maxOutputTokens: 65536,
      inputPricePerMillionUsd: 0.15,
      outputPricePerMillionUsd: 0.6,
      freeTierEligible: true,
      isFreeVerified: true,
      isEnabled: true,
      isDefault: true,
      isDiscovered: true,
      supportedEndpoint: ':generateContent',
      supportsStreaming: false,
      supportsJsonMode: true,
      supportsTools: false,
      supportsVision: false,
      supportsAudio: false,
      supportsEmbeddings: false,
      supportsReasoning: true,
      paidUsageApproved: false,
      paidMaxSpendUsd: 0,
      paidSpentUsd: 0,
      lastVerifiedAt: null,
      lastTestError: null,
      unavailableReason: null,
    };

    const paidModel: AiProviderModel = {
      ...paidPricedFreeModel,
      id: 'openai::gpt-4o-mini',
      providerId: 'openai',
      modelId: 'gpt-4o-mini',
      displayName: 'GPT-4o Mini',
      freeTierEligible: false,
      isFreeVerified: false,
    };

    const freeEval = evaluateModelPolicy(gemini, paidPricedFreeModel);
    assert.equal(freeEval.status, 'READY_FREE_QUOTA');
    assert.equal(freeEval.eligibleForRouting, true);

    const paidEvalBlocked = evaluateModelPolicy(openai, paidModel);
    assert.equal(paidEvalBlocked.status, 'PAID_APPROVAL_REQUIRED');
    assert.equal(paidEvalBlocked.eligibleForRouting, false);

    const creditEnt: AiProviderEntitlement = {
      id: 'e1',
      providerId: 'openai',
      planType: 'PREPAID_CREDITS',
      planName: 'OpenAI Credits',
      verificationStatus: 'USER_DECLARED_NOT_VERIFIED',
      includedModelsCsv: '*',
      creditsRemainingUsd: 12,
      resetPeriod: 'NONE',
      validUntil: null,
    };
    const creditEval = evaluateModelPolicy(openai, paidModel, [creditEnt]);
    assert.equal(creditEval.status, 'READY_CREDITS');
    assert.equal(creditEval.eligibleForRouting, true);

    // Smart routing prefers READY_FREE_QUOTA over READY_CREDITS
    const routed = selectSmartRouteCandidate([openai, gemini], [paidModel, paidPricedFreeModel], [creditEnt]);
    assert.equal(routed?.provider.id, 'google_gemini');
    assert.equal(routed?.policy.status, 'READY_FREE_QUOTA');

    // Global paid flags must NEVER override allowBillable=false, and <=0 maxSpend must block billable routing
    const globalPaidOpenAi = { ...openai, paidUsageEnabled: true, paidMaxSpendUsd: 5.0, paidSpentUsd: 0 };
    assert.equal(
      selectSmartRouteCandidate([globalPaidOpenAi], [paidModel], [], { allowBillable: false }),
      null
    );
    const zeroCapOpenAi = { ...openai, paidUsageEnabled: true, paidMaxSpendUsd: 0, paidSpentUsd: 0 };
    assert.equal(
      selectSmartRouteCandidate([zeroCapOpenAi], [paidModel], [], { allowBillable: true }),
      null
    );
    assert.equal(
      selectSmartRouteCandidate([globalPaidOpenAi], [paidModel], [], { allowBillable: true })?.model.modelId,
      'gpt-4o-mini'
    );
  });

  it('auto-allows gpt-oss-120b on free providers, blocks non-chat/paid OpenRouter models, isolates per-model cooldowns, and filters states', () => {
    const groq = { ...BUILT_IN_WEB_PROVIDERS.find((p) => p.id === 'groq')!, hasKey: true, connectionStatus: 'CONNECTED' as const };
    const openrouter = { ...BUILT_IN_WEB_PROVIDERS.find((p) => p.id === 'openrouter_free')!, hasKey: true, connectionStatus: 'CONNECTED' as const };

    const gptOss = classifyDiscoveredWebModel(groq, { id: 'openai/gpt-oss-120b', context_window: 131072 }, undefined, 0)!;
    const whisper = classifyDiscoveredWebModel(groq, { id: 'whisper-large-v3-turbo' }, undefined, 1)!;
    assert.equal(gptOss.isChatCapable, true);
    assert.equal(gptOss.isFreeVerified, true);
    assert.equal(gptOss.freeTierEligible, true);
    assert.equal(gptOss.modelFamily, 'GPT-OSS');
    assert.equal(whisper.isChatCapable, false);
    assert.equal(whisper.isEnabled, false);

    // Newly discovered model with zero inference starts in CHECKING (never falsely ACTIVE)
    const gptOssChecking = evaluateModelPolicy(groq, gptOss, [], 1_000_000);
    assert.equal(gptOssChecking.intelligenceState, 'CHECKING');
    assert.equal(gptOssChecking.inferenceVerified, false);
    assert.equal(gptOssChecking.eligibleForRouting, true);
    assert.equal(matchesWebIntelligenceFilter(gptOssChecking, 'CHECKING'), true);
    assert.equal(matchesWebIntelligenceFilter(gptOssChecking, 'ACTIVE'), false);

    const whisperPolicy = evaluateModelPolicy(groq, whisper, [], 1_000_000);
    assert.equal(whisperPolicy.intelligenceState, 'UNSUPPORTED_CAPABILITY');
    assert.equal(whisperPolicy.eligibleForRouting, false);
    assert.equal(matchesWebIntelligenceFilter(whisperPolicy, 'UNAVAILABLE'), true);

    // OpenRouter priced non-:free model must remain PAID_APPROVAL_REQUIRED
    const openRouterPaid = classifyDiscoveredWebModel(
      openrouter,
      { id: 'openai/gpt-4o', pricing: { prompt: '0.0000025', completion: '0.00001' } },
      undefined,
      0
    )!;
    const openRouterFree = classifyDiscoveredWebModel(
      openrouter,
      { id: 'openai/gpt-oss-120b:free', pricing: { prompt: '0', completion: '0' } },
      undefined,
      1
    )!;
    assert.equal(evaluateModelPolicy(openrouter, openRouterPaid).status, 'PAID_APPROVAL_REQUIRED');
    assert.equal(evaluateModelPolicy(openrouter, openRouterPaid).eligibleForRouting, false);
    assert.equal(evaluateModelPolicy(openrouter, openRouterFree).status, 'READY_FREE_QUOTA');
    assert.equal(evaluateModelPolicy(openrouter, openRouterFree).eligibleForRouting, true);

    // Per-model rate limit must isolate ONLY that model while healthy verified sibling executes first
    const cooledDownSibling: AiProviderModel = {
      ...gptOss,
      id: 'groq::llama-3.3-70b-versatile',
      modelId: 'llama-3.3-70b-versatile',
      isDefault: true,
      lastErrorCategory: 'RATE_LIMIT_429',
      cooldownUntilMillis: 2_000_000,
    };
    const activeGptOss: AiProviderModel = {
      ...gptOss,
      isDefault: false,
      lastSuccessfulInferenceAt: 950_000,
      successCount: 3,
      avgLatencyMs: 210,
    };
    assert.equal(evaluateModelPolicy(groq, cooledDownSibling, [], 1_000_000).intelligenceState, 'RATE_LIMITED');
    assert.equal(evaluateModelPolicy(groq, activeGptOss, [], 1_000_000).intelligenceState, 'ACTIVE');
    assert.equal(matchesWebIntelligenceFilter(evaluateModelPolicy(groq, activeGptOss, [], 1_000_000), 'ACTIVE'), true);

    const ordered = selectOrderedSmartRouteCandidates(
      [groq, openrouter],
      [cooledDownSibling, activeGptOss, openRouterFree, openRouterPaid, whisper],
      [],
      {},
      1_000_000
    );
    assert.equal(ordered.length, 2);
    assert.equal(ordered[0].model.modelId, 'openai/gpt-oss-120b');
    assert.equal(ordered[1].model.modelId, 'openai/gpt-oss-120b:free');
  });

  it('blocks null credit balances from auto-routing and recovers expired QUOTA_EXHAUSTED cooldowns', () => {
    const openai = {
      ...BUILT_IN_WEB_PROVIDERS.find((p) => p.id === 'openai')!,
      hasKey: true,
      isEnabled: true,
      connectionStatus: 'CONNECTED' as const,
    };
    const paidModel: AiProviderModel = {
      id: 'openai::gpt-4o-mini',
      providerId: 'openai',
      modelId: 'gpt-4o-mini',
      displayName: 'GPT-4o Mini',
      modelFamily: 'GPT-4o',
      contextWindow: 128000,
      maxOutputTokens: 16384,
      inputPricePerMillionUsd: 0.15,
      outputPricePerMillionUsd: 0.6,
      freeTierEligible: false,
      isFreeVerified: false,
      isEnabled: true,
      isDefault: true,
      isDiscovered: true,
      isChatCapable: true,
      supportedEndpoint: '/chat/completions',
      supportsStreaming: false,
      supportsJsonMode: true,
      supportsTools: false,
      supportsVision: false,
      supportsAudio: false,
      supportsEmbeddings: false,
      supportsReasoning: false,
      paidUsageApproved: false,
      paidMaxSpendUsd: 0,
      paidSpentUsd: 0,
      lastVerifiedAt: null,
      lastTestError: null,
      unavailableReason: null,
    };

    const nullPrepaid: AiProviderEntitlement = {
      id: 'ent_null_prepaid',
      providerId: 'openai',
      planType: 'PREPAID_CREDITS',
      planName: 'Undeclared Prepaid',
      verificationStatus: 'USER_DECLARED_NOT_VERIFIED',
      includedModelsCsv: '*',
      creditsRemainingUsd: null,
      resetPeriod: 'NONE',
      validUntil: null,
    };
    const nullPromo: AiProviderEntitlement = {
      ...nullPrepaid,
      id: 'ent_null_promo',
      planType: 'PROMOTIONAL_CREDITS',
    };

    const evalNullPrepaid = evaluateModelPolicy(openai, paidModel, [nullPrepaid], 1_000_000);
    assert.equal(evalNullPrepaid.status, 'PAID_APPROVAL_REQUIRED');
    assert.equal(evalNullPrepaid.eligibleForRouting, false);
    assert.equal(
      selectSmartRouteCandidate([openai], [paidModel], [nullPrepaid, nullPromo], { allowBillable: false }, 1_000_000),
      null
    );

    const groqExhausted = {
      ...BUILT_IN_WEB_PROVIDERS.find((p) => p.id === 'groq')!,
      hasKey: true,
      connectionStatus: 'QUOTA_EXHAUSTED' as const,
      cooldownUntilMillis: 1_050_000,
    };
    const freeModel = classifyDiscoveredWebModel(groqExhausted, { id: 'llama-3.3-70b-versatile', context_window: 131072 }, undefined, 0)!;
    assert.equal(evaluateModelPolicy(groqExhausted, freeModel, [], 1_000_000).eligibleForRouting, false);
    assert.equal(evaluateModelPolicy(groqExhausted, freeModel, [], 1_060_000).status, 'READY_FREE_QUOTA');
    assert.equal(evaluateModelPolicy(groqExhausted, freeModel, [], 1_060_000).eligibleForRouting, true);
  });
});
