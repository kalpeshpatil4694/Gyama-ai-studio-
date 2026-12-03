import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AiProviderEntitlement,
  AiProviderModel,
  AiProviderState,
  AppLanguage,
  GyamaProject,
  GyamaSettings,
  LocalAssistantNote,
  LocalDeliverable,
  LocalNotification,
  ProjectPriority,
  ProjectStatus,
  TaskStatus,
} from '../types/gyama';
import {
  BUILT_IN_WEB_PROVIDERS,
  classifyDiscoveredWebModel,
  evaluateModelPolicy,
  identifyProviderFromApiKey,
  maskApiKey,
  redactApiSecrets,
  selectOrderedSmartRouteCandidates,
} from '../core/aiProviderIntelligence';

const STORAGE_KEYS = {
  projects: 'gyama_v1_projects',
  notifications: 'gyama_v1_notifications',
  deliverables: 'gyama_v1_deliverables',
  notes: 'gyama_v1_assistant_notes',
  settings: 'gyama_v1_settings',
};

function safeRead<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function safeWrite<T>(key: string, value: T): void {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Ignore storage quota errors gracefully
  }
}

export function sanitizeInput(text: string): string {
  return text.replace(/[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]/g, '').trim();
}

export function calculateProjectCompletion(project: GyamaProject): number {
  if (project.tasks.length === 0) return 0;
  const done = project.tasks.filter((t) => t.status === 'DONE').length;
  return Math.floor((done * 100) / project.tasks.length);
}

export function deriveProjectStatus(current: ProjectStatus, tasks: GyamaProject['tasks']): ProjectStatus {
  if (current === 'ON_HOLD') return 'ON_HOLD';
  if (tasks.length === 0) return 'PLANNING';
  if (tasks.every((t) => t.status === 'DONE')) return 'COMPLETED';
  if (tasks.some((t) => t.status === 'IN_PROGRESS' || t.status === 'DONE')) return 'IN_PROGRESS';
  return 'PLANNING';
}

export function validateProjectFields(name: string, description: string, requirements: string): string | null {
  const cleanName = sanitizeInput(name);
  if (!cleanName) return 'errNameRequired';
  if (cleanName.length < 2) return 'errNameShort';
  if (cleanName.length > 120) return 'errNameLong';
  if (description.trim().length > 2000) return 'errDescLong';
  if (requirements.trim().length > 5000) return 'errReqLong';
  return null;
}

export function parseProjectsBackupJson(rawJson: string): {
  ok: boolean;
  projects: GyamaProject[];
  assistantNotes: LocalAssistantNote[] | null;
} {
  try {
    const parsed = JSON.parse(rawJson);
    if (!parsed || typeof parsed !== 'object' || !Array.isArray(parsed.projects)) {
      return { ok: false, projects: [], assistantNotes: null };
    }
    const validProjects: GyamaProject[] = [];
    for (const candidate of parsed.projects) {
      if (!candidate || typeof candidate !== 'object') continue;
      const item = candidate as Partial<GyamaProject>;
      if (typeof item.name !== 'string') continue;
      const cleanName = sanitizeInput(item.name);
      if (cleanName.length < 2 || cleanName.length > 120) continue;
      const validTasks = Array.isArray(item.tasks)
        ? item.tasks
            .filter(
              (task): task is GyamaProject['tasks'][number] =>
                Boolean(task && typeof task === 'object' && typeof task.title === 'string' && sanitizeInput(task.title).length > 0)
            )
            .map((task) => ({
              id: typeof task.id === 'string' && task.id ? task.id : `task_${Date.now()}_${Math.random()}`,
              title: sanitizeInput(task.title).slice(0, 120),
              status: (task.status === 'TODO' || task.status === 'IN_PROGRESS' || task.status === 'DONE'
                ? task.status
                : 'TODO') as TaskStatus,
              createdAt: typeof task.createdAt === 'number' ? task.createdAt : Date.now(),
              updatedAt: typeof task.updatedAt === 'number' ? task.updatedAt : Date.now(),
            }))
        : [];

      validProjects.push({
        id: typeof item.id === 'string' && item.id ? item.id : `proj_${Date.now()}_${Math.random()}`,
        name: cleanName,
        description: typeof item.description === 'string' ? sanitizeInput(item.description).slice(0, 2000) : '',
        requirements: typeof item.requirements === 'string' ? sanitizeInput(item.requirements).slice(0, 5000) : '',
        status: (item.status === 'PLANNING' ||
        item.status === 'IN_PROGRESS' ||
        item.status === 'COMPLETED' ||
        item.status === 'ON_HOLD'
          ? item.status
          : deriveProjectStatus('PLANNING', validTasks)) as ProjectStatus,
        priority: (item.priority === 'LOW' || item.priority === 'MEDIUM' || item.priority === 'HIGH'
          ? item.priority
          : 'MEDIUM') as ProjectPriority,
        tasks: validTasks,
        createdAt: typeof item.createdAt === 'number' ? item.createdAt : Date.now(),
        updatedAt: typeof item.updatedAt === 'number' ? item.updatedAt : Date.now(),
      });
    }

    const validNotes: LocalAssistantNote[] | null = Array.isArray(parsed.assistantNotes)
      ? parsed.assistantNotes
          .filter(
            (n: unknown): n is LocalAssistantNote =>
              Boolean(n && typeof n === 'object' && typeof (n as LocalAssistantNote).content === 'string')
          )
          .map((n: LocalAssistantNote) => ({
            id: typeof n.id === 'string' && n.id ? n.id : String(Date.now()),
            content: sanitizeInput(n.content),
            createdAt: typeof n.createdAt === 'number' ? n.createdAt : Date.now(),
          }))
      : null;

    return { ok: true, projects: validProjects, assistantNotes: validNotes };
  } catch {
    return { ok: false, projects: [], assistantNotes: null };
  }
}

