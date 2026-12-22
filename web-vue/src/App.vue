<script setup lang="ts">
import { FrappeUIProvider, Dialogs, ToastProvider } from 'frappe-ui';
import AppShell from '@/components/AppShell.vue';
import ErrorBoundary from '@/components/ErrorBoundary.vue';
</script>

<template>
  <FrappeUIProvider>
    <AppShell>
      <ErrorBoundary>
        <RouterView />
      </ErrorBoundary>
    </AppShell>
    <Dialogs />
    <ToastProvider />
  </FrappeUIProvider>
</template>
