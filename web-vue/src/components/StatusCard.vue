<script setup lang="ts">
import { Loader2, WifiOff, AlertCircle, Inbox } from 'lucide-vue-next';

withDefaults(
  defineProps<{
    kind: 'loading' | 'empty' | 'error' | 'offline';
    title: string;
    description?: string;
  }>(),
  {
    description: '',
  },
);
</script>

<template>
  <div
    :role="kind === 'error' ? 'alert' : 'status'"
    class="flex flex-col items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] px-6 py-10 text-center"
  >
    <Loader2 v-if="kind === 'loading'" class="mb-3 h-6 w-6 animate-spin text-[var(--accent-primary)]" />
    <WifiOff v-else-if="kind === 'offline'" class="mb-3 h-6 w-6 text-amber-600 dark:text-amber-400" />
    <AlertCircle v-else-if="kind === 'error'" class="mb-3 h-6 w-6 text-red-600 dark:text-red-400" />
    <Inbox v-else class="mb-3 h-6 w-6 text-[var(--ink-muted)]" />
    <h3 class="text-sm font-semibold text-[var(--ink-primary)]">{{ title }}</h3>
    <p v-if="description" class="mt-1.5 max-w-md text-sm text-[var(--ink-secondary)]">{{ description }}</p>
    <div v-if="$slots.actions" class="mt-4 flex flex-wrap justify-center gap-2">
      <slot name="actions" />
    </div>
  </div>
</template>
