import React, { useMemo, useState } from 'react';
import {
  ArrowLeft,
  CheckCircle2,
  Circle,
  Clock,
  Download,
  Edit3,
  FileText,
  FolderOpen,
  Plus,
  Search,
  Send,
  Trash2,
} from 'lucide-react';
import {
  AppLanguage,
  GyamaProject,
  LocalAssistantNote,
  ProjectPriority,
  ProjectStatus,
  ScreenId,
  TaskStatus,
} from '../types/gyama';
import {
  getPriorityLabel,
  getStatusLabel,
  getTaskStatusLabel,
  t,
  TranslationKey,
} from '../data/translations';
import { calculateProjectCompletion, validateProjectFields } from '../store/useGyamaStore';

function formatDate(ts: number, lang: AppLanguage): string {
  return new Date(ts).toLocaleDateString(lang === 'mr' ? 'mr-IN' : 'en-US', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  });
}

function statusTextColor(status: ProjectStatus): string {
  switch (status) {
    case 'COMPLETED':
      return 'text-emerald-600 dark:text-emerald-400';
    case 'IN_PROGRESS':
      return 'text-blue-600 dark:text-blue-400';
    case 'ON_HOLD':
      return 'text-amber-600 dark:text-amber-400';
    default:
      return 'text-slate-600 dark:text-slate-400';
  }
}

