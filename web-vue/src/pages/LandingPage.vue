<script setup lang="ts">
import { computed } from 'vue';
import { RouterLink } from 'vue-router';
import { Button, Badge, Divider } from 'frappe-ui';
import {
  Play,
  Microscope,
  Target,
  FlaskConical,
  ArrowRight,
  Cpu,
  ShieldCheck,
  HardDrive,
  Server,
  Layers,
  Trophy,
  History,
} from 'lucide-vue-next';
import MiniBoardPreview from '@/components/MiniBoardPreview.vue';
import ProvenanceTag from '@/components/ProvenanceTag.vue';
import { computeHeadlineEvidence } from '@/data/labData';

const evidence = computed(() => computeHeadlineEvidence());

const evidenceStrip = computed(() => {
  const h = evidence.value;
  return [
    {
      metric: `${h.medianSpeedupX.toFixed(1)}×`,
      label: 'Median depth-4 speedup',
      detail: `${h.origP50.toFixed(2)} ms → ${h.tapP50.toFixed(2)} ms (3-fork Apple M4 corpus; total sum ${h.totalSpeedupX.toFixed(1)}×)`,
      to: '/lab/search',
    },
    {
      metric: `${h.m4ReductionPct.toFixed(2)}%`,
      label: 'Lower search alloc / node',
      detail: `${h.m4Before.toFixed(2)} → ${h.m4After.toFixed(2)} B/n (M4 JFR, 7.27M sustained nodes; zero-alloc SEE buffer)`,
      to: '/lab/jvm',
    },
    {
      metric: h.pyChecked.toLocaleString(),
      label: 'Checked chess positions',
      detail: `${h.pyMismatches} mismatches vs ${h.pyReference} (seeded differential test, seed ${h.pySeed})`,
      to: '/lab/bitboards',
    },
    {
      metric: `${h.holdoutWins}–${h.holdoutDraws}–${h.holdoutLosses}`,
      label: 'Internal holdout match',
      detail: `24 paired games at ${h.holdoutMoveTimeMs} ms/move (${h.holdoutScorePct}%). Local self-play, not FIDE Elo`,
      to: '/lab/strength',
    },
  ];
});

const productPaths = [
  {
    title: 'Play the Java Engine',
    description:
      'Challenge PlySense’s custom 64-bit bitboard engine with full server-authoritative rules, promotion, castling, en passant, draw claims, and move replay.',
    to: '/play',
    cta: 'Start a game',
    badge: 'Java Bitboard Engine',
    badgeTheme: 'green' as const,
    icon: Play,
  },
  {
    title: 'Game Review',
    description:
      'Run private, browser-local Stockfish 19 Lite analysis with progressive depth-10 scanning, depth-16 confirmation, evaluation graph, and blunder review.',
    to: '/review',
    cta: 'Open Review',
    badge: 'Stockfish 19 Lite WASM',
    badgeTheme: 'blue' as const,
    icon: Microscope,
  },
  {
    title: 'Decision Lab & Patterns',
    description:
      'Turn confirmed mistakes into spaced-repetition training positions. Track recurring tactical themes directly from your local IndexedDB library.',
    to: '/practice',
    cta: 'Practice decisions',
    badge: 'Local-first storage',
    badgeTheme: 'gray' as const,
    icon: Target,
  },
];

const labModules = [
  {
    title: 'Search & Bitboards',
    summary: 'Step-by-step minimax, alpha-beta, PVS, LMR, NMP trees plus a 64-bit Java representation inspector.',
    to: '/lab/search',
    icon: Layers,
  },
  {
    title: 'JVM & Transposition Table',
    summary: 'JFR allocation profiles, zero-alloc SEE, TT sizing sweep, and XOR vs striped StampedLock interleaving.',
    to: '/lab/jvm',
    icon: Cpu,
  },
  {
    title: 'Strength & Parallel Search',
    summary: 'Paired-opening tournaments, PGN replay, evaluation ablations, and Lazy SMP thread scaling.',
    to: '/lab/strength',
    icon: Trophy,
  },
  {
    title: 'Serving Architecture',
    summary: 'Interactive system map, open-loop saturation benchmarks, and bounded admission-control simulation.',
    to: '/lab/architecture',
    icon: Server,
  },
];
</script>

