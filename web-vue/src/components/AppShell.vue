<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useRoute, RouterLink } from 'vue-router';
import { Button, Tooltip } from 'frappe-ui';
import {
  Menu,
  X,
  Sun,
  Moon,
  WifiOff,
  Play,
  Microscope,
  BookOpen,
  History,
  Target,
} from 'lucide-vue-next';
import { useTheme } from '@/composables/useTheme';
import { useOnlineStatus } from '@/composables/useOnlineStatus';

const route = useRoute();
const { isDark, toggleTheme } = useTheme();
const { online } = useOnlineStatus();
const mobileMenuOpen = ref(false);

const navItems = [
  { label: 'Play', to: '/play', icon: Play, matchPrefix: '/play' },
  { label: 'Review', to: '/review', icon: Microscope, matchPrefix: '/review' },
  { label: 'Practice', to: '/practice', icon: Target, matchPrefix: '/practice' },
  { label: 'My Games', to: '/games', icon: History, matchPrefix: '/games' },
  { label: 'Patterns', to: '/patterns', icon: BookOpen, matchPrefix: '/patterns' },
];

function isActive(prefix: string) {
  return (
    route.path === prefix ||
    route.path.startsWith(prefix + '/') ||
    (prefix === '/play' && route.path === '/')
  );
}

const isLabRoute = computed(() => route.path.startsWith('/lab'));

watch(
  () => route.fullPath,
  () => {
    mobileMenuOpen.value = false;
  },
);
</script>

