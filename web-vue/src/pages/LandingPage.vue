<script setup lang="ts">
import { RouterLink } from 'vue-router';
import { Button, Badge } from 'frappe-ui';
import { Play, FlaskConical } from 'lucide-vue-next';
</script>

<template>
  <section class="py-12">
    <Badge theme="green" variant="subtle" size="sm">PlySense Vue 3 + Frappe UI Foundation</Badge>
    <h1 class="mt-4 text-4xl font-semibold tracking-tight text-[var(--ink-primary)]">
      Chess improvement meets systems engineering.
    </h1>
    <p class="mt-3 max-w-2xl text-base text-[var(--ink-secondary)]">
      Play against the custom Java bitboard engine, review games locally with Stockfish 19 Lite, and explore recorded M1–M10 performance benchmarks.
    </p>
    <div class="mt-6 flex flex-wrap gap-3">
      <RouterLink to="/play">
        <Button variant="solid" size="md">
          <template #prefix><Play class="h-4 w-4" /></template>
          Play Java Engine
        </Button>
      </RouterLink>
      <RouterLink to="/lab">
        <Button variant="outline" size="md">
          <template #prefix><FlaskConical class="h-4 w-4" /></template>
          Open Engineering Lab
        </Button>
      </RouterLink>
    </div>
  </section>
</template>
