export type AppLanguage = 'mr' | 'en';

export type ProjectStatus = 'PLANNING' | 'IN_PROGRESS' | 'COMPLETED' | 'ON_HOLD';
export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'DONE';
export type ProjectPriority = 'LOW' | 'MEDIUM' | 'HIGH';

export type ScreenId =
  | 'splash'
  | 'dashboard'
  | 'new_project'
  | 'assistant'
  | 'projects'
  | 'project_details'
  | 'ai_providers'
  | 'agents'
  | 'resources'
  | 'quota'
  | 'files'
  | 'notifications'
  | 'settings';

export type ModelAvailabilityStatus =
  | 'READY_FREE_QUOTA'
  | 'READY_SUBSCRIPTION'
  | 'READY_CREDITS'
  | 'PAID_APPROVAL_REQUIRED'
  | 'UNKNOWN_CHECKING'
  | 'UNAVAILABLE'
  | 'INVALID_KEY'
  | 'RATE_LIMITED'
  | 'UNSUPPORTED_CAPABILITY';

export type ModelIntelligenceState =
  | 'ACTIVE'
  | 'CHECKING'
  | 'BLOCKED'
  | 'TEMPORARILY_UNAVAILABLE'
  | 'RATE_LIMITED'
  | 'INVALID_CREDENTIALS'
  | 'UNKNOWN_COST'
  | 'QUOTA_NOT_EXPOSED'
  | 'UNSUPPORTED_CAPABILITY'
  | 'PAID_APPROVAL_REQUIRED';

export type ModelIntelligenceFilter =
  | 'ALL'
  | 'ACTIVE'
  | 'CHECKING'
  | 'RATE_LIMITED'
  | 'UNAVAILABLE'
  | 'PAID_OR_CREDITS';

export type QuotaSourceType =
  | 'DOCUMENTED_LIMIT'
  | 'ACCOUNT_VERIFIED_LIMIT'
  | 'LIVE_REMAINING_QUOTA'
  | 'ESTIMATED_USAGE'
  | 'NOT_EXPOSED'
  | 'UNKNOWN';

export type ProviderConnectionStatus =
  | 'CONNECTED'
  | 'NOT_CONNECTED'
  | 'INVALID_KEY'
  | 'RATE_LIMITED'
  | 'QUOTA_EXHAUSTED'
  | 'MODEL_UNAVAILABLE'
  | 'ERROR';

export interface AiProviderModel {
  id: string;
  providerId: string;
  modelId: string;
  displayName: string;
  modelFamily: string;
  contextWindow: number | null;
  maxOutputTokens: number | null;
  inputPricePerMillionUsd: number | null;
  outputPricePerMillionUsd: number | null;
  freeTierEligible: boolean | null;
  isFreeVerified: boolean;
  isEnabled: boolean;
  isDefault: boolean;
  isDiscovered: boolean;
  isChatCapable?: boolean;
  supportedEndpoint: string;
  supportsStreaming: boolean;
  supportsJsonMode: boolean;
  supportsTools: boolean;
  supportsVision: boolean;
  supportsAudio: boolean;
  supportsEmbeddings: boolean;
  supportsReasoning: boolean;
  paidUsageApproved: boolean;
  paidMaxSpendUsd: number;
  paidSpentUsd: number;
  lastVerifiedAt: number | null;
  lastTestStatus?: ProviderConnectionStatus;
  lastCheckedAt?: number | null;
  lastSuccessfulInferenceAt?: number | null;
  lastErrorCategory?: string;
  retryEligible?: boolean;
  successCount?: number;
  failureCount?: number;
  avgLatencyMs?: number | null;
  cooldownUntilMillis?: number | null;
  lastTestError: string | null;
  unavailableReason: string | null;
}

export interface AiProviderEntitlement {
  id: string;
  providerId: string;
  planType:
    | 'FREE_PLAN'
    | 'PRO_DEVELOPER_PLAN'
    | 'SUBSCRIPTION'
    | 'PROMOTIONAL_CREDITS'
    | 'PREPAID_CREDITS'
    | 'ORGANIZATION_PLAN'
    | 'OTHER';
  planName: string;
  verificationStatus: 'API_VERIFIED' | 'USER_DECLARED_NOT_VERIFIED' | 'EXPIRED';
  includedModelsCsv: string;
  creditsRemainingUsd: number | null;
  resetPeriod: 'DAILY' | 'MONTHLY' | 'NONE';
  validUntil: number | null;
}

export interface AiProviderState {
  id: string;
  displayName: string;
  isBuiltIn: boolean;
  baseUrl: string;
  modelsEndpoint: string;
  apiFormat: 'OPENAI_COMPATIBLE' | 'GEMINI_COMPATIBLE' | 'ANTHROPIC_COMPATIBLE';
  freeTierStatus: 'FREE_VERIFIED' | 'FREE_LIMITED' | 'PAID_ONLY' | 'UNKNOWN';
  connectionStatus: ProviderConnectionStatus;
  hasKey: boolean;
  maskedKeyHint: string | null;
  isEnabled: boolean;
  isPaused: boolean;
  paidUsageEnabled: boolean;
  paidMaxSpendUsd: number;
  paidSpentUsd: number;
  paidHardCapSupported: boolean;
  rpmLimit: number | null;
  rpdLimit: number | null;
  tpmLimit: number | null;
  remainingRequests: number | null;
  remainingTokens: number | null;
  resetAtMillis: number | null;
  cooldownUntilMillis: number | null;
  lastRefreshAt: number | null;
  lastError: string | null;
}

export interface ProjectTask {
  id: string;
  title: string;
  status: TaskStatus;
  createdAt: number;
  updatedAt: number;
}

export interface GyamaProject {
  id: string;
  name: string;
  description: string;
  requirements: string;
  status: ProjectStatus;
  priority: ProjectPriority;
  tasks: ProjectTask[];
  createdAt: number;
  updatedAt: number;
}

export interface LocalNotification {
  id: string;
  titleMr: string;
  titleEn: string;
  messageMr: string;
  messageEn: string;
  isRead: boolean;
  createdAt: number;
}

export interface LocalDeliverable {
  id: string;
  projectId: string | null;
  fileName: string;
  format: 'JSON' | 'MARKDOWN';
  content: string;
  sizeBytes: number;
  createdAt: number;
}

export interface LocalAssistantNote {
  id: string;
  content: string;
  createdAt: number;
}

export interface GyamaSettings {
  language: AppLanguage;
  darkTheme: boolean;
  strictLocalOnly: boolean;
}
