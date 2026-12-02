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
  | 'agents'
  | 'resources'
  | 'quota'
  | 'files'
  | 'notifications'
  | 'settings';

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
