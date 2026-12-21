export type ThemeMode = 'light' | 'dark';

const STORAGE_KEY = 'clipbridge_theme';

export function getInitialTheme(): ThemeMode {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY);
    if (saved === 'dark' || saved === 'light') {
      return saved;
    }
  } catch {
    // Storage restricted
  }
  return 'light';
}

export function applyTheme(theme: ThemeMode): void {
  if (theme === 'dark') {
    document.documentElement.dataset.theme = 'dark';
  } else {
    delete document.documentElement.dataset.theme;
  }

  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) {
    meta.setAttribute('content', theme === 'dark' ? '#111215' : '#F5F4EF');
  }

  try {
    window.localStorage.setItem(STORAGE_KEY, theme);
  } catch {
    // Storage restricted
  }
}

export function toggleTheme(current: ThemeMode): ThemeMode {
  const next: ThemeMode = current === 'light' ? 'dark' : 'light';
  applyTheme(next);
  return next;
}