<template>
  <div class="space-y-12 pb-8">
    <!-- Hero -->
    <section class="grid items-center gap-10 pt-4 lg:grid-cols-12 lg:gap-12 lg:pt-8">
      <div class="space-y-6 lg:col-span-7">
        <div class="flex flex-wrap items-center gap-2">
          <Badge theme="green" variant="subtle" size="sm">Custom Java Bitboard Engine</Badge>
          <Badge theme="gray" variant="outline" size="sm">Local Stockfish 19 Lite Review</Badge>
        </div>

        <h1 class="text-balance text-4xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-5xl sm:leading-[1.1]">
          Play thoughtfully. Review honestly. Inspect the engine.
        </h1>

        <p class="max-w-2xl text-base leading-relaxed text-[var(--ink-secondary)] sm:text-lg">
          PlySense is a chess improvement platform built around a hand-engineered Java search engine and
          private browser analysis — paired with an interactive laboratory documenting every optimization,
          correctness bug, and benchmark from baseline to release.
        </p>

        <div class="flex flex-wrap items-center gap-3 pt-1">
          <RouterLink to="/play">
            <Button variant="solid" size="lg">
              <template #prefix><Play class="h-4 w-4" /></template>
              Play a game
            </Button>
          </RouterLink>
          <RouterLink to="/review">
            <Button variant="subtle" size="lg">
              <template #prefix><Microscope class="h-4 w-4" /></template>
              Review a game
            </Button>
          </RouterLink>
          <RouterLink to="/games">
            <Button variant="outline" size="lg">
              <template #prefix><History class="h-4 w-4" /></template>
              My Games
            </Button>
          </RouterLink>
        </div>

        <div class="flex flex-wrap items-center gap-x-5 gap-y-2 pt-2 text-xs text-[var(--ink-muted)]">
          <span class="inline-flex items-center gap-1.5">
            <ShieldCheck class="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
            Server-authoritative Java rules
          </span>
          <span class="inline-flex items-center gap-1.5">
            <HardDrive class="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
            IndexedDB library &amp; PGN backup
          </span>
          <span class="inline-flex items-center gap-1.5">
            <FlaskConical class="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
            Zero fabricated benchmarks
          </span>
        </div>
      </div>

      <div class="lg:col-span-5">
        <div class="rounded-2xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 shadow-sm sm:p-6">
          <MiniBoardPreview
            fen="r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/2NP1N2/PPP2PPP/R1BQK2R w KQkq - 4 5"
            :last-move="{ from: 'd2', to: 'd3' }"
            caption="Italian Game · Giuoco Pianissimo (5. d3)"
          />
          <div class="mt-4 flex items-center justify-between border-t border-[var(--border-subtle)] pt-3 text-xs">
            <span class="text-[var(--ink-secondary)]">Authoritative API: <strong class="font-medium text-[var(--ink-primary)]">Java 25 + Spring Boot</strong></span>
            <RouterLink to="/lab/bitboards" class="inline-flex items-center gap-1 font-medium text-[var(--accent-primary)] hover:underline">
              Inspect bits
              <ArrowRight class="h-3 w-3" />
            </RouterLink>
          </div>
        </div>
      </div>
    </section>

    <!-- Compact Evidence Strip -->
    <section aria-labelledby="evidence-heading" class="space-y-4">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex flex-wrap items-center gap-2.5">
          <h2 id="evidence-heading" class="text-sm font-semibold uppercase tracking-wider text-[var(--ink-muted)]">
            Engine Engineering Evidence
          </h2>
          <ProvenanceTag kind="recorded" label="Apple M4 · Local Artifacts" />
        </div>
        <RouterLink to="/lab" class="inline-flex items-center gap-1 text-xs font-medium text-[var(--accent-primary)] hover:underline">
          Explore full Engineering Lab
          <ArrowRight class="h-3.5 w-3.5" />
        </RouterLink>
      </div>

      <div class="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
        <RouterLink
          v-for="item in evidenceStrip"
          :key="item.label"
          :to="item.to"
          class="group rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4 transition-[border-color] hover:border-[var(--accent-primary)]/50"
        >
          <div class="flex items-baseline justify-between gap-2">
            <span class="tabular-nums text-2xl font-semibold tracking-tight text-[var(--ink-primary)]">
              {{ item.metric }}
            </span>
            <ArrowRight
              class="h-4 w-4 text-[var(--ink-muted)] transition-transform group-hover:translate-x-0.5 group-hover:text-[var(--accent-primary)]"
              aria-hidden="true"
            />
          </div>
          <div class="mt-1 text-sm font-medium text-[var(--ink-primary)]">{{ item.label }}</div>
          <p class="mt-1.5 text-xs leading-relaxed text-[var(--ink-muted)]">{{ item.detail }}</p>
        </RouterLink>
      </div>
      <p class="text-[11px] leading-relaxed text-[var(--ink-muted)]">
        Measured locally on Apple M4 MacBook Air (16 GB, Temurin OpenJDK 25.0.1, passive cooling) from committed M1–M10 artifacts.
        Loopback results do not represent deployed Render Free capacity.
      </p>
    </section>

    <Divider />

    <!-- Core Product Entry Points -->
    <section aria-labelledby="product-heading" class="space-y-5">
      <div>
        <h2 id="product-heading" class="text-2xl font-semibold tracking-tight text-[var(--ink-primary)]">
          Built for actual chess improvement
        </h2>
        <p class="mt-1 text-sm text-[var(--ink-secondary)]">
          Every workflow separates the custom Java playing engine from browser-local Stockfish analysis so you always know which engine produced a move or evaluation.
        </p>
      </div>

      <div class="grid gap-4 md:grid-cols-3">
        <article
          v-for="card in productPaths"
          :key="card.title"
          class="flex flex-col rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5"
        >
          <div class="flex items-center justify-between gap-2">
            <span class="inline-flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--accent-soft)] text-[var(--accent-primary)]">
              <component :is="card.icon" class="h-4 w-4" aria-hidden="true" />
            </span>
            <Badge :theme="card.badgeTheme" variant="subtle" size="sm">{{ card.badge }}</Badge>
          </div>
          <h3 class="mt-4 text-base font-semibold text-[var(--ink-primary)]">{{ card.title }}</h3>
          <p class="mt-2 flex-1 text-sm leading-relaxed text-[var(--ink-secondary)]">{{ card.description }}</p>
          <RouterLink :to="card.to" class="mt-5">
            <Button variant="subtle" size="sm" class="w-full justify-between">
              <span>{{ card.cta }}</span>
              <template #suffix><ArrowRight class="h-3.5 w-3.5" /></template>
            </Button>
          </RouterLink>
        </article>
      </div>
    </section>

    <!-- Engineering Lab Preview -->
    <section
      aria-labelledby="lab-preview-heading"
      class="rounded-2xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-6 sm:p-8"
    >
      <div class="flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <Badge theme="blue" variant="subtle" size="sm">Interactive Engineering Showcase</Badge>
            <span class="text-xs text-[var(--ink-muted)]">Public deep links · No backend load</span>
          </div>
          <h2 id="lab-preview-heading" class="mt-2.5 text-2xl font-semibold tracking-tight text-[var(--ink-primary)]">
            Inside the PlySense Engineering Lab
          </h2>
          <p class="mt-1 max-w-2xl text-sm text-[var(--ink-secondary)]">
            Inspect the algorithms, JVM memory layout, concurrency audit, tournament statistics, and serving architecture behind the Java engine.
          </p>
        </div>
        <RouterLink to="/lab">
          <Button variant="solid" size="md">
            <template #prefix><FlaskConical class="h-4 w-4" /></template>
            Open Engineering Lab
          </Button>
        </RouterLink>
      </div>

      <div class="mt-6 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <RouterLink
          v-for="mod in labModules"
          :key="mod.title"
          :to="mod.to"
          class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/60 p-4 transition-colors hover:border-[var(--accent-primary)]/50 hover:bg-[var(--surface-elevated)]"
        >
          <component :is="mod.icon" class="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
          <h3 class="mt-2.5 text-sm font-semibold text-[var(--ink-primary)]">{{ mod.title }}</h3>
          <p class="mt-1 text-xs leading-relaxed text-[var(--ink-secondary)]">{{ mod.summary }}</p>
        </RouterLink>
      </div>
    </section>

    <!-- System Boundary Note -->
    <section class="grid gap-4 md:grid-cols-2">
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5">
        <div class="flex items-center gap-2 text-sm font-semibold text-[var(--ink-primary)]">
          <Cpu class="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
          PlySense Java Engine (Server)
        </div>
        <p class="mt-2 text-xs leading-relaxed text-[var(--ink-secondary)]">
          Authoritative rules, legal move generation, negamax/PVS alpha-beta search, tapered evaluation, and striped
          <code class="rounded bg-[var(--surface-elevated)] px-1 py-0.5 font-mono">StampedLock</code> transposition table.
          Protected by bounded queue admission control (HTTP 503 shedding).
        </p>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5">
        <div class="flex items-center gap-2 text-sm font-semibold text-[var(--ink-primary)]">
          <Microscope class="h-4 w-4 text-blue-600 dark:text-blue-400" aria-hidden="true" />
          Stockfish 19 Lite (Browser WASM)
        </div>
        <p class="mt-2 text-xs leading-relaxed text-[var(--ink-secondary)]">
          Runs strictly in your browser Web Worker for Game Review and Decision Lab position checks.
          Never runs on the Java backend and is never silently substituted for PlySense gameplay moves.
        </p>
      </div>
    </section>
  </div>
</template>