<template>
  <div class="flex min-h-screen flex-col bg-[var(--surface-canvas)] text-[var(--ink-primary)]">
    <a
      href="#main-content"
      class="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:rounded-md focus:bg-[var(--accent-primary)] focus:px-3 focus:py-2 focus:text-sm focus:font-medium focus:text-[var(--accent-text)]"
    >
      Skip to content
    </a>

    <header
      class="sticky top-0 z-40 border-b border-[var(--border-subtle)] bg-[var(--surface-card)] shadow-[0_1px_2px_rgba(0,0,0,0.04)]"
    >
      <div class="mx-auto flex h-16 max-w-7xl items-center justify-between gap-4 px-4 sm:px-6 lg:px-8">
        <div class="flex items-center gap-6">
          <RouterLink
            to="/"
            class="flex items-center gap-2.5 text-base font-semibold tracking-tight text-[var(--ink-primary)]"
          >
            <span
              aria-hidden="true"
              class="inline-flex h-8 w-8 items-center justify-center rounded-md bg-[var(--accent-primary)] text-lg font-normal text-[var(--accent-text)] shadow-sm"
            >
              ♞
            </span>
            <span>PlySense</span>
          </RouterLink>

          <nav aria-label="Primary" class="hidden items-center gap-1 lg:flex">
            <RouterLink
              v-for="item in navItems"
              :key="item.to"
              :to="item.to"
              :aria-current="isActive(item.matchPrefix) ? 'page' : undefined"
              class="inline-flex items-center gap-1.5 rounded-md px-3 py-2 text-sm"
              :class="
                isActive(item.matchPrefix)
                  ? 'bg-[var(--accent-soft)] font-semibold text-[var(--accent-primary)] ring-1 ring-inset ring-[var(--accent-primary)]/30'
                  : 'font-medium text-[var(--ink-secondary)] hover:bg-[var(--surface-elevated)] hover:text-[var(--ink-primary)]'
              "
            >
              <component :is="item.icon" class="h-4 w-4" aria-hidden="true" />
              <span>{{ item.label }}</span>
            </RouterLink>
          </nav>
        </div>

        <div class="flex items-center gap-2">
          <Tooltip :text="isDark ? 'Switch to light theme' : 'Switch to dark theme'">
            <Button
              variant="ghost"
              size="sm"
              :aria-label="isDark ? 'Switch to light theme' : 'Switch to dark theme'"
              @click="toggleTheme"
            >
              <template #icon>
                <Sun v-if="isDark" class="h-4 w-4" />
                <Moon v-else class="h-4 w-4" />
              </template>
            </Button>
          </Tooltip>

          <Button
            variant="ghost"
            size="sm"
            class="lg:hidden"
            :aria-label="mobileMenuOpen ? 'Close navigation menu' : 'Open navigation menu'"
            :aria-expanded="mobileMenuOpen"
            @click="mobileMenuOpen = !mobileMenuOpen"
          >
            <template #icon>
              <X v-if="mobileMenuOpen" class="h-5 w-5" />
              <Menu v-else class="h-5 w-5" />
            </template>
          </Button>
        </div>
      </div>

      <nav
        v-if="mobileMenuOpen"
        aria-label="Mobile navigation"
        class="border-t border-[var(--border-subtle)] bg-[var(--surface-card)] px-4 py-3 lg:hidden"
      >
        <div class="grid gap-1">
          <RouterLink
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            :aria-current="isActive(item.matchPrefix) ? 'page' : undefined"
            class="flex items-center gap-2.5 rounded-md px-3 py-2.5 text-sm"
            :class="
              isActive(item.matchPrefix)
                ? 'bg-[var(--accent-soft)] font-semibold text-[var(--accent-primary)] ring-1 ring-inset ring-[var(--accent-primary)]/30'
                : 'font-medium text-[var(--ink-secondary)] hover:bg-[var(--surface-elevated)] hover:text-[var(--ink-primary)]'
            "
          >
            <component :is="item.icon" class="h-4 w-4" aria-hidden="true" />
            <span>{{ item.label }}</span>
          </RouterLink>
        </div>
      </nav>
    </header>

    <div
      v-if="!online"
      role="status"
      class="border-b border-amber-300/60 bg-amber-50 px-4 py-2 text-center text-xs font-medium text-amber-900 dark:border-amber-700/50 dark:bg-amber-950/60 dark:text-amber-200"
    >
      <WifiOff class="mr-1.5 inline h-3.5 w-3.5" aria-hidden="true" />
      You are offline. Java engine games require the backend; saved games, Stockfish review (cached), and Inside the Engine remain available.
    </div>

    <main :class="{ 'engine-pages': isLabRoute }" id="main-content" class="mx-auto w-full max-w-7xl flex-1 px-4 py-6 sm:px-6 lg:px-8">
      <slot />
    </main>

    <footer class="border-t border-[var(--border-subtle)] bg-[var(--surface-card)]">
      <div class="mx-auto flex max-w-7xl flex-col items-start justify-between gap-3 px-4 py-5 text-xs text-[var(--ink-muted)] sm:flex-row sm:items-center sm:px-6 lg:px-8">
        <div class="flex flex-wrap items-center gap-x-4 gap-y-1">
          <span class="font-medium text-[var(--ink-secondary)]">PlySense</span>
          <span>Custom Java Bitboard Engine (Spring Boot)</span>
          <span aria-hidden="true">·</span>
          <span>Browser Review via Stockfish 19 Lite (GPLv3 WASM)</span>
          <span aria-hidden="true">·</span>
          <a href="/pieces/NOTICE.md" target="_blank" rel="noreferrer" class="hover:text-[var(--ink-primary)] hover:underline">Pieces: Cburnett (GPLv2+)</a>
        </div>
        <div class="flex flex-wrap items-center gap-4">
          <RouterLink to="/lab" class="hover:text-[var(--ink-primary)] hover:underline">Inside the Engine</RouterLink>
          <a href="https://sohampanchal.dev" target="_blank" rel="noreferrer">Portfolio</a>
          <a
            href="https://github.com/SohamxP/chess-engine"
            target="_blank"
            rel="noreferrer"
            class="hover:text-[var(--ink-primary)] hover:underline"
          >
            Source
          </a>
        </div>
      </div>
    </footer>
  </div>
</template>
