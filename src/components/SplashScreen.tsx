import { ArrowRight, Download } from 'lucide-react';
import { AppLanguage } from '../types/gyama';
import { t } from '../data/translations';

interface SplashScreenProps {
  lang: AppLanguage;
  onEnter: () => void;
  onDownloadAndroid: () => void;
  onToggleLanguage: (lang: AppLanguage) => void;
}

export function SplashScreen({
  lang,
  onEnter,
  onDownloadAndroid,
  onToggleLanguage,
}: SplashScreenProps) {
  return (
    <div className="min-h-screen flex flex-col justify-between bg-slate-50 dark:bg-[#0B111E] text-slate-900 dark:text-slate-100 px-6 py-8">
      <div className="max-w-3xl w-full mx-auto flex items-center justify-between">
        <span className="text-sm font-medium text-slate-500 dark:text-slate-400">
          {t(lang, 'founderLabel')}
        </span>
        <div className="inline-flex items-center p-1 rounded-lg bg-slate-200/70 dark:bg-slate-800/80">
          <button
            type="button"
            onClick={() => onToggleLanguage('mr')}
            className={`px-3 py-1 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 ${
              lang === 'mr'
                ? 'bg-white dark:bg-slate-700 text-slate-900 dark:text-white shadow-xs'
                : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
            }`}
          >
            मराठी
          </button>
          <button
            type="button"
            onClick={() => onToggleLanguage('en')}
            className={`px-3 py-1 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 ${
              lang === 'en'
                ? 'bg-white dark:bg-slate-700 text-slate-900 dark:text-white shadow-xs'
                : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
            }`}
          >
            English
          </button>
        </div>
      </div>

      <main className="max-w-2xl w-full mx-auto py-16 text-center flex flex-col items-center">
        <div
          className="w-16 h-16 rounded-2xl bg-blue-600 flex items-center justify-center mb-6"
          aria-hidden="true"
        >
          <svg width="34" height="34" viewBox="0 0 108 108" fill="none">
            <path d="M54 14L88 34V74L54 94L20 74V34L54 14Z" stroke="white" strokeWidth="8" />
            <path d="M54 34L72 44V64L54 74L36 64V44L54 34Z" fill="white" />
          </svg>
        </div>

        <h1 className="text-4xl sm:text-5xl font-bold tracking-tight text-slate-900 dark:text-white [text-wrap:balance]">
          {t(lang, 'appName')}
        </h1>

        <p className="mt-3 text-lg text-slate-600 dark:text-slate-300 max-w-xl [text-wrap:balance]">
          {t(lang, 'tagline')}
        </p>

        <p className="mt-4 text-xs font-mono text-slate-500 dark:text-slate-400">
          {t(lang, 'versionMeta')}
        </p>

        <div className="mt-10 flex flex-wrap items-center justify-center gap-3">
          <button
            type="button"
            onClick={onEnter}
            className="inline-flex items-center gap-2 px-6 py-3 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <span>{t(lang, 'enterControlCenter')}</span>
            <ArrowRight className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onDownloadAndroid}
            className="inline-flex items-center gap-2 px-5 py-3 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111827] hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-800 dark:text-slate-200 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Download className="w-4 h-4" />
            <span>{t(lang, 'downloadAndroidZip')}</span>
          </button>
        </div>
      </main>

      <footer className="max-w-3xl w-full mx-auto text-center text-xs text-slate-500 dark:text-slate-500">
        Kotlin · Jetpack Compose · Material 3 · Room · Navigation Compose · Zero Billing
      </footer>
    </div>
  );
}
