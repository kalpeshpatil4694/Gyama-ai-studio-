import React, { Suspense, lazy, useState } from 'react';
import {
  Bell,
  Bot,
  Cpu,
  FolderArchive,
  FolderKanban,
  Gauge,
  KeyRound,
  LayoutDashboard,
  Menu,
  PlusCircle,
  Settings,
  ShieldCheck,
  X,
} from 'lucide-react';
import { GyamaProject, ScreenId } from './types/gyama';
import { t, TranslationKey } from './data/translations';
import { useGyamaStore } from './store/useGyamaStore';
import { SplashScreen } from './components/SplashScreen';

const FounderDashboardView = lazy(() => import('./components/CoreViews').then((m) => ({ default: m.FounderDashboardView })));
const ProjectsListView = lazy(() => import('./components/CoreViews').then((m) => ({ default: m.ProjectsListView })));
const NewProjectView = lazy(() => import('./components/CoreViews').then((m) => ({ default: m.NewProjectView })));
const ProjectDetailsView = lazy(() => import('./components/CoreViews').then((m) => ({ default: m.ProjectDetailsView })));
const AiAssistantView = lazy(() => import('./components/CoreViews').then((m) => ({ default: m.AiAssistantView })));
const AgentMonitorView = lazy(() => import('./components/SystemViews').then((m) => ({ default: m.AgentMonitorView })));
const FreeResourcesView = lazy(() => import('./components/SystemViews').then((m) => ({ default: m.FreeResourcesView })));
const QuotaMonitorView = lazy(() => import('./components/SystemViews').then((m) => ({ default: m.QuotaMonitorView })));
const FilesDeliverablesView = lazy(() => import('./components/SystemViews').then((m) => ({ default: m.FilesDeliverablesView })));
const NotificationsView = lazy(() => import('./components/SystemViews').then((m) => ({ default: m.NotificationsView })));
const SettingsView = lazy(() => import('./components/SystemViews').then((m) => ({ default: m.SettingsView })));
const AiProvidersView = lazy(() => import('./components/AiProvidersView').then((m) => ({ default: m.AiProvidersView })));

interface NavEntry {
  id: ScreenId;
  labelKey: TranslationKey;
  icon: React.ComponentType<{ className?: string }>;
}

const SIDEBAR_ITEMS: NavEntry[] = [
  { id: 'dashboard', labelKey: 'navDashboard', icon: LayoutDashboard },
  { id: 'projects', labelKey: 'navProjects', icon: FolderKanban },
  { id: 'new_project', labelKey: 'navNewProject', icon: PlusCircle },
  { id: 'assistant', labelKey: 'navAssistant', icon: Bot },
  { id: 'ai_providers', labelKey: 'navAiProviders', icon: KeyRound },
  { id: 'agents', labelKey: 'navAgents', icon: Cpu },
  { id: 'resources', labelKey: 'navResources', icon: ShieldCheck },
  { id: 'quota', labelKey: 'navQuota', icon: Gauge },
  { id: 'files', labelKey: 'navFiles', icon: FolderArchive },
  { id: 'notifications', labelKey: 'navNotifications', icon: Bell },
  { id: 'settings', labelKey: 'navSettings', icon: Settings },
];

