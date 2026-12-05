import React, { useEffect, useRef, useState } from 'react';
import {
  Check,
  Copy,
  Download,
  FileCode2,
  FolderArchive,
  Trash2,
  Upload,
} from 'lucide-react';
import {
  AppLanguage,
  GyamaSettings,
  LocalDeliverable,
  LocalNotification,
} from '../types/gyama';
import {
  EXPANSION_CONTRACTS,
  FREE_RESOURCES,
  PLANNED_AGENTS,
  t,
} from '../data/translations';
import { AndroidSourceFile, getAndroidProjectFiles } from '../utils/androidProjectBundle';

function formatTime(ts: number, lang: AppLanguage): string {
  return new Date(ts).toLocaleString(lang === 'mr' ? 'mr-IN' : 'en-US', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  });
}

// ============================================================================
// 7. AGENT MONITOR SCREEN (HONEST NOT CONNECTED STATUS)
// ============================================================================
export function AgentMonitorView({ lang }: { lang: AppLanguage }) {
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          {t(lang, 'navAgents')}
        </h1>
        <p className="mt-1 text-xs font-mono text-amber-600 dark:text-amber-400">
          0 Active · {t(lang, 'notConnected')}
        </p>
      </div>

      <div className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-1.5">
        <h2 className="text-sm font-semibold text-slate-900 dark:text-white">
          {t(lang, 'agentsBannerTitle')}
        </h2>
        <p className="text-sm text-slate-600 dark:text-slate-400">
          {t(lang, 'agentsBannerDesc')}
        </p>
      </div>

      <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
        {PLANNED_AGENTS.map((agent) => (
          <div
            key={agent.id}
            className="p-4 sm:px-5 flex flex-col sm:flex-row sm:items-center justify-between gap-2"
          >
            <div className="space-y-1">
              <div className="text-sm font-semibold text-slate-900 dark:text-white">
                {lang === 'mr' ? agent.nameMr : agent.nameEn}
              </div>
              <p className="text-sm text-slate-600 dark:text-slate-400">
                {lang === 'mr' ? agent.roleMr : agent.roleEn}
              </p>
            </div>
            <div className="text-xs font-mono shrink-0 text-slate-500 dark:text-slate-400">
              {agent.state === 'LOCAL_ONLY' ? t(lang, 'localOnly') : t(lang, 'notConnected')}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

// ============================================================================
// 8. FREE RESOURCES SCREEN
// ============================================================================
export function FreeResourcesView({ lang }: { lang: AppLanguage }) {
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          {t(lang, 'resourcesHeading')}
        </h1>
        <p className="mt-1 text-sm text-slate-600 dark:text-slate-400 max-w-2xl">
          {t(lang, 'resourcesDesc')}
        </p>
      </div>

      <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
        {FREE_RESOURCES.map((res) => (
          <div
            key={res.id}
            className="p-4 sm:px-5 flex flex-col md:flex-row md:items-center justify-between gap-3"
          >
            <div className="space-y-1">
              <div className="text-sm font-semibold text-slate-900 dark:text-white">
                {res.name}
              </div>
              <div className="text-xs text-slate-500 dark:text-slate-400">
                {lang === 'mr' ? res.categoryMr : res.categoryEn} ·{' '}
                {lang === 'mr' ? res.costMr : res.costEn}
              </div>
              <p className="text-sm text-slate-600 dark:text-slate-400">
                {lang === 'mr' ? res.notesMr : res.notesEn}
              </p>
            </div>
            <div
              className={`text-xs font-mono shrink-0 ${
                res.status === 'INCLUDED'
                  ? 'text-emerald-600 dark:text-emerald-400'
                  : 'text-slate-500 dark:text-slate-400'
              }`}
            >
              {res.status === 'INCLUDED'
                ? t(lang, 'includedInProject')
                : t(lang, 'notConnected')}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

// ============================================================================
// 9. QUOTA MONITOR SCREEN (HONEST ZERO-PROVIDER STATE)
// ============================================================================
export function QuotaMonitorView({ lang }: { lang: AppLanguage }) {
  return (
    <div className="max-w-3xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          {t(lang, 'navQuota')}
        </h1>
        <p className="mt-1 text-xs font-mono text-slate-500 dark:text-slate-400">
          {t(lang, 'notConnected')}
        </p>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
        <div className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800">
          <div className="text-xs text-slate-500 dark:text-slate-400">
            {t(lang, 'quotaProvidersLabel')}
          </div>
          <div className="mt-2 text-2xl font-bold font-mono tabular-nums text-slate-900 dark:text-white">
            0
          </div>
        </div>
        <div className="p-5 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800">
          <div className="text-xs text-slate-500 dark:text-slate-400">
            {t(lang, 'quotaBillingLabel')}
          </div>
          <div className="mt-2 text-2xl font-bold font-mono tabular-nums text-emerald-600 dark:text-emerald-400">
            {t(lang, 'quotaBillingValue')}
          </div>
        </div>
      </div>

      <div className="p-8 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-2">
        <h2 className="text-base font-semibold text-slate-900 dark:text-white">
          {t(lang, 'quotaEmptyTitle')}
        </h2>
        <p className="text-sm text-slate-600 dark:text-slate-400 leading-relaxed">
          {t(lang, 'quotaEmptyDesc')}
        </p>
      </div>
    </div>
  );
}

// ============================================================================
// 10. FILES, DELIVERABLES & NATIVE ANDROID APK EXPORT HUB
// ============================================================================
export function FilesDeliverablesView({
  lang,
  deliverables,
  onExportJsonBackup,
  onImportJsonBackup,
  onDeleteDeliverable,
  onDownloadAndroidZip,
}: {
  lang: AppLanguage;
  deliverables: LocalDeliverable[];
  onExportJsonBackup: () => void;
  onImportJsonBackup: (raw: string) => { ok: boolean; count: number };
  onDeleteDeliverable: (id: string) => void;
  onDownloadAndroidZip: () => void;
}) {
  const [activeTab, setActiveTab] = useState<'android' | 'exports'>('android');
  const [androidFiles, setAndroidFiles] = useState<AndroidSourceFile[]>([]);
  const [selectedPath, setSelectedPath] = useState<string>('');
  useEffect(() => {
    let mounted = true;
    void getAndroidProjectFiles().then((files) => {
      if (!mounted) return;
      setAndroidFiles(files);
      setSelectedPath((prev) =>
        prev || files.find((f) => f.path.endsWith('MainActivity.kt'))?.path || files[0]?.path || ''
      );
    });
    return () => {
      mounted = false;
    };
  }, []);
  const [copied, setCopied] = useState(false);
  const [importFeedback, setImportFeedback] = useState<{ ok: boolean; text: string } | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const selectedFile = androidFiles.find((f) => f.path === selectedPath) ?? androidFiles[0];

  const handleCopy = async () => {
    if (!selectedFile) return;
    try {
      await navigator.clipboard.writeText(selectedFile.content);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      // Ignore clipboard failures in restricted iframes
    }
  };

  const handleImportFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      const result = onImportJsonBackup(String(reader.result ?? ''));
      setImportFeedback({
        ok: result.ok,
        text: result.ok ? t(lang, 'backupRestoredMsg') : t(lang, 'backupInvalidMsg'),
      });
    };
    reader.readAsText(file);
    e.target.value = '';
  };

  const downloadStoredFile = (item: LocalDeliverable) => {
    const mime = item.format === 'JSON' ? 'application/json' : 'text/markdown';
    const blob = new Blob([item.content], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = item.fileName;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            {t(lang, 'navFiles')}
          </h1>
          <p className="mt-1 text-xs font-mono tabular-nums text-slate-500 dark:text-slate-400">
            {androidFiles.length} {t(lang, 'androidFilesCount')} · {deliverables.length} {t(lang, 'localOnly')}
          </p>
        </div>

        <div className="inline-flex items-center gap-1 p-1 rounded-lg bg-slate-200/70 dark:bg-[#111827] border border-slate-200 dark:border-slate-800 self-start">
          <button
            type="button"
            onClick={() => setActiveTab('android')}
            className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
              activeTab === 'android'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white shadow-xs'
                : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
            }`}
          >
            {t(lang, 'androidHubTab')}
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('exports')}
            className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
              activeTab === 'exports'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white shadow-xs'
                : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
            }`}
          >
            {t(lang, 'exportsTab')}
          </button>
        </div>
      </div>

      {activeTab === 'android' ? (
        <div className="space-y-6">
          {/* Download + Honest Build Status */}
          <div className="p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-5">
            <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
              <div className="space-y-1">
                <h2 className="text-lg font-semibold text-slate-900 dark:text-white">
                  {t(lang, 'androidBannerTitle')}
                </h2>
                <p className="text-sm text-slate-600 dark:text-slate-400">
                  {t(lang, 'androidBannerDesc')}
                </p>
              </div>
              <button
                type="button"
                onClick={onDownloadAndroidZip}
                className="inline-flex items-center gap-2 px-5 py-3 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer self-start"
              >
                <FolderArchive className="w-4 h-4" />
                <span>{t(lang, 'downloadAndroidZip')}</span>
              </button>
            </div>

            <div className="pt-4 border-t border-slate-200 dark:border-slate-800 space-y-1">
              <h3 className="text-xs font-semibold text-amber-600 dark:text-amber-400">
                {t(lang, 'androidBuildStatusTitle')}
              </h3>
              <p className="text-sm text-slate-600 dark:text-slate-400 leading-relaxed">
                {t(lang, 'androidBuildStatusBody')}
              </p>
            </div>
          </div>

          {/* 4-Step Non-Technical GitHub & Free APK Guide */}
          <div className="p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-4">
            <h2 className="text-base font-semibold text-slate-900 dark:text-white">
              {t(lang, 'githubStepsTitle')}
            </h2>
            <div className="grid sm:grid-cols-2 gap-4">
              {[
                { title: t(lang, 'step1Title'), desc: t(lang, 'step1Desc') },
                { title: t(lang, 'step2Title'), desc: t(lang, 'step2Desc') },
                { title: t(lang, 'step3Title'), desc: t(lang, 'step3Desc') },
                { title: t(lang, 'step4Title'), desc: t(lang, 'step4Desc') },
              ].map((step) => (
                <div
                  key={step.title}
                  className="p-4 rounded-lg bg-slate-50 dark:bg-[#0B111E] border border-slate-200 dark:border-slate-800 space-y-1.5"
                >
                  <div className="text-sm font-semibold text-slate-900 dark:text-white">
                    {step.title}
                  </div>
                  <p className="text-xs text-slate-600 dark:text-slate-400 leading-relaxed">
                    {step.desc}
                  </p>
                </div>
              ))}
            </div>
          </div>

          {/* Interactive Native Android Source Code Browser */}
          <div className="rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
            <div className="px-5 py-3.5 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3">
              <div className="flex items-center gap-2 min-w-0">
                <FileCode2 className="w-4 h-4 text-blue-500 shrink-0" />
                <span className="text-sm font-semibold text-slate-900 dark:text-white truncate">
                  {t(lang, 'sourceBrowserTitle')}
                </span>
                <span className="text-xs font-mono text-slate-500 dark:text-slate-400 tabular-nums shrink-0">
                  ({androidFiles.length})
                </span>
              </div>
              {selectedFile && (
                <button
                  type="button"
                  onClick={handleCopy}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
                >
                  {copied ? <Check className="w-3.5 h-3.5 text-emerald-500" /> : <Copy className="w-3.5 h-3.5" />}
                  <span>{copied ? t(lang, 'copiedText') : t(lang, 'copyFileContent')}</span>
                </button>
              )}
            </div>

            <div className="grid lg:grid-cols-12 min-h-[420px]">
              <div className="lg:col-span-4 border-b lg:border-b-0 lg:border-r border-slate-200 dark:border-slate-800 max-h-[300px] lg:max-h-[480px] overflow-y-auto divide-y divide-slate-100 dark:divide-slate-800/60">
                {androidFiles.map((file) => (
                  <button
                    key={file.path}
                    type="button"
                    onClick={() => setSelectedPath(file.path)}
                    className={`w-full text-left px-4 py-2.5 text-xs font-mono transition-colors cursor-pointer truncate ${
                      selectedFile?.path === file.path
                        ? 'bg-blue-50 dark:bg-blue-950/40 text-blue-700 dark:text-blue-300 font-semibold'
                        : 'text-slate-600 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800/50'
                    }`}
                    title={file.path}
                  >
                    {file.path}
                  </button>
                ))}
              </div>
              <div className="lg:col-span-8 bg-slate-50 dark:bg-[#0B111E] max-h-[480px] overflow-auto p-4">
                {selectedFile && (
                  <>
                    <div className="text-xs font-mono text-slate-500 dark:text-slate-400 mb-3 pb-2 border-b border-slate-200 dark:border-slate-800">
                      android/{selectedFile.path}
                    </div>
                    <pre className="text-xs font-mono text-slate-800 dark:text-slate-200 leading-relaxed whitespace-pre">
                      {selectedFile.content}
                    </pre>
                  </>
                )}
              </div>
            </div>
          </div>
        </div>
      ) : (
        <div className="space-y-5">
          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={onExportJsonBackup}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Download className="w-4 h-4" />
              <span>{t(lang, 'exportBackupBtn')}</span>
            </button>

            <input
              ref={fileInputRef}
              type="file"
              accept="application/json,.json"
              onChange={handleImportFile}
              className="hidden"
            />
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111827] hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-800 dark:text-slate-200 text-sm font-medium whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Upload className="w-4 h-4" />
              <span>{t(lang, 'importBackupBtn')}</span>
            </button>
          </div>

          {importFeedback && (
            <div
              className={`p-3 rounded-lg text-sm border ${
                importFeedback.ok
                  ? 'bg-emerald-50 dark:bg-emerald-950/40 border-emerald-200 dark:border-emerald-900 text-emerald-700 dark:text-emerald-300'
                  : 'bg-red-50 dark:bg-red-950/40 border-red-200 dark:border-red-900 text-red-700 dark:text-red-300'
              }`}
            >
              {importFeedback.text}
            </div>
          )}

          {deliverables.length === 0 ? (
            <div className="p-10 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 text-center space-y-1.5">
              <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                {t(lang, 'noExportsTitle')}
              </h3>
              <p className="text-sm text-slate-600 dark:text-slate-400 max-w-md mx-auto">
                {t(lang, 'noExportsDesc')}
              </p>
            </div>
          ) : (
            <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
              {deliverables.map((file) => (
                <div
                  key={file.id}
                  className="p-4 sm:px-5 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                >
                  <div className="min-w-0">
                    <div className="text-sm font-semibold font-mono text-slate-900 dark:text-white truncate">
                      {file.fileName}
                    </div>
                    <div className="mt-0.5 text-xs font-mono tabular-nums text-slate-500 dark:text-slate-400">
                      {file.format} · {file.sizeBytes} B · {formatTime(file.createdAt, lang)}
                    </div>
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <button
                      type="button"
                      onClick={() => downloadStoredFile(file)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
                    >
                      <Download className="w-3.5 h-3.5" />
                      <span>{t(lang, 'downloadAgain')}</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => onDeleteDeliverable(file.id)}
                      aria-label={t(lang, 'delete')}
                      className="p-2 rounded-lg text-slate-400 hover:text-red-500 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}

// ============================================================================
// 11. NOTIFICATIONS SCREEN
// ============================================================================
export function NotificationsView({
  lang,
  notifications,
  onMarkAllRead,
  onClearAll,
}: {
  lang: AppLanguage;
  notifications: LocalNotification[];
  onMarkAllRead: () => void;
  onClearAll: () => void;
}) {
  return (
    <div className="max-w-3xl space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            {t(lang, 'navNotifications')}
          </h1>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            {t(lang, 'notificationsSub')}
          </p>
        </div>
        {notifications.length > 0 && (
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onMarkAllRead}
              className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
            >
              {t(lang, 'markAllRead')}
            </button>
            <button
              type="button"
              onClick={onClearAll}
              className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-red-600 dark:text-red-400 hover:bg-red-50 dark:hover:bg-red-950/40 whitespace-nowrap shrink-0 cursor-pointer"
            >
              {t(lang, 'clearAll')}
            </button>
          </div>
        )}
      </div>

      {notifications.length === 0 ? (
        <div className="p-10 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 text-center">
          <p className="text-sm text-slate-500 dark:text-slate-400">{t(lang, 'noNotifications')}</p>
        </div>
      ) : (
        <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
          {notifications.map((item) => (
            <div key={item.id} className="p-4 sm:px-5 space-y-1">
              <div className="flex items-center justify-between gap-3">
                <div className="text-sm font-semibold text-slate-900 dark:text-white">
                  {lang === 'mr' ? item.titleMr : item.titleEn}
                </div>
                <span className="text-xs font-mono tabular-nums text-slate-500 dark:text-slate-400 shrink-0">
                  {formatTime(item.createdAt, lang)}
                </span>
              </div>
              <p className="text-sm text-slate-600 dark:text-slate-400">
                {lang === 'mr' ? item.messageMr : item.messageEn}
              </p>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

// ============================================================================
// 12. SETTINGS SCREEN
// ============================================================================
export function SettingsView({
  lang,
  settings,
  onSetLanguage,
  onSetDarkTheme,
  onExportBackup,
  onRequestReset,
}: {
  lang: AppLanguage;
  settings: GyamaSettings;
  onSetLanguage: (lang: AppLanguage) => void;
  onSetDarkTheme: (dark: boolean) => void;
  onExportBackup: () => void;
  onRequestReset: () => void;
}) {
  return (
    <div className="max-w-3xl space-y-6">
      <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
        {t(lang, 'navSettings')}
      </h1>

      <div className="divide-y divide-slate-200 dark:divide-slate-800 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 overflow-hidden">
        {/* Language */}
        <div className="p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <div className="text-sm font-semibold text-slate-900 dark:text-white">
              {t(lang, 'settingsLanguage')}
            </div>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              {t(lang, 'settingsLanguageDesc')}
            </p>
          </div>
          <div className="inline-flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#0B111E] border border-slate-200 dark:border-slate-800 self-start">
            <button
              type="button"
              onClick={() => onSetLanguage('mr')}
              className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                settings.language === 'mr'
                  ? 'bg-blue-600 text-white'
                  : 'text-slate-600 dark:text-slate-400'
              }`}
            >
              मराठी (Marathi)
            </button>
            <button
              type="button"
              onClick={() => onSetLanguage('en')}
              className={`px-3.5 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                settings.language === 'en'
                  ? 'bg-blue-600 text-white'
                  : 'text-slate-600 dark:text-slate-400'
              }`}
            >
              English
            </button>
          </div>
        </div>

        {/* Theme */}
        <div className="p-5 flex items-center justify-between gap-4">
          <div>
            <div className="text-sm font-semibold text-slate-900 dark:text-white">
              {t(lang, 'settingsTheme')}
            </div>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              {t(lang, 'settingsThemeDesc')}
            </p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={settings.darkTheme}
            onClick={() => onSetDarkTheme(!settings.darkTheme)}
            className={`relative inline-flex h-6 w-11 items-center rounded-full transition-colors cursor-pointer shrink-0 ${
              settings.darkTheme ? 'bg-blue-600' : 'bg-slate-300 dark:bg-slate-700'
            }`}
          >
            <span
              className={`inline-block h-4 w-4 transform rounded-full bg-white transition-transform ${
                settings.darkTheme ? 'translate-x-6' : 'translate-x-1'
              }`}
            />
          </button>
        </div>

        {/* Privacy */}
        <div className="p-5 space-y-1.5">
          <div className="text-sm font-semibold text-slate-900 dark:text-white">
            {t(lang, 'settingsPrivacy')}
          </div>
          <p className="text-sm text-slate-600 dark:text-slate-400 leading-relaxed">
            {t(lang, 'settingsPrivacyDesc')}
          </p>
        </div>

        {/* Backup & Reset */}
        <div className="p-5 space-y-3">
          <div className="text-sm font-semibold text-slate-900 dark:text-white">
            {t(lang, 'settingsBackup')}
          </div>
          <div className="flex flex-wrap items-center gap-2.5">
            <button
              type="button"
              onClick={onExportBackup}
              className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-800 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
            >
              {t(lang, 'exportBackupBtn')}
            </button>
            <button
              type="button"
              onClick={onRequestReset}
              className="px-4 py-2 rounded-lg border border-red-300 dark:border-red-900/60 text-xs font-medium text-red-600 dark:text-red-400 hover:bg-red-50 dark:hover:bg-red-950/40 whitespace-nowrap shrink-0 cursor-pointer"
            >
              {t(lang, 'settingsResetBtn')}
            </button>
          </div>
        </div>

        {/* About & Expansion Interfaces */}
        <div className="p-5 space-y-3">
          <div className="text-sm font-semibold text-slate-900 dark:text-white">
            {t(lang, 'settingsAbout')}
          </div>
          <div className="text-xs font-mono text-slate-600 dark:text-slate-400 space-y-1">
            <div>GYAMA · Version 1.0.0</div>
            <div>{t(lang, 'founderLabel')}</div>
            <div>Native Android: Kotlin 2.0 · Jetpack Compose · Material 3 · Room · DataStore · WorkManager</div>
          </div>

          <div className="pt-3 border-t border-slate-200 dark:border-slate-800">
            <div className="text-xs font-medium text-slate-500 dark:text-slate-400 mb-2">
              {t(lang, 'expansionTitle')}
            </div>
            <div className="grid sm:grid-cols-2 gap-1.5 text-xs font-mono text-slate-600 dark:text-slate-400">
              {EXPANSION_CONTRACTS.map((contract) => (
                <div key={contract} className="truncate">
                  {contract}
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
