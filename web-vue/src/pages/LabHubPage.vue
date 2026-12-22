<script setup lang="ts">
import { computed } from 'vue';
import { RouterLink } from 'vue-router';
import { Badge, Button } from 'frappe-ui';
import { ArrowRight, Layers, Binary, Cpu, Trophy, Server, AlertTriangle } from 'lucide-vue-next';
import ProvenanceTag from '@/components/ProvenanceTag.vue';
import { computeHeadlineEvidence, labDataset } from '@/data/labData';

const h = computed(() => computeHeadlineEvidence());

const labs = computed(() => [
  {
    title: 'Search Algorithms',
    to: '/lab/search',
    icon: Layers,
    tags: ['Simulation', 'M3/M10 Recorded'],
    headline: `${h.value.medianSpeedupX.toFixed(1)}× median d4 speedup`,
    summary:
      'Step-by-step deterministic trees for alpha-beta, PVS, iterative deepening, aspiration windows, LMR, NMP, and quiescence — plus recorded M3 ablations and M10 3-fork comparison.',
  },
  {
    title: 'Bitboard Inspector',
    to: '/lab/bitboards',
    icon: Binary,
    tags: ['Interactive', 'python-chess Verified'],
    headline: `${h.value.pyChecked.toLocaleString()}/${h.value.pyChecked.toLocaleString()} differential checks`,
    summary:
      'Explore Java’s exact 64-bit representation (sq = row<<3 | col), attack masks, bitwise operations, 32-bit BitMove encoding, SplitMix64 Zobrist keys, and perft benchmarks.',
  },
  {
    title: 'JVM & Transposition Table',
    to: '/lab/jvm',
    icon: Cpu,
    tags: ['JFR Profile', 'Concurrency Audit'],
    headline: `${h.value.m4Before} → ${h.value.m4After} B/node`,
    summary:
      'Zero-allocation SEE fix, GC pause elimination, TT memory budget sweep (1–64 MiB), and the two-word XOR race condition replaced by 1,024-stripe StampedLock.',
  },
  {
    title: 'Playing Strength & Parallel Search',
    to: '/lab/strength',
    icon: Trophy,
    tags: ['Paired Matches', 'Lazy SMP'],
    headline: `${h.value.holdoutWins}–${h.value.holdoutDraws}–${h.value.holdoutLosses} holdout (${h.value.holdoutMoveTimeMs} ms)`,
    summary:
      'M6 search ablations, M7 tapered evaluation matches, M10 holdout uncertainty, PGN game replay, and why 8-thread NPS scaling did not justify multi-threaded REST defaults.',
  },
  {
    title: 'Serving Infrastructure & Architecture',
    to: '/lab/architecture',
    icon: Server,
    tags: ['System Map', 'Open-Loop Bench'],
    headline: 'Bounded queue + HTTP 503 shedding',
    summary:
      'Selectable architecture explorer, mixed vs pure-search saturation benchmarks, deterministic admission-control simulator, and full engineering case study.',
  },
]);
</script>

<template>
  <div class="space-y-8">
    <div class="space-y-3">
      <div class="flex flex-wrap items-center gap-2">
        <ProvenanceTag kind="recorded" label="Apple M4 · Temurin OpenJDK 25.0.1" />
        <Badge theme="gray" variant="outline" size="sm">Commit base e48588c</Badge>
      </div>
      <h1 class="text-3xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-4xl">
        PlySense Engineering Laboratory
      </h1>
      <p class="max-w-3xl text-sm leading-relaxed text-[var(--ink-secondary)] sm:text-base">
        An interactive companion to the completed backend engineering roadmap (M1–M10). Every recorded number
        is loaded directly from <code class="rounded bg-[var(--surface-elevated)] px-1.5 py-0.5 font-mono text-xs">docs/benchmarks/lab_datasets.json</code>.
        Educational simulations are explicitly separated from measured artifacts.
      </p>
    </div>

    <div class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
      <RouterLink
        v-for="lab in labs"
        :key="lab.to"
        :to="lab.to"
        class="group flex flex-col rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 transition-colors hover:border-[var(--accent-primary)]/60"
      >
        <div class="flex items-start justify-between gap-2">
          <span class="inline-flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--accent-soft)] text-[var(--accent-primary)]">
            <component :is="lab.icon" class="h-4 w-4" aria-hidden="true" />
          </span>
          <ArrowRight class="h-4 w-4 text-[var(--ink-muted)] transition-transform group-hover:translate-x-0.5 group-hover:text-[var(--accent-primary)]" />
        </div>
        <h2 class="mt-4 text-base font-semibold text-[var(--ink-primary)]">{{ lab.title }}</h2>
        <div class="mt-1 tabular-nums text-xs font-medium text-[var(--accent-primary)]">{{ lab.headline }}</div>
        <p class="mt-2 flex-1 text-xs leading-relaxed text-[var(--ink-secondary)]">{{ lab.summary }}</p>
        <div class="mt-4 flex flex-wrap gap-1.5">
          <Badge v-for="t in lab.tags" :key="t" theme="gray" variant="subtle" size="sm">{{ t }}</Badge>
        </div>
      </RouterLink>
    </div>

    <section class="rounded-xl border border-amber-300/60 bg-amber-50/50 p-5 dark:border-amber-700/50 dark:bg-amber-950/25">
      <div class="flex items-start gap-3">
        <AlertTriangle class="mt-0.5 h-5 w-5 shrink-0 text-amber-600 dark:text-amber-400" aria-hidden="true" />
        <div class="space-y-1.5">
          <h2 class="text-sm font-semibold text-[var(--ink-primary)]">Preserved Negative Results &amp; Limitations</h2>
          <ul class="space-y-1 text-xs text-[var(--ink-secondary)]">
            <li v-for="rej in labDataset.rejected_or_deferred" :key="rej.experiment">
              <strong class="text-[var(--ink-primary)]">{{ rej.experiment }}:</strong> {{ rej.reason }}
            </li>
          </ul>
          <p class="pt-1 text-[11px] text-[var(--ink-muted)]">
            Native Stockfish, cutechess-cli, fastchess, and JMH were not installed locally; Render Free (512 MiB) production capacity remains unmeasured.
          </p>
        </div>
      </div>
    </section>

    <div class="flex flex-wrap gap-3">
      <RouterLink to="/play"><Button variant="subtle">Back to Play</Button></RouterLink>
      <a
        href="https://github.com/SohamxP/chess-engine/blob/main/docs/ENGINEERING_CASE_STUDY.md"
        target="_blank"
        rel="noreferrer"
      >
        <Button variant="outline">Read full Engineering Case Study</Button>
      </a>
    </div>
  </div>
</template>