export default function App() {
  const store = useGyamaStore();
  const lang = store.settings.language;

  const [screen, setScreen] = useState<ScreenId>('splash');
  const [selectedProjectId, setSelectedProjectId] = useState<string | null>(null);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [projectToDelete, setProjectToDelete] = useState<GyamaProject | null>(null);
  const [confirmResetOpen, setConfirmResetOpen] = useState(false);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const showToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 3200);
  };

  const handleDownloadAndroidZip = async () => {
    const { downloadAndroidProjectZip } = await import('./utils/androidProjectBundle');
    const result = await downloadAndroidProjectZip();
    showToast(
      lang === 'mr'
        ? `${result.fileName} (${result.fileCount} फाईल्स) डाउनलोड सुरू झाले.`
        : `Downloading ${result.fileName} (${result.fileCount} Android files).`
    );
  };

  const navigate = (next: ScreenId) => {
    setScreen(next);
    setMobileMenuOpen(false);
  };

  const openProject = (id: string) => {
    setSelectedProjectId(id);
    setScreen('project_details');
    setMobileMenuOpen(false);
  };

  const unreadCount = store.notifications.filter((n) => !n.isRead).length;
  const activeProject = store.projects.find((p) => p.id === selectedProjectId);

  if (screen === 'splash') {
    return (
      <SplashScreen
        lang={lang}
        onEnter={() => setScreen('dashboard')}
        onDownloadAndroid={handleDownloadAndroidZip}
        onToggleLanguage={store.setLanguage}
      />
    );
  }

  const currentBreadcrumb =
    screen === 'project_details'
      ? `${t(lang, 'navProjects')} / ${activeProject?.name ?? t(lang, 'navProjectDetails')}`
      : t(
          lang,
          (SIDEBAR_ITEMS.find((item) => item.id === screen)?.labelKey ??
            'navDashboard') as TranslationKey
        );

  return (
    <div className="min-h-screen flex bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-slate-100">
      {/* Desktop Sidebar (260px) */}
      <aside className="hidden lg:flex lg:flex-col w-64 shrink-0 border-r border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111827]">
        <div className="h-16 px-5 flex items-center justify-between border-b border-slate-200 dark:border-slate-800">
          <button
            type="button"
            onClick={() => navigate('splash')}
            className="text-lg font-bold tracking-tight text-slate-900 dark:text-white whitespace-nowrap shrink-0 cursor-pointer"
          >
            GYAMA
          </button>
          <span className="text-xs font-mono text-slate-500 dark:text-slate-400">v1.0</span>
        </div>

        <nav className="flex-1 p-3 space-y-1 overflow-y-auto" aria-label="Main navigation">
          {SIDEBAR_ITEMS.map((item) => {
            const Icon = item.icon;
            const isActive =
              screen === item.id || (screen === 'project_details' && item.id === 'projects');
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => navigate(item.id)}
                className={`w-full flex items-center justify-between gap-2.5 px-3 py-2.5 rounded-lg text-sm font-medium transition-colors cursor-pointer ${
                  isActive
                    ? 'bg-blue-600/10 dark:bg-blue-500/15 text-blue-700 dark:text-blue-400'
                    : 'text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800/70 hover:text-slate-900 dark:hover:text-white'
                }`}
              >
                <span className="flex items-center gap-2.5 min-w-0">
                  <Icon className="w-4 h-4 shrink-0" />
                  <span className="truncate">{t(lang, item.labelKey)}</span>
                </span>
                {item.id === 'notifications' && unreadCount > 0 && (
                  <span className="text-xs font-mono tabular-nums text-blue-600 dark:text-blue-400 shrink-0">
                    {unreadCount}
                  </span>
                )}
              </button>
            );
          })}
        </nav>

        <div className="p-4 border-t border-slate-200 dark:border-slate-800 space-y-1">
          <div className="text-xs font-semibold text-slate-800 dark:text-slate-200 truncate">
            KALPESH PATIL
          </div>
          <div className="text-xs font-mono text-slate-500 dark:text-slate-400">
            {t(lang, 'localOnly')}
          </div>
        </div>
      </aside>

      {/* Mobile Drawer Overlay */}
      {mobileMenuOpen && (
        <div className="fixed inset-0 z-50 lg:hidden flex">
          <div
            className="fixed inset-0 bg-black/60"
            onClick={() => setMobileMenuOpen(false)}
          />
          <aside className="relative w-72 max-w-[85vw] bg-white dark:bg-[#111827] border-r border-slate-200 dark:border-slate-800 flex flex-col z-10">
            <div className="h-16 px-5 flex items-center justify-between border-b border-slate-200 dark:border-slate-800">
              <span className="text-lg font-bold text-slate-900 dark:text-white">GYAMA</span>
              <button
                type="button"
                onClick={() => setMobileMenuOpen(false)}
                className="p-2 rounded-lg text-slate-500 hover:bg-slate-100 dark:hover:bg-slate-800"
              >
                <X className="w-5 h-5" />
              </button>
            </div>
            <nav className="flex-1 p-3 space-y-1 overflow-y-auto">
              {SIDEBAR_ITEMS.map((item) => {
                const Icon = item.icon;
                const isActive =
                  screen === item.id || (screen === 'project_details' && item.id === 'projects');
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => navigate(item.id)}
                    className={`w-full flex items-center justify-between gap-2.5 px-3 py-2.5 rounded-lg text-sm font-medium ${
                      isActive
                        ? 'bg-blue-600/10 dark:bg-blue-500/15 text-blue-700 dark:text-blue-400'
                        : 'text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800'
                    }`}
                  >
                    <span className="flex items-center gap-2.5 min-w-0">
                      <Icon className="w-4 h-4 shrink-0" />
                      <span className="truncate">{t(lang, item.labelKey)}</span>
                    </span>
                    {item.id === 'notifications' && unreadCount > 0 && (
                      <span className="text-xs font-mono tabular-nums text-blue-600 dark:text-blue-400">
                        {unreadCount}
                      </span>
                    )}
                  </button>
                );
              })}
            </nav>
            <div className="p-4 border-t border-slate-200 dark:border-slate-800 text-xs text-slate-500 dark:text-slate-400">
              {t(lang, 'founderLabel')} · {t(lang, 'localOnly')}
            </div>
          </aside>
        </div>
      )}

      {/* Main Content Area */}
      <div className="flex-1 flex flex-col min-w-0">
        {/* Contextual Top Bar (Single Row) */}
        <header className="h-16 px-4 sm:px-6 lg:px-8 border-b border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111827] flex items-center justify-between gap-4 sticky top-0 z-20">
          <div className="flex items-center gap-3 min-w-0">
            <button
              type="button"
              onClick={() => setMobileMenuOpen(true)}
              aria-label="Open menu"
              className="lg:hidden p-2 -ml-2 rounded-lg text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800"
            >
              <Menu className="w-5 h-5" />
            </button>
            <div className="text-sm font-medium text-slate-700 dark:text-slate-300 truncate">
              {currentBreadcrumb}
            </div>
          </div>

          <div className="flex items-center gap-2.5 shrink-0">
            <button
              type="button"
              onClick={() => store.setLanguage(lang === 'mr' ? 'en' : 'mr')}
              className="px-3 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap shrink-0 cursor-pointer"
            >
              {lang === 'mr' ? 'English' : 'मराठी'}
            </button>
            <button
              type="button"
              onClick={() => navigate('new_project')}
              className="px-3.5 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              {t(lang, 'navNewProject')}
            </button>
          </div>
        </header>

        {/* Viewport */}
        <main className="flex-1 px-4 sm:px-6 lg:px-8 py-6 lg:py-8 max-w-6xl w-full mx-auto">
          <Suspense
            fallback={
              <div className="py-12 text-center text-sm text-slate-500 dark:text-slate-400">
                Loading...
              </div>
            }
          >
          {screen === 'dashboard' && (
            <FounderDashboardView
              lang={lang}
              projects={store.projects}
              onNavigate={navigate}
              onOpenProject={openProject}
              onDownloadAndroidZip={handleDownloadAndroidZip}
            />
          )}

          {screen === 'new_project' && (
            <NewProjectView
              lang={lang}
              onCreate={(data) => {
                const created = store.createProject(data);
                openProject(created.id);
              }}
              onCancel={() => navigate('dashboard')}
            />
          )}

          {screen === 'assistant' && (
            <AiAssistantView
              lang={lang}
              notes={store.assistantNotes}
              onAddNote={store.addAssistantNote}
              onDeleteNote={store.deleteAssistantNote}
            />
          )}

          {screen === 'projects' && (
            <ProjectsListView
              lang={lang}
              projects={store.projects}
              onNewProject={() => navigate('new_project')}
              onOpenProject={openProject}
              onRequestDelete={setProjectToDelete}
            />
          )}

          {screen === 'project_details' && (
            <ProjectDetailsView
              lang={lang}
              project={activeProject}
              onBack={() => navigate('projects')}
              onUpdateProject={store.updateProject}
              onRequestDelete={setProjectToDelete}
              onAddTask={store.addTask}
              onUpdateTaskStatus={store.updateTaskStatus}
              onDeleteTask={store.deleteTask}
              onExportMarkdown={store.exportProjectMarkdown}
            />
          )}

          {screen === 'ai_providers' && (
            <AiProvidersView
              lang={lang}
              providers={store.aiProviders}
              models={store.aiModels}
              entitlements={store.aiEntitlements}
              onOnboardKey={store.onboardWebApiKey}
              onRemoveKey={store.removeWebApiKey}
              onTestConnection={store.testWebProviderConnection}
              onRefreshModels={store.refreshWebProviderModels}
              onVerifyModel={store.verifySingleWebModelInference}
              onAddEntitlement={store.addWebEntitlement}
              onDeleteEntitlement={store.deleteWebEntitlement}
              onTogglePaidPolicy={store.toggleWebPaidPolicy}
              onDisableAllPaid={store.disableAllWebPaidUsage}
              onToggleModelEnabled={store.toggleWebModelEnabled}
              onUpdateModelPricing={store.updateWebModelPricing}
            />
          )}

          {screen === 'agents' && <AgentMonitorView lang={lang} />}

          {screen === 'resources' && <FreeResourcesView lang={lang} />}

          {screen === 'quota' && <QuotaMonitorView lang={lang} />}

          {screen === 'files' && (
            <FilesDeliverablesView
              lang={lang}
              deliverables={store.deliverables}
              onExportJsonBackup={store.exportFullBackupJson}
              onImportJsonBackup={store.importBackupJson}
              onDeleteDeliverable={store.deleteDeliverable}
              onDownloadAndroidZip={handleDownloadAndroidZip}
            />
          )}

          {screen === 'notifications' && (
            <NotificationsView
              lang={lang}
              notifications={store.notifications}
              onMarkAllRead={store.markAllNotificationsRead}
              onClearAll={store.clearAllNotifications}
            />
          )}

          {screen === 'settings' && (
            <SettingsView
              lang={lang}
              settings={store.settings}
              onSetLanguage={store.setLanguage}
              onSetDarkTheme={store.setDarkTheme}
              onExportBackup={store.exportFullBackupJson}
              onRequestReset={() => setConfirmResetOpen(true)}
            />
          )}
          </Suspense>
        </main>
      </div>

      {/* Delete Project Confirmation Modal */}
      {projectToDelete && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60">
          <div className="w-full max-w-md p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-4">
            <h2 className="text-base font-semibold text-slate-900 dark:text-white">
              {t(lang, 'confirmDeleteTitle')}
            </h2>
            <p className="text-sm text-slate-600 dark:text-slate-400">
              {t(lang, 'confirmDeleteBody')} ({projectToDelete.name})
            </p>
            <div className="flex items-center justify-end gap-2.5 pt-2">
              <button
                type="button"
                onClick={() => setProjectToDelete(null)}
                className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-sm text-slate-700 dark:text-slate-300 cursor-pointer"
              >
                {t(lang, 'cancel')}
              </button>
              <button
                type="button"
                onClick={() => {
                  const idToRemove = projectToDelete.id;
                  store.deleteProject(idToRemove);
                  setProjectToDelete(null);
                  if (selectedProjectId === idToRemove) {
                    setSelectedProjectId(null);
                    setScreen('projects');
                  }
                }}
                className="px-4 py-2 rounded-lg bg-red-600 hover:bg-red-700 text-white text-sm font-medium cursor-pointer"
              >
                {t(lang, 'delete')}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Reset Local Data Confirmation Modal */}
      {confirmResetOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60">
          <div className="w-full max-w-md p-6 rounded-xl bg-white dark:bg-[#111827] border border-slate-200 dark:border-slate-800 space-y-4">
            <h2 className="text-base font-semibold text-slate-900 dark:text-white">
              {t(lang, 'confirmResetTitle')}
            </h2>
            <p className="text-sm text-slate-600 dark:text-slate-400">
              {t(lang, 'confirmResetBody')}
            </p>
            <div className="flex items-center justify-end gap-2.5 pt-2">
              <button
                type="button"
                onClick={() => setConfirmResetOpen(false)}
                className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-sm text-slate-700 dark:text-slate-300 cursor-pointer"
              >
                {t(lang, 'cancel')}
              </button>
              <button
                type="button"
                onClick={() => {
                  store.resetAllLocalData();
                  setConfirmResetOpen(false);
                  setSelectedProjectId(null);
                  setScreen('dashboard');
                }}
                className="px-4 py-2 rounded-lg bg-red-600 hover:bg-red-700 text-white text-sm font-medium cursor-pointer"
              >
                {t(lang, 'settingsResetBtn')}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Brief Action Feedback Toast */}
      {toastMessage && (
        <div className="fixed bottom-5 right-5 z-50 px-4 py-3 rounded-lg bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-900 text-xs font-medium shadow-lg">
          {toastMessage}
        </div>
      )}
    </div>
  );
}
