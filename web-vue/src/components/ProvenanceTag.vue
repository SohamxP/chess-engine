<script setup lang="ts">
import { Badge } from 'frappe-ui';

defineProps<{
  kind: 'recorded' | 'simulation' | 'live' | 'unmeasured';
  label?: string;
}>();

const config = {
  recorded: { theme: 'green' as const, defaultLabel: 'Recorded M1–M10 Artifact' },
  simulation: { theme: 'blue' as const, defaultLabel: 'Educational Simulation' },
  live: { theme: 'amber' as const, defaultLabel: 'Live API Observation' },
  unmeasured: { theme: 'gray' as const, defaultLabel: 'Unmeasured Environment' },
};
</script>

<template>
  <Badge :theme="config[kind].theme" variant="subtle" size="sm">
    {{ label || config[kind].defaultLabel }}
  </Badge>
</template>