export function useGyamaStore() {
  const [projects, setProjects] = useState<GyamaProject[]>(() =>
    safeRead<GyamaProject[]>(STORAGE_KEYS.projects, [])
  );
  const [notifications, setNotifications] = useState<LocalNotification[]>(() =>
    safeRead<LocalNotification[]>(STORAGE_KEYS.notifications, [])
  );
  const [deliverables, setDeliverables] = useState<LocalDeliverable[]>(() =>
    safeRead<LocalDeliverable[]>(STORAGE_KEYS.deliverables, [])
  );
  const [assistantNotes, setAssistantNotes] = useState<LocalAssistantNote[]>(() =>
    safeRead<LocalAssistantNote[]>(STORAGE_KEYS.notes, [])
  );
  const [settings, setSettings] = useState<GyamaSettings>(() =>
    safeRead<GyamaSettings>(STORAGE_KEYS.settings, {
      language: 'mr',
      darkTheme: true,
      strictLocalOnly: true,
    })
  );
  // Session-only in-memory key vault (raw keys NEVER persisted to localStorage or exports)
  const sessionSecretsRef = useRef<Map<string, string>>(new Map());
  const [aiProviders, setAiProviders] = useState<AiProviderState[]>(() => BUILT_IN_WEB_PROVIDERS);
  const [aiModels, setAiModels] = useState<AiProviderModel[]>([]);
  const [aiEntitlements, setAiEntitlements] = useState<AiProviderEntitlement[]>([]);

  const providersRef = useRef<AiProviderState[]>(aiProviders);
  const modelsRef = useRef<AiProviderModel[]>(aiModels);
  const entitlementsRef = useRef<AiProviderEntitlement[]>(aiEntitlements);
  providersRef.current = aiProviders;
  modelsRef.current = aiModels;
  entitlementsRef.current = aiEntitlements;

  useEffect(() => safeWrite(STORAGE_KEYS.projects, projects), [projects]);
  useEffect(() => safeWrite(STORAGE_KEYS.notifications, notifications), [notifications]);
  useEffect(() => safeWrite(STORAGE_KEYS.deliverables, deliverables), [deliverables]);
  useEffect(() => safeWrite(STORAGE_KEYS.notes, assistantNotes), [assistantNotes]);
  useEffect(() => safeWrite(STORAGE_KEYS.settings, settings), [settings]);

  // Keep HTML dark class & lang attribute synced
  useEffect(() => {
    const root = document.documentElement;
    if (settings.darkTheme) {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }
    root.lang = settings.language;
  }, [settings.darkTheme, settings.language]);

  const pushNotification = useCallback(
    (titleMr: string, titleEn: string, messageMr: string, messageEn: string) => {
      const entry: LocalNotification = {
        id: crypto.randomUUID ? crypto.randomUUID() : String(Date.now() + Math.random()),
        titleMr,
        titleEn,
        messageMr,
        messageEn,
        isRead: false,
        createdAt: Date.now(),
      };
      setNotifications((prev) => [entry, ...prev].slice(0, 100));
    },
    []
  );

  const createProject = useCallback(
    (data: { name: string; description: string; requirements: string; priority: ProjectPriority }) => {
      const now = Date.now();
      const cleanName = sanitizeInput(data.name);
      const newProject: GyamaProject = {
        id: crypto.randomUUID ? crypto.randomUUID() : `proj_${now}`,
        name: cleanName,
        description: sanitizeInput(data.description),
        requirements: sanitizeInput(data.requirements),
        status: 'PLANNING',
        priority: data.priority,
        tasks: [],
        createdAt: now,
        updatedAt: now,
      };
      setProjects((prev) => [newProject, ...prev]);
      pushNotification(
        'नवीन प्रोजेक्ट तयार झाला',
        'Project Created',
        `"${cleanName}" स्थानिक स्टोरेजमध्ये सुरक्षित केला गेला आहे.`,
        `"${cleanName}" was saved to local storage.`
      );
      return newProject;
    },
    [pushNotification]
  );

  const updateProject = useCallback(
    (
      projectId: string,
      patch: Partial<Pick<GyamaProject, 'name' | 'description' | 'requirements' | 'priority' | 'status'>>
    ) => {
      setProjects((prev) =>
        prev.map((p) => {
          if (p.id !== projectId) return p;
          const updated: GyamaProject = {
            ...p,
            name: patch.name !== undefined ? sanitizeInput(patch.name) : p.name,
            description: patch.description !== undefined ? sanitizeInput(patch.description) : p.description,
            requirements: patch.requirements !== undefined ? sanitizeInput(patch.requirements) : p.requirements,
            priority: patch.priority ?? p.priority,
            status: patch.status ?? p.status,
            updatedAt: Date.now(),
          };
          return updated;
        })
      );
    },
    []
  );

  const deleteProject = useCallback(
    (projectId: string) => {
      const target = projects.find((p) => p.id === projectId);
      setProjects((prev) => prev.filter((p) => p.id !== projectId));
      if (target) {
        pushNotification(
          'प्रोजेक्ट काढून टाकला',
          'Project Deleted',
          `"${target.name}" आणि त्याची सर्व कार्ये काढून टाकली गेली.`,
          `"${target.name}" and all its tasks were removed.`
        );
      }
    },
    [projects, pushNotification]
  );

  const addTask = useCallback((projectId: string, title: string) => {
    const clean = sanitizeInput(title);
    if (!clean || clean.length > 120) return false;
    const now = Date.now();
    setProjects((prev) =>
      prev.map((p) => {
        if (p.id !== projectId) return p;
        const nextTasks = [
          ...p.tasks,
          {
            id: crypto.randomUUID ? crypto.randomUUID() : `task_${now}_${Math.random()}`,
            title: clean,
            status: 'TODO' as TaskStatus,
            createdAt: now,
            updatedAt: now,
          },
        ];
        return {
          ...p,
          tasks: nextTasks,
          status: deriveProjectStatus(p.status, nextTasks),
          updatedAt: now,
        };
      })
    );
    return true;
  }, []);

  const updateTaskStatus = useCallback(
    (projectId: string, taskId: string, newStatus: TaskStatus) => {
      const now = Date.now();
      const targetProject = projects.find((p) => p.id === projectId);
      const targetTask = targetProject?.tasks.find((t) => t.id === taskId);
      const completedTaskTitle =
        targetTask && newStatus === 'DONE' && targetTask.status !== 'DONE'
          ? targetTask.title
          : '';
      const projectTitle = targetProject?.name ?? '';

      setProjects((prev) =>
        prev.map((p) => {
          if (p.id !== projectId) return p;
          const nextTasks = p.tasks.map((t) => {
            if (t.id !== taskId) return t;
            return { ...t, status: newStatus, updatedAt: now };
          });
          return {
            ...p,
            tasks: nextTasks,
            status: deriveProjectStatus(p.status, nextTasks),
            updatedAt: now,
          };
        })
      );

      if (completedTaskTitle) {
        pushNotification(
          'कार्य पूर्ण झाले',
          'Task Completed',
          `${projectTitle} मधील "${completedTaskTitle}" पूर्ण झाले.`,
          `"${completedTaskTitle}" completed in ${projectTitle}.`
        );
      }
    },
    [projects, pushNotification]
  );

  const deleteTask = useCallback((projectId: string, taskId: string) => {
    const now = Date.now();
    setProjects((prev) =>
      prev.map((p) => {
        if (p.id !== projectId) return p;
        const nextTasks = p.tasks.filter((t) => t.id !== taskId);
        return {
          ...p,
          tasks: nextTasks,
          status: deriveProjectStatus(p.status, nextTasks),
          updatedAt: now,
        };
      })
    );
  }, []);

  const addAssistantNote = useCallback((content: string) => {
    const clean = sanitizeInput(content);
    if (!clean) return;
    const note: LocalAssistantNote = {
      id: crypto.randomUUID ? crypto.randomUUID() : String(Date.now()),
      content: clean,
      createdAt: Date.now(),
    };
    setAssistantNotes((prev) => [...prev, note]);
  }, []);

  const deleteAssistantNote = useCallback((id: string) => {
    setAssistantNotes((prev) => prev.filter((n) => n.id !== id));
  }, []);

  const exportFullBackupJson = useCallback(() => {
    const payload = {
      app: 'GYAMA Web Control Center',
      version: '2.1.0',
      founder: 'KALPESH PATIL',
      backupScope: 'WEB_LOCAL_PROJECTS_AND_NOTES_ONLY',
      includesApiKeys: false,
      exportedAt: new Date().toISOString(),
      projects,
      assistantNotes,
    };
    const json = JSON.stringify(payload, null, 2);
    const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
    const fileName = `gyama_web_projects_backup_${stamp}.json`;

    const deliverable: LocalDeliverable = {
      id: crypto.randomUUID ? crypto.randomUUID() : String(Date.now()),
      projectId: null,
      fileName,
      format: 'JSON',
      content: json,
      sizeBytes: new Blob([json]).size,
      createdAt: Date.now(),
    };
    setDeliverables((prev) => [deliverable, ...prev]);

    // Trigger immediate browser download
    const blob = new Blob([json], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = fileName;
    a.click();
    URL.revokeObjectURL(url);

    pushNotification(
      'JSON बॅकअप तयार झाला',
      'JSON Backup Exported',
      `${fileName} डाउनलोड आणि जतन झाली आहे.`,
      `${fileName} was exported and saved locally.`
    );
    return deliverable;
  }, [projects, assistantNotes, pushNotification]);

  const exportProjectMarkdown = useCallback(
    (project: GyamaProject) => {
      const pct = calculateProjectCompletion(project);
      const lines = [
        `# ${project.name}`,
        '',
        `- **Status:** ${project.status}`,
        `- **Priority:** ${project.priority}`,
        `- **Progress:** ${pct}% (${project.tasks.filter((t) => t.status === 'DONE').length}/${project.tasks.length} tasks)`,
        `- **Generated by:** GYAMA v2.1.0 Web Control Center (Local Export — Founder: KALPESH PATIL)`,
        '',
        '## Description',
        project.description || '_No description provided._',
        '',
        '## Requirements',
        project.requirements || '_No requirements listed._',
        '',
        `## Tasks (${project.tasks.length})`,
        ...(project.tasks.length === 0
          ? ['_No tasks added yet._']
          : project.tasks.map((t) => {
              const box = t.status === 'DONE' ? '[x]' : t.status === 'IN_PROGRESS' ? '[-]' : '[ ]';
              return `- ${box} ${t.title}`;
            })),
      ];
      const md = lines.join('\n');
      const slug = project.name
        .toLowerCase()
        .replace(/[^a-z0-9]+/g, '_')
        .replace(/^_|_$/g, '') || 'project';
      const fileName = `${slug}_spec.md`;

      const deliverable: LocalDeliverable = {
        id: crypto.randomUUID ? crypto.randomUUID() : String(Date.now()),
        projectId: project.id,
        fileName,
        format: 'MARKDOWN',
        content: md,
        sizeBytes: new Blob([md]).size,
        createdAt: Date.now(),
      };
      setDeliverables((prev) => [deliverable, ...prev]);

      const blob = new Blob([md], { type: 'text/markdown' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = fileName;
      a.click();
      URL.revokeObjectURL(url);

      pushNotification(
        'प्रोजेक्ट स्पेक एक्सपोर्ट झाला',
        'Project Spec Exported',
        `${fileName} फाईल तयार झाली आहे.`,
        `${fileName} was generated locally.`
      );
    },
    [pushNotification]
  );

  const importBackupJson = useCallback(
    (rawJson: string): { ok: boolean; count: number } => {
      const parsed = parseProjectsBackupJson(rawJson);
      if (!parsed.ok) {
        return { ok: false, count: 0 };
      }
      setProjects(parsed.projects);
      if (parsed.assistantNotes) {
        setAssistantNotes(parsed.assistantNotes);
      }
      pushNotification(
        'बॅकअप पुनर्संचयित झाला',
        'Backup Restored',
        `${parsed.projects.length} प्रोजेक्ट्स यशस्वीरित्या लोड झाले.`,
        `Restored ${parsed.projects.length} projects from backup.`
      );
      return { ok: true, count: parsed.projects.length };
    },
    [pushNotification]
  );

  const deleteDeliverable = useCallback((id: string) => {
    setDeliverables((prev) => prev.filter((d) => d.id !== id));
  }, []);

  const markAllNotificationsRead = useCallback(() => {
    setNotifications((prev) => prev.map((n) => ({ ...n, isRead: true })));
  }, []);

  const clearAllNotifications = useCallback(() => {
    setNotifications([]);
  }, []);

  const resetAllLocalData = useCallback(() => {
    setProjects([]);
    setNotifications([]);
    setDeliverables([]);
    setAssistantNotes([]);
  }, []);

  const setLanguage = useCallback((language: AppLanguage) => {
    setSettings((prev) => ({ ...prev, language }));
  }, []);

  const setDarkTheme = useCallback((darkTheme: boolean) => {
    setSettings((prev) => ({ ...prev, darkTheme }));
  }, []);

  const testWebProviderConnection = useCallback(
    async (providerId: string): Promise<string> => {
      const provider = aiProviders.find((p) => p.id === providerId);
      const secret = sessionSecretsRef.current.get(providerId);
      if (!provider || !secret) {
        setAiProviders((prev) =>
          prev.map((p) =>
            p.id === providerId
              ? { ...p, hasKey: false, connectionStatus: 'NOT_CONNECTED', lastError: 'Add an API key first.' }
              : p
          )
        );
        return 'Add an API key first to test connection.';
      }
      try {
        const url = `${provider.baseUrl.replace(/\/$/, '')}${provider.modelsEndpoint || '/models'}`;
        const headers: Record<string, string> = {};
        if (provider.apiFormat === 'GEMINI_COMPATIBLE') {
          headers['x-goog-api-key'] = secret;
        } else if (provider.apiFormat === 'ANTHROPIC_COMPATIBLE') {
          headers['x-api-key'] = secret;
          headers['anthropic-version'] = '2023-06-01';
        } else {
          headers['Authorization'] = `Bearer ${secret}`;
        }
        const resp = await fetch(url, { method: 'GET', headers });
        const reqRem = resp.headers.get('x-ratelimit-remaining-requests');
        const tokRem = resp.headers.get('x-ratelimit-remaining-tokens');
        const nextStatus = resp.ok
          ? 'CONNECTED'
          : resp.status === 401 || resp.status === 403
            ? 'INVALID_KEY'
            : resp.status === 429
              ? 'RATE_LIMITED'
              : 'ERROR';
        setAiProviders((prev) =>
          prev.map((p) =>
            p.id === providerId
              ? {
                  ...p,
                  connectionStatus: nextStatus,
                  remainingRequests: reqRem !== null ? Number(reqRem) : p.remainingRequests,
                  remainingTokens: tokRem !== null ? Number(tokRem) : p.remainingTokens,
                  lastError: resp.ok ? null : `HTTP ${resp.status}`,
                }
              : p
          )
        );
        return resp.ok
          ? `${provider.displayName}: CONNECTED (HTTP ${resp.status})`
          : `${provider.displayName}: ${nextStatus} (HTTP ${resp.status})`;
      } catch (err) {
        const safeErr = redactApiSecrets(err instanceof Error ? err.message : 'Network error', secret);
        setAiProviders((prev) =>
          prev.map((p) => (p.id === providerId ? { ...p, connectionStatus: 'ERROR', lastError: safeErr } : p))
        );
        return `${provider.displayName}: ${safeErr}`;
      }
    },
    [aiProviders]
  );

  const refreshWebProviderModels = useCallback(
    async (providerId: string): Promise<string> => {
      const provider = providersRef.current.find((p) => p.id === providerId);
      const secret = sessionSecretsRef.current.get(providerId);
      if (!provider || !secret) return 'Add an API key first.';
      try {
        const url = `${provider.baseUrl.replace(/\/$/, '')}${provider.modelsEndpoint || '/models'}`;
        const headers: Record<string, string> = {};
        if (provider.apiFormat === 'GEMINI_COMPATIBLE') headers['x-goog-api-key'] = secret;
        else if (provider.apiFormat === 'ANTHROPIC_COMPATIBLE') {
          headers['x-api-key'] = secret;
          headers['anthropic-version'] = '2023-06-01';
        } else headers['Authorization'] = `Bearer ${secret}`;
        const resp = await fetch(url, { method: 'GET', headers });
        if (!resp.ok) {
          return `${provider.displayName}: discovery failed (HTTP ${resp.status})`;
        }
        const json = (await resp.json()) as Record<string, unknown>;
        const rawList = Array.isArray(json.data)
          ? (json.data as Array<Record<string, unknown>>)
          : Array.isArray(json.models)
            ? (json.models as Array<Record<string, unknown>>)
            : [];

        const existingMap = new Map(modelsRef.current.map((m) => [`${m.providerId}::${m.modelId}`, m]));
        const discovered: AiProviderModel[] = rawList
          .map((item, idx) => {
            const rawId = String(item.id ?? item.name ?? '').replace(/^models\//, '').trim();
            const existing = existingMap.get(`${provider.id}::${rawId}`);
            return classifyDiscoveredWebModel(provider, item, existing, idx);
          })
          .filter((x): x is AiProviderModel => x !== null)
          .slice(0, 60);

        if (discovered.length > 0 && !discovered.some((m) => m.isDefault && m.isChatCapable !== false)) {
          const firstChat = discovered.find((m) => m.isChatCapable !== false);
          if (firstChat) firstChat.isDefault = true;
        }

        const discoveredIds = new Set(discovered.map((m) => m.modelId));
        const now = Date.now();

        const nextModelsMap = new Map(modelsRef.current.map((m) => [m.id, m]));
        for (const [id, m] of nextModelsMap.entries()) {
          if (m.providerId === provider.id && m.isDiscovered && discoveredIds.size > 0 && !discoveredIds.has(m.modelId)) {
            nextModelsMap.set(id, {
              ...m,
              isEnabled: false,
              lastCheckedAt: now,
              lastErrorCategory: 'MODEL_RETIRED',
              retryEligible: false,
              lastTestStatus: 'MODEL_UNAVAILABLE',
              unavailableReason: 'Model no longer listed by provider /models catalog',
            });
          }
        }
        discovered.forEach((m) => nextModelsMap.set(m.id, m));
        const nextModels = Array.from(nextModelsMap.values());
        modelsRef.current = nextModels;
        setAiModels(nextModels);

        setAiProviders((prev) => {
          const nextProviders = prev.map((p) =>
            p.id === providerId
              ? { ...p, connectionStatus: 'CONNECTED' as const, lastRefreshAt: now, lastError: null }
              : p
          );
          providersRef.current = nextProviders;
          return nextProviders;
        });
        return `Discovered ${discovered.length} model(s) from ${provider.displayName}.`;
      } catch (err) {
        return `Discovery error: ${redactApiSecrets(err instanceof Error ? err.message : 'Unknown', secret)}`;
      }
    },
    []
  );

  const verifySingleWebModelInference = useCallback(
    async (providerId: string, modelId?: string, allowBillable: boolean = false): Promise<string> => {
      const provider = providersRef.current.find((p) => p.id === providerId);
      const secret = sessionSecretsRef.current.get(providerId);
      if (!provider || !secret) return 'Add an API key first.';

      const providerModels = modelsRef.current.filter((m) => m.providerId === providerId);
      const candidate = modelId
        ? providerModels.find((m) => m.modelId === modelId)
        : selectOrderedSmartRouteCandidates([provider], providerModels, entitlementsRef.current, { allowBillable })[0]?.model ??
          providerModels.find((m) => m.isEnabled && m.isChatCapable !== false);

      if (!candidate) {
        return `${provider.displayName}: No eligible chat model found to verify.`;
      }

      const policy = evaluateModelPolicy(provider, candidate, entitlementsRef.current);
      if ((policy.isBillable || policy.status === 'UNKNOWN_CHECKING') && !allowBillable) {
        return `${candidate.modelId}: Blocked by zero-cost policy (${policy.status}). Explicit approval required.`;
      }

      const startedAt = Date.now();
      try {
        const cleanBase = provider.baseUrl.replace(/\/$/, '');
        const headers: Record<string, string> = { 'Content-Type': 'application/json' };
        let url = `${cleanBase}/chat/completions`;
        let body: string;

        if (provider.apiFormat === 'GEMINI_COMPATIBLE') {
          headers['x-goog-api-key'] = secret;
          url = `${cleanBase}/models/${encodeURIComponent(candidate.modelId)}:generateContent`;
          body = JSON.stringify({
            contents: [{ role: 'user', parts: [{ text: 'Reply with OK.' }] }],
            generationConfig: { maxOutputTokens: 8, temperature: 0.0 },
          });
        } else if (provider.apiFormat === 'ANTHROPIC_COMPATIBLE') {
          headers['x-api-key'] = secret;
          headers['anthropic-version'] = '2023-06-01';
          url = `${cleanBase}/messages`;
          body = JSON.stringify({
            model: candidate.modelId,
            max_tokens: 8,
            messages: [{ role: 'user', content: 'Reply with OK.' }],
          });
        } else {
          headers['Authorization'] = `Bearer ${secret}`;
          body = JSON.stringify({
            model: candidate.modelId,
            max_tokens: 8,
            temperature: 0.0,
            messages: [{ role: 'user', content: 'Reply with OK.' }],
          });
        }

        const resp = await fetch(url, { method: 'POST', headers, body });
        const latencyMs = Math.max(1, Date.now() - startedAt);
        const rawText = await resp.text();
        const now = Date.now();

        if (!resp.ok) {
          const lower = rawText.toLowerCase();
          const retryAfter = Number(resp.headers.get('retry-after') || '60');
          const cooldownMs = (Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : 60) * 1000;
          let errorCategory = 'PROVIDER_OUTAGE';
          let retryEligible = true;
          let nextCooldown: number | null = now + 30_000;
          let unavailableReason: string | null = null;
          let testStatus: AiProviderModel['lastTestStatus'] = 'ERROR';

          if (resp.status === 401 || resp.status === 403) {
            errorCategory = 'INVALID_CREDENTIALS';
            retryEligible = false;
            testStatus = 'INVALID_KEY';
          } else if (resp.status === 404) {
            errorCategory = 'MODEL_RETIRED';
            retryEligible = false;
            unavailableReason = `HTTP 404: model not found or retired`;
            testStatus = 'MODEL_UNAVAILABLE';
          } else if (resp.status === 429) {
            errorCategory = 'RATE_LIMIT_429';
            retryEligible = true;
            nextCooldown = now + cooldownMs;
            testStatus = 'RATE_LIMITED';
          } else if (resp.status === 400 && (lower.includes('context') || lower.includes('token limit'))) {
            errorCategory = 'CONTEXT_LENGTH_EXCEEDED';
            retryEligible = true;
            nextCooldown = null;
            testStatus = 'MODEL_UNAVAILABLE';
          } else if (resp.status === 400) {
            errorCategory = 'INVALID_REQUEST';
            retryEligible = false;
            unavailableReason = `HTTP 400: unsupported request parameters`;
            testStatus = 'MODEL_UNAVAILABLE';
          }

          const nextModels = modelsRef.current.map((m) =>
            m.id === candidate.id
              ? {
                  ...m,
                  lastTestStatus: testStatus,
                  lastCheckedAt: now,
                  lastErrorCategory: errorCategory,
                  retryEligible,
                  failureCount: (m.failureCount ?? 0) + 1,
                  cooldownUntilMillis: nextCooldown,
                  lastTestError: redactApiSecrets(`HTTP ${resp.status}: ${rawText.slice(0, 140)}`, secret),
                  unavailableReason,
                }
              : m
          );
          modelsRef.current = nextModels;
          setAiModels(nextModels);
          return `${candidate.modelId}: inference check failed (${errorCategory} HTTP ${resp.status})`;
        }

        const nextAvgLatency =
          candidate.avgLatencyMs && candidate.successCount
            ? Math.round((candidate.avgLatencyMs * candidate.successCount + latencyMs) / (candidate.successCount + 1))
            : latencyMs;

        const nextModels = modelsRef.current.map((m) =>
          m.id === candidate.id
            ? {
                ...m,
                lastVerifiedAt: now,
                lastTestStatus: 'CONNECTED' as const,
                lastCheckedAt: now,
                lastSuccessfulInferenceAt: now,
                lastErrorCategory: '',
                retryEligible: true,
                successCount: (m.successCount ?? 0) + 1,
                avgLatencyMs: nextAvgLatency,
                cooldownUntilMillis: null,
                lastTestError: null,
                unavailableReason: null,
              }
            : m
        );
        modelsRef.current = nextModels;
        setAiModels(nextModels);
        return `${candidate.modelId}: ACTIVE (${latencyMs}ms live inference verified)`;
      } catch (err) {
        const now = Date.now();
        const safeErr = redactApiSecrets(err instanceof Error ? err.message : 'Network error', secret);
        const nextModels = modelsRef.current.map((m) =>
          m.id === candidate.id
            ? {
                ...m,
                lastTestStatus: 'ERROR' as const,
                lastCheckedAt: now,
                lastErrorCategory: 'NETWORK_ERROR',
                retryEligible: true,
                failureCount: (m.failureCount ?? 0) + 1,
                cooldownUntilMillis: now + 30_000,
                lastTestError: safeErr,
              }
            : m
        );
        modelsRef.current = nextModels;
        setAiModels(nextModels);
        return `${candidate.modelId}: temporarily unavailable (${safeErr})`;
      }
    },
    []
  );

  const onboardWebApiKey = useCallback(
    async (explicitProviderId: string | null, rawKey: string): Promise<string> => {
      const clean = rawKey.trim();
      if (clean.length < 8) return 'Invalid API key (minimum 8 characters).';
      const targetId = explicitProviderId || identifyProviderFromApiKey(clean)[0]?.providerId || 'google_gemini';
      sessionSecretsRef.current.set(targetId, clean);
      setAiProviders((prev) => {
        const next = prev.map((p) =>
          p.id === targetId
            ? { ...p, hasKey: true, isEnabled: true, maskedKeyHint: maskApiKey(clean) }
            : p
        );
        providersRef.current = next;
        return next;
      });
      const testMsg = await testWebProviderConnection(targetId);
      const discMsg = await refreshWebProviderModels(targetId);
      const targetProvider = providersRef.current.find((p) => p.id === targetId);
      if (
        targetProvider &&
        targetProvider.connectionStatus === 'CONNECTED' &&
        (targetProvider.freeTierStatus === 'FREE_VERIFIED' || targetProvider.freeTierStatus === 'FREE_LIMITED')
      ) {
        const topReady = selectOrderedSmartRouteCandidates(
          [targetProvider],
          modelsRef.current.filter((m) => m.providerId === targetId),
          entitlementsRef.current
        )[0]?.model;
        const recentProbe =
          topReady?.lastSuccessfulInferenceAt && Date.now() - topReady.lastSuccessfulInferenceAt < 5 * 60 * 1000;
        if (topReady && !recentProbe) {
          const probeMsg = await verifySingleWebModelInference(targetId, topReady.modelId, false);
          return `${testMsg} · ${discMsg} · ${probeMsg}`;
        }
      }
      return `${testMsg} · ${discMsg}`;
    },
    [testWebProviderConnection, refreshWebProviderModels, verifySingleWebModelInference]
  );

  const removeWebApiKey = useCallback((providerId: string) => {
    sessionSecretsRef.current.delete(providerId);
    setAiProviders((prev) =>
      prev.map((p) =>
        p.id === providerId
          ? { ...p, hasKey: false, maskedKeyHint: null, connectionStatus: 'NOT_CONNECTED', lastError: null }
          : p
      )
    );
  }, []);

  const addWebEntitlement = useCallback(
    (
      providerId: string,
      planType: AiProviderEntitlement['planType'],
      planName: string,
      creditsUsd: number | null
    ) => {
      const ent: AiProviderEntitlement = {
        id: `ent_${Date.now()}_${Math.random()}`,
        providerId,
        planType,
        planName,
        verificationStatus: 'USER_DECLARED_NOT_VERIFIED',
        includedModelsCsv: '*',
        creditsRemainingUsd: creditsUsd,
        resetPeriod: 'MONTHLY',
        validUntil: null,
      };
      setAiEntitlements((prev) => [ent, ...prev]);
    },
    []
  );

  const deleteWebEntitlement = useCallback((id: string) => {
    setAiEntitlements((prev) => prev.filter((e) => e.id !== id));
  }, []);

  const toggleWebPaidPolicy = useCallback((providerId: string, enabled: boolean, maxSpendUsd: number) => {
    setAiProviders((prev) =>
      prev.map((p) =>
        p.id === providerId
          ? { ...p, paidUsageEnabled: enabled && maxSpendUsd > 0, paidMaxSpendUsd: Math.max(0, maxSpendUsd) }
          : p
      )
    );
  }, []);

  const disableAllWebPaidUsage = useCallback(() => {
    setAiProviders((prev) => prev.map((p) => ({ ...p, paidUsageEnabled: false })));
    setAiModels((prev) => prev.map((m) => ({ ...m, paidUsageApproved: false })));
  }, []);

  const toggleWebModelEnabled = useCallback((modelId: string, enabled: boolean) => {
    setAiModels((prev) => prev.map((m) => (m.id === modelId ? { ...m, isEnabled: enabled } : m)));
  }, []);

  const updateWebModelPricing = useCallback(
    (modelId: string, inputPrice: number | null, outputPrice: number | null, freeEligible: boolean | null) => {
      setAiModels((prev) =>
        prev.map((m) =>
          m.id === modelId
            ? {
                ...m,
                inputPricePerMillionUsd: inputPrice,
                outputPricePerMillionUsd: outputPrice,
                freeTierEligible: freeEligible,
              }
            : m
        )
      );
    },
    []
  );

  return {
    projects,
    notifications,
    deliverables,
    assistantNotes,
    settings,
    aiProviders,
    aiModels,
    aiEntitlements,
    createProject,
    updateProject,
    deleteProject,
    addTask,
    updateTaskStatus,
    deleteTask,
    addAssistantNote,
    deleteAssistantNote,
    exportFullBackupJson,
    exportProjectMarkdown,
    importBackupJson,
    deleteDeliverable,
    markAllNotificationsRead,
    clearAllNotifications,
    resetAllLocalData,
    setLanguage,
    setDarkTheme,
    onboardWebApiKey,
    removeWebApiKey,
    testWebProviderConnection,
    refreshWebProviderModels,
    verifySingleWebModelInference,
    addWebEntitlement,
    deleteWebEntitlement,
    toggleWebPaidPolicy,
    disableAllWebPaidUsage,
    toggleWebModelEnabled,
    updateWebModelPricing,
  };
}
