import { computed, ref } from 'vue';

export type ThemeMode = 'light' | 'dark';

const STORAGE_KEY = 'plysense-theme';

function readInitialTheme(): ThemeMode {
  if (typeof window === 'undefined') return 'light';
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
    return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  } catch {
    return 'light';
  }
}

const theme = ref<ThemeMode>(readInitialTheme());

function applyTheme(next: ThemeMode, instant = false) {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  if (instant) root.classList.add('theme-switching');
  root.setAttribute('data-theme', next);
  root.classList.toggle('dark', next === 'dark');
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) {
    meta.setAttribute('content', next === 'dark' ? '#191919' : '#F7F7F7');
  }
  if (instant) {
    void window.getComputedStyle(root).color;
    window.requestAnimationFrame(() => root.classList.remove('theme-switching'));
  }
}

applyTheme(theme.value);

export function useTheme() {
  const isDark = computed(() => theme.value === 'dark');

  function setTheme(next: ThemeMode) {
    theme.value = next;
    applyTheme(next, true);
    try {
      window.localStorage.setItem(STORAGE_KEY, next);
    } catch {
      // Storage may be unavailable in restricted contexts.
    }
  }

  function toggleTheme() {
    setTheme(theme.value === 'dark' ? 'light' : 'dark');
  }

  return {
    theme,
    isDark,
    setTheme,
    toggleTheme,
  };
}
