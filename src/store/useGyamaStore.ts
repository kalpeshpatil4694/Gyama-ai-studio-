import { useCallback, useEffect, useState } from 'react';
import {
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

  return {
    projects,
    notifications,
    deliverables,
    assistantNotes,
    settings,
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
  };
}
