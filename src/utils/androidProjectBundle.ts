// Lazy-loads all real Native Android text source files directly from /android/ on demand
// Excludes binary archives (*.jar, *.apk), Gradle caches, and build outputs.
const rawAndroidModules = import.meta.glob<string>(
  [
    '/android/**/*',
    '!/android/**/*.jar',
    '!/android/**/*.apk',
    '!/android/**/build/**',
    '!/android/.gradle/**',
    '!/android/**/.gradle/**',
  ],
  {
    query: '?raw',
    import: 'default',
  }
);

// Lazy-load dotfiles and the canonical root GitHub Actions Android CI workflow
const rawDotModules = import.meta.glob<string>(
  ['/android/.gitignore', '/.github/workflows/build-android-apk.yml'],
  {
    query: '?raw',
    import: 'default',
  }
);

export interface AndroidSourceFile {
  path: string;
  content: string;
  category: 'kotlin' | 'gradle' | 'resources' | 'ci_docs' | 'tests';
}

function classifyPath(path: string): AndroidSourceFile['category'] {
  if (path.includes('/src/test/')) return 'tests';
  if (path.endsWith('.kt')) return 'kotlin';
  if (path.endsWith('.kts') || path.endsWith('.properties') || path.endsWith('.pro') || path === 'gradlew' || path === 'gradlew.bat') return 'gradle';
  if (path.endsWith('.xml')) return 'resources';
  return 'ci_docs';
}

export async function getAndroidProjectFiles(): Promise<AndroidSourceFile[]> {
  const mergedLoaders: Record<string, () => Promise<string>> = {
    ...rawAndroidModules,
    ...rawDotModules,
  };

  const resolvedEntries = await Promise.all(
    Object.entries(mergedLoaders).map(async ([fullPath, loader]) => {
      const content = await loader();
      const relative = fullPath.startsWith('/android/')
        ? fullPath.replace(/^\/android\//, '')
        : fullPath.replace(/^\//, '');
      return {
        path: relative,
        content: typeof content === 'string' ? content : '',
        category: classifyPath(relative),
      };
    })
  );

  return resolvedEntries.sort((a, b) => a.path.localeCompare(b.path));
}

export async function downloadAndroidProjectZip(): Promise<{ fileName: string; fileCount: number }> {
  const [{ default: JSZip }, files] = await Promise.all([
    import('jszip'),
    getAndroidProjectFiles(),
  ]);
  const zip = new JSZip();
  const rootFolder = zip.folder('Gyama-ai-studio-android');

  files.forEach((file) => {
    rootFolder?.file(file.path, file.content);
  });

  const blob = await zip.generateAsync({ type: 'blob' });
  const fileName = 'GYAMA-Android-v2.1.0.zip';
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileName;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  URL.revokeObjectURL(url);

  return { fileName, fileCount: files.length };
}