// ============================================================================
// 2. FOUNDER DASHBOARD
// ============================================================================
export function FounderDashboardView({
  lang,
  projects,
  onNavigate,
  onOpenProject,
  onDownloadAndroidZip,
}: {
  lang: AppLanguage;
  projects: GyamaProject[];
  onNavigate: (screen: ScreenId) => void;
  onOpenProject: (id: string) => void;
  onDownloadAndroidZip: () => void;
}) {
  const allTasks = useMemo(() => projects.flatMap((p) => p.tasks), [projects]);
  const completedTasks = useMemo(
    () => allTasks.filter((task) => task.status === 'DONE').length,
    [allTasks]
  );
  const overallProgress = allTasks.length === 0 ? 0 : Math.floor((completedTasks * 100) / allTasks.length);

  return (
    <div className="space-y-8">
      <section className="flex flex-col lg:flex-row lg:items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-slate-900 dark:text-white [text-wrap:balance]">
            {t(lang, 'welcomeHeading')}
          </h1>
          <p className="mt-1.5 text-sm text-slate-600 dark:text-slate-400 max-w-2xl">
            {t(lang, 'welcomeSub')}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={() => onNavigate('new_project')}
            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Plus className="w-4 h-4" />
            <span>{t(lang, 'navNewProject')}</span>
          </button>
          <button
            type="button"
            onClick={onDownloadAndroidZip}
            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111827] hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-800 dark:text-slate-200 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Download className="w-4 h-4" />
            <span>{t(lang, 'downloadAndroidZip')}</span>
          </button>
        </div>
      </section>

      {/* Honest KPI Strip — Strictly computed from real saved records */}
      <section className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        {[
          { label: t(lang, 'metricProjects'), value: String(projects.length) },
          { label: t(lang, 'metricTasks'), value: String(allTasks.length) },
          { label: t(lang, 'metricCompleted'), value: String(completedTasks) },
          { label: t(lang, 'metricProgress'), value: `${overallProgress}%` },
        ].map((metric) => (
          <div
            key={metric.label}
            className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800"
          >
            <div className="text-xs font-medium text-slate-500 dark:text-slate-400">
              {metric.label}
            </div>
            <div className="mt-2 text-2xl sm:text-3xl font-bold font-mono tabular-nums text-slate-900 dark:text-white">
              {metric.value}
            </div>
          </div>
        ))}
      </section>

      {/* Native Android Deliverable Callout */}
      <section className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 flex flex-col md:flex-row md:items-center justify-between gap-4">
        <div className="space-y-1">
          <div className="text-xs font-mono text-blue-600 dark:text-blue-400">
            Kotlin · Jetpack Compose · Room · GitHub Actions CI
          </div>
          <h2 className="text-base font-semibold text-slate-900 dark:text-white">
            {t(lang, 'androidBannerTitle')}
          </h2>
          <p className="text-sm text-slate-600 dark:text-slate-400 max-w-2xl">
            {t(lang, 'androidBannerDesc')}
          </p>
        </div>
        <button
          type="button"
          onClick={() => onNavigate('files')}
          className="px-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 text-sm font-medium text-slate-800 dark:text-slate-100 transition-colors whitespace-nowrap shrink-0 cursor-pointer"
        >
          {t(lang, 'openAndroidHub')}
        </button>
      </section>

      {/* Recent Projects */}
      <section className="space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-semibold text-slate-900 dark:text-white">
            {t(lang, 'recentProjectsTitle')}
          </h2>
          {projects.length > 0 && (
            <button
              type="button"
              onClick={() => onNavigate('projects')}
              className="text-sm font-medium text-blue-600 dark:text-blue-400 hover:underline whitespace-nowrap shrink-0 cursor-pointer"
            >
              {t(lang, 'viewAllProjects')}
            </button>
          )}
        </div>

        {projects.length === 0 ? (
          <div className="p-10 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 text-center flex flex-col items-center">
            <FolderOpen className="w-8 h-8 text-slate-400 dark:text-slate-500 mb-3" />
            <h3 className="text-base font-semibold text-slate-900 dark:text-white">
              {t(lang, 'noProjectsTitle')}
            </h3>
            <p className="mt-1 text-sm text-slate-600 dark:text-slate-400 max-w-md">
              {t(lang, 'noProjectsDesc')}
            </p>
            <button
              type="button"
              onClick={() => onNavigate('new_project')}
              className="mt-5 inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Plus className="w-4 h-4" />
              <span>{t(lang, 'createFirstProject')}</span>
            </button>
          </div>
        ) : (
          <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
            {projects.slice(0, 5).map((project) => {
              const pct = calculateProjectCompletion(project);
              const done = project.tasks.filter((tk) => tk.status === 'DONE').length;
              return (
                <button
                  key={project.id}
                  type="button"
                  onClick={() => onOpenProject(project.id)}
                  className="w-full text-left p-4 sm:px-5 hover:bg-slate-50 dark:hover:bg-slate-800/50 transition-colors flex flex-col sm:flex-row sm:items-center justify-between gap-3 cursor-pointer"
                >
                  <div className="min-w-0">
                    <div className="font-semibold text-slate-900 dark:text-white truncate">
                      {project.name}
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs text-slate-500 dark:text-slate-400">
                      <span className={statusTextColor(project.status)}>
                        {getStatusLabel(lang, project.status)}
                      </span>
                      <span aria-hidden="true">·</span>
                      <span>{getPriorityLabel(lang, project.priority)}</span>
                      <span aria-hidden="true">·</span>
                      <span className="font-mono tabular-nums">
                        {done}/{project.tasks.length} ({pct}%)
                      </span>
                      <span aria-hidden="true">·</span>
                      <span className="font-mono tabular-nums">{formatDate(project.updatedAt, lang)}</span>
                    </div>
                  </div>
                  <div className="w-full sm:w-36 shrink-0">
                    <div className="h-1.5 w-full rounded-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
                      <div
                        className="h-full bg-blue-600 dark:bg-blue-500 transition-all"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}

// ============================================================================
// 3. NEW PROJECT SCREEN
// ============================================================================
export function NewProjectView({
  lang,
  onCreate,
  onCancel,
}: {
  lang: AppLanguage;
  onCreate: (data: {
    name: string;
    description: string;
    requirements: string;
    priority: ProjectPriority;
  }) => void;
  onCancel: () => void;
}) {
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [requirements, setRequirements] = useState('');
  const [priority, setPriority] = useState<ProjectPriority>('MEDIUM');
  const [errorKey, setErrorKey] = useState<string | null>(null);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const err = validateProjectFields(name, description, requirements);
    if (err) {
      setErrorKey(err);
      return;
    }
    setErrorKey(null);
    onCreate({ name, description, requirements, priority });
  };

  return (
    <div className="max-w-2xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          {t(lang, 'navNewProject')}
        </h1>
        <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
          {t(lang, 'newProjectSubtitle')}
        </p>
      </div>

      <form
        onSubmit={handleSubmit}
        className="p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-5"
      >
        {errorKey && (
          <div
            role="alert"
            className="p-3 rounded-lg bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-900 text-sm text-red-700 dark:text-red-300"
          >
            {t(lang, errorKey as TranslationKey)}
          </div>
        )}

        <div>
          <label className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-1.5">
            {t(lang, 'fieldName')}
          </label>
          <input
            type="text"
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              if (errorKey) setErrorKey(null);
            }}
            placeholder={t(lang, 'fieldNamePlaceholder')}
            maxLength={120}
            className="w-full px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-1.5">
            {t(lang, 'fieldDesc')}
          </label>
          <textarea
            rows={3}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            placeholder={t(lang, 'fieldDescPlaceholder')}
            maxLength={2000}
            className="w-full px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-1.5">
            {t(lang, 'fieldReq')}
          </label>
          <textarea
            rows={4}
            value={requirements}
            onChange={(e) => setRequirements(e.target.value)}
            placeholder={t(lang, 'fieldReqPlaceholder')}
            maxLength={5000}
            className="w-full px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
        </div>

        <div>
          <span className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-2">
            {t(lang, 'fieldPriority')}
          </span>
          <div className="inline-flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#0B111E] border border-slate-200 dark:border-slate-800">
            {(['LOW', 'MEDIUM', 'HIGH'] as ProjectPriority[]).map((level) => (
              <button
                key={level}
                type="button"
                onClick={() => setPriority(level)}
                className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                  priority === level
                    ? 'bg-blue-600 text-white'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
                }`}
              >
                {getPriorityLabel(lang, level)}
              </button>
            ))}
          </div>
        </div>

        <div className="pt-2 flex items-center gap-3">
          <button
            type="submit"
            className="px-5 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            {t(lang, 'saveProject')}
          </button>
          <button
            type="button"
            onClick={onCancel}
            className="px-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-700 dark:text-slate-300 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            {t(lang, 'cancel')}
          </button>
        </div>
      </form>
    </div>
  );
}

// ============================================================================
// 4. AI ASSISTANT SCREEN (STRICTLY HONEST NOT CONNECTED / LOCAL ONLY STATE)
// ============================================================================
export function AiAssistantView({
  lang,
  notes,
  onAddNote,
  onDeleteNote,
}: {
  lang: AppLanguage;
  notes: LocalAssistantNote[];
  onAddNote: (content: string) => void;
  onDeleteNote: (id: string) => void;
}) {
  const [draft, setDraft] = useState('');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!draft.trim()) return;
    onAddNote(draft);
    setDraft('');
  };

  return (
    <div className="max-w-3xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          {t(lang, 'navAssistant')}
        </h1>
        <p className="mt-1 text-xs font-mono text-amber-600 dark:text-amber-400">
          {t(lang, 'notConnected')} · {t(lang, 'localOnly')}
        </p>
      </div>

      <div className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-1.5">
        <h2 className="text-sm font-semibold text-slate-900 dark:text-white">
          {t(lang, 'aiBannerTitle')}
        </h2>
        <p className="text-sm text-slate-600 dark:text-slate-400 leading-relaxed">
          {t(lang, 'aiBannerDesc')}
        </p>
      </div>

      <div className="rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 flex flex-col min-h-[340px]">
        <div className="flex-1 p-5 space-y-3 overflow-y-auto max-h-[420px]">
          {notes.length === 0 ? (
            <p className="text-sm text-slate-500 dark:text-slate-400 py-12 text-center">
              {t(lang, 'aiEmptyNotes')}
            </p>
          ) : (
            notes.map((note) => (
              <div
                key={note.id}
                className="p-4 rounded-lg bg-slate-50 dark:bg-[#0B111E] border border-slate-200 dark:border-slate-800 space-y-2"
              >
                <div className="flex items-start justify-between gap-3">
                  <p className="text-sm text-slate-900 dark:text-slate-100 whitespace-pre-wrap">
                    {note.content}
                  </p>
                  <button
                    type="button"
                    onClick={() => onDeleteNote(note.id)}
                    aria-label={t(lang, 'delete')}
                    className="p-1.5 rounded-md text-slate-400 hover:text-red-500 hover:bg-slate-200/60 dark:hover:bg-slate-800 cursor-pointer shrink-0"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
                <div className="text-xs text-slate-500 dark:text-slate-400 font-mono tabular-nums">
                  {t(lang, 'aiNoteSavedFooter')} · {formatDate(note.createdAt, lang)}
                </div>
              </div>
            ))
          )}
        </div>

        <form
          onSubmit={handleSubmit}
          className="p-4 border-t border-slate-200 dark:border-slate-800 flex flex-col sm:flex-row gap-2.5"
        >
          <input
            type="text"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            placeholder={t(lang, 'aiInputPlaceholder')}
            className="flex-1 px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
          <button
            type="submit"
            className="inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Send className="w-4 h-4" />
            <span>{t(lang, 'aiSaveNoteBtn')}</span>
          </button>
        </form>
      </div>
    </div>
  );
}

// ============================================================================
// 5. PROJECTS LIST SCREEN (SEARCH, FILTER, EDIT, DELETE WITH CONFIRMATION)
// ============================================================================
export function ProjectsListView({
  lang,
  projects,
  onNewProject,
  onOpenProject,
  onRequestDelete,
}: {
  lang: AppLanguage;
  projects: GyamaProject[];
  onNewProject: () => void;
  onOpenProject: (id: string) => void;
  onRequestDelete: (project: GyamaProject) => void;
}) {
  const [query, setQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<ProjectStatus | 'ALL'>('ALL');

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return projects.filter((p) => {
      const matchesStatus = statusFilter === 'ALL' || p.status === statusFilter;
      const matchesQuery =
        !q ||
        p.name.toLowerCase().includes(q) ||
        p.description.toLowerCase().includes(q) ||
        p.requirements.toLowerCase().includes(q);
      return matchesStatus && matchesQuery;
    });
  }, [projects, query, statusFilter]);

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            {t(lang, 'navProjects')}
          </h1>
          <p className="mt-1 text-xs font-mono tabular-nums text-slate-500 dark:text-slate-400">
            {projects.length} {t(lang, 'metricProjects')} · {t(lang, 'localOnly')}
          </p>
        </div>
        <button
          type="button"
          onClick={onNewProject}
          className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer self-start"
        >
          <Plus className="w-4 h-4" />
          <span>{t(lang, 'navNewProject')}</span>
        </button>
      </div>

      {/* Search & Segmented Filter Controls */}
      <div className="flex flex-col md:flex-row gap-3">
        <div className="relative flex-1">
          <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={t(lang, 'searchPlaceholder')}
            className="w-full pl-10 pr-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111827] text-slate-900 dark:text-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
        </div>

        <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-200/70 dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-x-auto">
          {(['ALL', 'PLANNING', 'IN_PROGRESS', 'COMPLETED', 'ON_HOLD'] as const).map((st) => (
            <button
              key={st}
              type="button"
              onClick={() => setStatusFilter(st)}
              className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                statusFilter === st
                  ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white shadow-xs'
                  : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
              }`}
            >
              {st === 'ALL' ? t(lang, 'filterAll') : getStatusLabel(lang, st)}
            </button>
          ))}
        </div>
      </div>

      {projects.length === 0 ? (
        <div className="p-10 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 text-center flex flex-col items-center">
          <FolderOpen className="w-8 h-8 text-slate-400 mb-3" />
          <h3 className="text-base font-semibold text-slate-900 dark:text-white">
            {t(lang, 'noProjectsTitle')}
          </h3>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400 max-w-md">
            {t(lang, 'noProjectsDesc')}
          </p>
          <button
            type="button"
            onClick={onNewProject}
            className="mt-5 inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Plus className="w-4 h-4" />
            <span>{t(lang, 'createFirstProject')}</span>
          </button>
        </div>
      ) : filtered.length === 0 ? (
        <div className="p-8 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 text-center space-y-3">
          <p className="text-sm text-slate-600 dark:text-slate-400">{t(lang, 'noSearchMatches')}</p>
          <button
            type="button"
            onClick={() => {
              setQuery('');
              setStatusFilter('ALL');
            }}
            className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            {t(lang, 'clearFilters')}
          </button>
        </div>
      ) : (
        <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
          {filtered.map((project) => {
            const pct = calculateProjectCompletion(project);
            const done = project.tasks.filter((tk) => tk.status === 'DONE').length;
            return (
              <div
                key={project.id}
                className="p-4 sm:px-5 hover:bg-slate-50 dark:hover:bg-slate-800/40 transition-colors flex flex-col sm:flex-row sm:items-center justify-between gap-4"
              >
                <button
                  type="button"
                  onClick={() => onOpenProject(project.id)}
                  className="text-left flex-1 min-w-0 cursor-pointer"
                >
                  <div className="font-semibold text-slate-900 dark:text-white truncate">
                    {project.name}
                  </div>
                  <div className="mt-1 flex flex-wrap items-center gap-x-2 text-xs text-slate-500 dark:text-slate-400">
                    <span className={statusTextColor(project.status)}>
                      {getStatusLabel(lang, project.status)}
                    </span>
                    <span aria-hidden="true">·</span>
                    <span>{getPriorityLabel(lang, project.priority)}</span>
                    <span aria-hidden="true">·</span>
                    <span className="font-mono tabular-nums">
                      {done}/{project.tasks.length} ({pct}%)
                    </span>
                    <span aria-hidden="true">·</span>
                    <span className="font-mono tabular-nums">{formatDate(project.updatedAt, lang)}</span>
                  </div>
                  {project.description && (
                    <p className="mt-1.5 text-sm text-slate-600 dark:text-slate-400 line-clamp-1">
                      {project.description}
                    </p>
                  )}
                </button>

                <div className="flex items-center gap-3 shrink-0">
                  <div className="w-28">
                    <div className="h-1.5 w-full rounded-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
                      <div
                        className="h-full bg-blue-600 dark:bg-blue-500"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => onRequestDelete(project)}
                    aria-label={t(lang, 'delete')}
                    className="p-2 rounded-lg text-slate-400 hover:text-red-500 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors cursor-pointer"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

// ============================================================================
// 6. PROJECT DETAILS SCREEN
// ============================================================================
export function ProjectDetailsView({
  lang,
  project,
  onBack,
  onUpdateProject,
  onRequestDelete,
  onAddTask,
  onUpdateTaskStatus,
  onDeleteTask,
  onExportMarkdown,
}: {
  lang: AppLanguage;
  project: GyamaProject | undefined;
  onBack: () => void;
  onUpdateProject: (
    projectId: string,
    patch: Partial<Pick<GyamaProject, 'name' | 'description' | 'requirements' | 'priority' | 'status'>>
  ) => void;
  onRequestDelete: (project: GyamaProject) => void;
  onAddTask: (projectId: string, title: string) => boolean;
  onUpdateTaskStatus: (projectId: string, taskId: string, status: TaskStatus) => void;
  onDeleteTask: (projectId: string, taskId: string) => void;
  onExportMarkdown: (project: GyamaProject) => void;
}) {
  const [isEditing, setIsEditing] = useState(false);
  const [editName, setEditName] = useState(project?.name ?? '');
  const [editDesc, setEditDesc] = useState(project?.description ?? '');
  const [editReq, setEditReq] = useState(project?.requirements ?? '');
  const [editPriority, setEditPriority] = useState<ProjectPriority>(project?.priority ?? 'MEDIUM');
  const [editStatus, setEditStatus] = useState<ProjectStatus>(project?.status ?? 'PLANNING');
  const [editError, setEditError] = useState<string | null>(null);

  const [newTaskTitle, setNewTaskTitle] = useState('');
  const [taskError, setTaskError] = useState<string | null>(null);

  if (!project) {
    return (
      <div className="p-10 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 text-center space-y-4">
        <p className="text-sm text-slate-600 dark:text-slate-400">{t(lang, 'noProjectsTitle')}</p>
        <button
          type="button"
          onClick={onBack}
          className="px-4 py-2 rounded-lg bg-blue-600 text-white text-sm font-medium cursor-pointer"
        >
          {t(lang, 'backToProjects')}
        </button>
      </div>
    );
  }

  const pct = calculateProjectCompletion(project);
  const doneCount = project.tasks.filter((tk) => tk.status === 'DONE').length;

  const startEdit = () => {
    setEditName(project.name);
    setEditDesc(project.description);
    setEditReq(project.requirements);
    setEditPriority(project.priority);
    setEditStatus(project.status);
    setEditError(null);
    setIsEditing(true);
  };

  const saveEdit = (e: React.FormEvent) => {
    e.preventDefault();
    const err = validateProjectFields(editName, editDesc, editReq);
    if (err) {
      setEditError(err);
      return;
    }
    onUpdateProject(project.id, {
      name: editName,
      description: editDesc,
      requirements: editReq,
      priority: editPriority,
      status: editStatus,
    });
    setIsEditing(false);
  };

  const handleAddTask = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newTaskTitle.trim()) {
      setTaskError('errTaskRequired');
      return;
    }
    if (newTaskTitle.trim().length > 120) {
      setTaskError('errTaskLong');
      return;
    }
    onAddTask(project.id, newTaskTitle);
    setNewTaskTitle('');
    setTaskError(null);
  };

  const cycleStatus = (current: TaskStatus): TaskStatus => {
    if (current === 'TODO') return 'IN_PROGRESS';
    if (current === 'IN_PROGRESS') return 'DONE';
    return 'TODO';
  };

  return (
    <div className="max-w-4xl space-y-6">
      <button
        type="button"
        onClick={onBack}
        className="inline-flex items-center gap-1.5 text-sm font-medium text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white cursor-pointer"
      >
        <ArrowLeft className="w-4 h-4" />
        <span>{t(lang, 'backToProjects')}</span>
      </button>

      {/* Project Overview / Edit Form */}
      <section className="p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800">
        {isEditing ? (
          <form onSubmit={saveEdit} className="space-y-4">
            {editError && (
              <div className="p-3 rounded-lg bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-900 text-sm text-red-700 dark:text-red-300">
                {t(lang, editError as TranslationKey)}
              </div>
            )}
            <div>
              <label className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-1">
                {t(lang, 'fieldName')}
              </label>
              <input
                type="text"
                value={editName}
                onChange={(e) => setEditName(e.target.value)}
                className="w-full px-3.5 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
              />
            </div>
            <div>
              <label className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-1">
                {t(lang, 'fieldDesc')}
              </label>
              <textarea
                rows={3}
                value={editDesc}
                onChange={(e) => setEditDesc(e.target.value)}
                className="w-full px-3.5 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
              />
            </div>
            <div>
              <label className="block text-sm font-medium text-slate-800 dark:text-slate-200 mb-1">
                {t(lang, 'fieldReq')}
              </label>
              <textarea
                rows={4}
                value={editReq}
                onChange={(e) => setEditReq(e.target.value)}
                className="w-full px-3.5 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
              />
            </div>
            <div className="grid sm:grid-cols-2 gap-4">
              <div>
                <label className="block text-xs font-medium text-slate-500 dark:text-slate-400 mb-1.5">
                  {t(lang, 'fieldPriority')}
                </label>
                <select
                  value={editPriority}
                  onChange={(e) => setEditPriority(e.target.value as ProjectPriority)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
                >
                  {(['LOW', 'MEDIUM', 'HIGH'] as ProjectPriority[]).map((p) => (
                    <option key={p} value={p}>
                      {getPriorityLabel(lang, p)}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-500 dark:text-slate-400 mb-1.5">
                  {t(lang, 'fieldStatus')}
                </label>
                <select
                  value={editStatus}
                  onChange={(e) => setEditStatus(e.target.value as ProjectStatus)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-sm text-slate-900 dark:text-white"
                >
                  {(['PLANNING', 'IN_PROGRESS', 'COMPLETED', 'ON_HOLD'] as ProjectStatus[]).map((s) => (
                    <option key={s} value={s}>
                      {getStatusLabel(lang, s)}
                    </option>
                  ))}
                </select>
              </div>
            </div>
            <div className="flex items-center gap-2.5 pt-2">
              <button
                type="submit"
                className="px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium cursor-pointer"
              >
                {t(lang, 'saveChanges')}
              </button>
              <button
                type="button"
                onClick={() => setIsEditing(false)}
                className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-sm text-slate-700 dark:text-slate-300 cursor-pointer"
              >
                {t(lang, 'cancel')}
              </button>
            </div>
          </form>
        ) : (
          <div className="space-y-5">
            <div className="flex flex-col sm:flex-row sm:items-start justify-between gap-4">
              <div>
                <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
                  {project.name}
                </h1>
                <div className="mt-1.5 flex flex-wrap items-center gap-x-2 text-xs text-slate-500 dark:text-slate-400">
                  <span className={statusTextColor(project.status)}>
                    {getStatusLabel(lang, project.status)}
                  </span>
                  <span aria-hidden="true">·</span>
                  <span>{getPriorityLabel(lang, project.priority)}</span>
                  <span aria-hidden="true">·</span>
                  <span className="font-mono tabular-nums">
                    {doneCount}/{project.tasks.length} ({pct}%)
                  </span>
                  <span aria-hidden="true">·</span>
                  <span className="font-mono tabular-nums">{formatDate(project.updatedAt, lang)}</span>
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={() => onExportMarkdown(project)}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 text-xs font-medium text-slate-800 dark:text-slate-200 whitespace-nowrap shrink-0 cursor-pointer"
                >
                  <FileText className="w-3.5 h-3.5" />
                  <span>{t(lang, 'exportMarkdownBtn')}</span>
                </button>
                <button
                  type="button"
                  onClick={startEdit}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 text-xs font-medium text-slate-800 dark:text-slate-200 whitespace-nowrap shrink-0 cursor-pointer"
                >
                  <Edit3 className="w-3.5 h-3.5" />
                  <span>{t(lang, 'edit')}</span>
                </button>
                <button
                  type="button"
                  onClick={() => onRequestDelete(project)}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-red-300 dark:border-red-900/60 hover:bg-red-50 dark:hover:bg-red-950/40 text-xs font-medium text-red-600 dark:text-red-400 whitespace-nowrap shrink-0 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>{t(lang, 'delete')}</span>
                </button>
              </div>
            </div>

            <div className="h-2 w-full rounded-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
              <div
                className="h-full bg-blue-600 dark:bg-blue-500 transition-all"
                style={{ width: `${pct}%` }}
              />
            </div>

            {project.description && (
              <div>
                <h2 className="text-xs font-medium text-slate-500 dark:text-slate-400 mb-1">
                  {t(lang, 'fieldDesc')}
                </h2>
                <p className="text-sm text-slate-700 dark:text-slate-300 whitespace-pre-wrap leading-relaxed">
                  {project.description}
                </p>
              </div>
            )}

            {project.requirements && (
              <div className="pt-3 border-t border-slate-200 dark:border-slate-800">
                <h2 className="text-xs font-medium text-slate-500 dark:text-slate-400 mb-1">
                  {t(lang, 'fieldReq')}
                </h2>
                <p className="text-sm text-slate-700 dark:text-slate-300 whitespace-pre-wrap leading-relaxed">
                  {project.requirements}
                </p>
              </div>
            )}
          </div>
        )}
      </section>

      {/* Tasks Section */}
      <section className="p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-4">
        <div>
          <h2 className="text-lg font-semibold text-slate-900 dark:text-white">
            {t(lang, 'tasksHeading')}
          </h2>
          <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
            {t(lang, 'tasksSub')}
          </p>
        </div>

        <form onSubmit={handleAddTask} className="flex flex-col sm:flex-row gap-2.5">
          <input
            type="text"
            value={newTaskTitle}
            onChange={(e) => {
              setNewTaskTitle(e.target.value);
              if (taskError) setTaskError(null);
            }}
            placeholder={t(lang, 'addTaskPlaceholder')}
            maxLength={120}
            className="flex-1 px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
          <button
            type="submit"
            className="inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Plus className="w-4 h-4" />
            <span>{t(lang, 'addTaskBtn')}</span>
          </button>
        </form>

        {taskError && (
          <p className="text-xs text-red-600 dark:text-red-400">
            {t(lang, taskError as TranslationKey)}
          </p>
        )}

        {project.tasks.length === 0 ? (
          <p className="text-sm text-slate-500 dark:text-slate-400 py-4">
            {t(lang, 'noTasksYet')}
          </p>
        ) : (
          <div className="divide-y divide-slate-200 dark:divide-slate-800 border-t border-slate-200 dark:border-slate-800">
            {project.tasks.map((task) => (
              <div
                key={task.id}
                className="py-3 flex items-center justify-between gap-3"
              >
                <div className="flex items-center gap-3 min-w-0">
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateTaskStatus(project.id, task.id, cycleStatus(task.status))
                    }
                    className="shrink-0 cursor-pointer text-slate-400 hover:text-blue-500"
                    title={getTaskStatusLabel(lang, task.status)}
                  >
                    {task.status === 'DONE' ? (
                      <CheckCircle2 className="w-5 h-5 text-emerald-500" />
                    ) : task.status === 'IN_PROGRESS' ? (
                      <Clock className="w-5 h-5 text-blue-500" />
                    ) : (
                      <Circle className="w-5 h-5" />
                    )}
                  </button>
                  <div className="min-w-0">
                    <div
                      className={`text-sm font-medium truncate ${
                        task.status === 'DONE'
                          ? 'line-through text-slate-400 dark:text-slate-500'
                          : 'text-slate-900 dark:text-slate-100'
                      }`}
                    >
                      {task.title}
                    </div>
                  </div>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  <select
                    value={task.status}
                    onChange={(e) =>
                      onUpdateTaskStatus(project.id, task.id, e.target.value as TaskStatus)
                    }
                    className="px-2.5 py-1 rounded-md border border-slate-300 dark:border-slate-700 bg-slate-50 dark:bg-[#0B111E] text-xs text-slate-700 dark:text-slate-300"
                  >
                    <option value="TODO">{getTaskStatusLabel(lang, 'TODO')}</option>
                    <option value="IN_PROGRESS">{getTaskStatusLabel(lang, 'IN_PROGRESS')}</option>
                    <option value="DONE">{getTaskStatusLabel(lang, 'DONE')}</option>
                  </select>
                  <button
                    type="button"
                    onClick={() => onDeleteTask(project.id, task.id)}
                    aria-label={t(lang, 'delete')}
                    className="p-1.5 rounded-md text-slate-400 hover:text-red-500 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}
