<script setup lang="ts">
import { onErrorCaptured, ref } from 'vue';
import { Button } from 'frappe-ui';
import { AlertTriangle, RotateCcw } from 'lucide-vue-next';

const errorMessage = ref<string | null>(null);

onErrorCaptured((err) => {
  errorMessage.value = err instanceof Error ? err.message : 'An unexpected interface error occurred.';
  return false;
});

function recover() {
  errorMessage.value = null;
}

function reloadPage() {
  window.location.reload();
}
</script>

<template>
  <slot v-if="!errorMessage" />
  <div
    v-else
    role="alert"
    class="mx-auto my-12 max-w-xl rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-6 shadow-sm"
  >
    <div class="flex items-start gap-3">
      <AlertTriangle class="mt-0.5 h-5 w-5 shrink-0 text-amber-600 dark:text-amber-400" />
      <div class="space-y-2">
        <h2 class="text-base font-semibold text-[var(--ink-primary)]">Something went wrong in this view</h2>
        <p class="text-sm text-[var(--ink-secondary)]">{{ errorMessage }}</p>
        <div class="flex flex-wrap gap-2 pt-2">
          <Button variant="solid" @click="recover">
            <template #prefix><RotateCcw class="h-4 w-4" /></template>
            Try again
          </Button>
          <Button variant="subtle" @click="reloadPage">Reload page</Button>
        </div>
      </div>
    </div>
  </div>
</template>
