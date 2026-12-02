import JSZip from 'jszip';

// Loads all real Native Android project files directly from /android/ at build time
const rawAndroidModules = import.meta.glob<string>('/android/**/*', {
  query: '?raw',
  import: 'default',
  eager: true,
});

// Dotfiles such as .gitignore and .github/workflows/build-apk.yml are also loaded explicitly
const rawDotModules = import.meta.glob<string>(
  ['/android/.gitignore', '/android/.github/workflows/*.yml'],
  {
    query: '?raw',
    import: 'default',
    eager: true,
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
  if (path.endsWith('.kts') || path.endsWith('.properties') || path.endsWith('.pro')) return 'gradle';
  if (path.endsWith('.xml')) return 'resources';
  return 'ci_docs';
}

export function getAndroidProjectFiles(): AndroidSourceFile[] {
  const merged: Record<string, string> = {
    ...rawAndroidModules,
    ...rawDotModules,
  };

  return Object.entries(merged)
    .map(([fullPath, content]) => {
      const relative = fullPath.replace(/^\/android\//, '');
      return {
        path: relative,
        content: typeof content === 'string' ? content : '',
        category: classifyPath(relative),
      };
    })
    .sort((a, b) => a.path.localeCompare(b.path));
}

export async function downloadAndroidProjectZip(): Promise<{ fileName: string; fileCount: number }> {
  const files = getAndroidProjectFiles();
  const zip = new JSZip();
  const rootFolder = zip.folder('GYAMA-APP');

  files.forEach((file) => {
    rootFolder?.file(file.path, file.content);
  });

  const blob = await zip.generateAsync({ type: 'blob' });
  const fileName = 'GYAMA-APP-Android-v1.0.zip';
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
