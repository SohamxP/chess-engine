<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue';
import { Alert, Badge, Button, Slider } from 'frappe-ui';
import { ExternalLink, Play, Pause, RotateCcw } from 'lucide-vue-next';
import ProvenanceTag from '@/components/ProvenanceTag.vue';
import { labDataset } from '@/data/labData';

interface ArchComponent {
  id: string;
  name: string;
  layer: 'Client' | 'API' | 'Engine' | 'Observability';
  summary: string;
  boundary: string;
  source: string;
}

const COMPONENTS: ArchComponent[] = [
  {
    id: 'vue',
    name: 'Vue 3 + Frappe UI',
    layer: 'Client',
    summary: 'Responsive chess workspace, review UI, local IndexedDB library, and lazy-loaded Inside the Engine pages.',
    boundary: 'Never computes authoritative legality for live Java games.',
    source: 'web-vue/src/App.vue',
  },
  {
    id: 'stockfish',
    name: 'Browser Stockfish 19 Lite',
    layer: 'Client',
    summary: 'GPLv3 single-thread WASM Web Worker with 8 MB bounded hash, d10 scan, d16 confirm, and IndexedDB cache.',
    boundary: 'Runs strictly in the browser; never runs on the server or substitutes for Java gameplay moves.',
    source: 'web-vue/src/lib/analysis.ts',
  },
  {
    id: 'api',
    name: 'Spring Boot REST API',
    layer: 'API',
    summary: 'Stateless JSON controller surface preserving /api/games lifecycle, /healthz, /readyz, and /api/metrics.',
    boundary: 'Bounded Tomcat threads (64) and graceful shutdown enabled.',
    source: 'src/main/java/com/chessengine/api/ChessGameController.java',
  },
  {
    id: 'sessions',
    name: 'Game State & Session Isolation',
    layer: 'API',
    summary: 'ConcurrentHashMap<UUID, Session> with per-session monitor and version re-check after AI search returns.',
    boundary: 'Bounded maxSessions; search executes outside session lock.',
    source: 'src/main/java/com/chessengine/api/ChessGameService.java',
  },
  {
    id: 'admission',
    name: 'Search Admission Control',
    layer: 'API',
    summary: 'ThreadPoolExecutor with pre-allocated per-worker TT pool, deadline/node/cancel budgets, and HTTP 503 shedding.',
    boundary: 'Prevents unbounded queueing and memory exhaustion under bursts.',
    source: 'src/main/java/com/chessengine/api/SearchAdmissionService.java',
  },
  {
    id: 'queue',
    name: 'Bounded ArrayBlockingQueue',
    layer: 'API',
    summary: 'Fixed-capacity queue holding waiting search tasks. Rejects excess arrivals immediately with Retry-After: 1.',
    boundary: 'Keeps p99 latency bounded during saturation & overload.',
    source: 'src/main/java/com/chessengine/api/ApiExceptionHandler.java',
  },
  {
    id: 'bitboard',
    name: 'Bitboard Search Engine',
    layer: 'Engine',
    summary: 'Negamax + PVS, aspiration windows, killers, history, LMR, NMP (with irreversiblePly guard), lazy Q-SEE.',
    boundary: 'Single-threaded per REST request by default (threads=1); ParallelSearch opt-in for UCI.',
    source: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
  },
  {
    id: 'tt',
    name: 'Striped StampedLock TT',
    layer: 'Engine',
    summary: '16 B/entry flat primitive arrays, 1,024-stripe StampedLock writeLock + wait-free optimistic reads (1 MiB/worker default).',
    boundary: 'NOT fully lock-free; cleared between requests for strict cross-game isolation.',
    source: 'src/main/java/com/chessengine/engine/TranspositionTable.java',
  },
  {
    id: 'eval',
    name: 'Tapered Evaluation',
    layer: 'Engine',
    summary: 'Zero-allocation MG/EG phase interpolation, PeSTO PSTs, passed/isolated/doubled pawns, king shield, mobility.',
    boundary: 'Handcrafted deterministic eval (no ML/NNUE pipeline in repo).',
    source: 'src/main/java/com/chessengine/engine/TaperedEvaluator.java',
  },
  {
    id: 'metrics',
    name: 'Metrics & Readiness',
    layer: 'Observability',
    summary: 'Lock-free LongAdder counters exposed via /api/metrics; /readyz returns HTTP 503 during shutdown drain.',
    boundary: '/healthz remains a lightweight uptime probe independent of search.',
    source: 'src/main/java/com/chessengine/api/HealthController.java',
  },
];

const selectedCompId = ref('admission');
const selectedComp = computed(() => COMPONENTS.find((c) => c.id === selectedCompId.value) ?? COMPONENTS[0]);

// Recorded Reliability Data
const satPhases = computed(() => labDataset.service_reliability.open_loop_middlegame_saturation_m10.phases as Record<string, number | string>[]);
const purePhases = computed(() => labDataset.service_reliability.open_loop_pure_search_m10.phases as Record<string, number | string>[]);
const mixedM1 = computed(() => labDataset.service_reliability.mixed_api_m1 as Record<string, number>[]);
const mixedM8 = computed(() => labDataset.service_reliability.mixed_api_m8 as Record<string, number>[]);
const maxOfferedSat = computed(() => Math.max(...satPhases.value.map((p) => Number(p.actual_offered_rps))));

// ================= DETERMINISTIC ADMISSION-CONTROL SIMULATOR =================
const simConcurrentArr = ref<number[]>([2]);
const simQueueCapArr = ref<number[]>([4]);
const simConcurrent = computed(() => simConcurrentArr.value[0] ?? 2);
const simQueueCap = computed(() => simQueueCapArr.value[0] ?? 4);
const simTick = ref(0);
const simPlaying = ref(false);
let simTimer: number | null = null;

// Deterministic load wave: warmup -> ramp -> overload burst -> recovery
const LOAD_WAVE = [2, 3, 5, 8, 12, 14, 11, 6, 3, 2, 1, 1];

const simTrace = computed(() => {
  let inQueue = 0;
  const rows: {
    t: number;
    arrived: number;
    completed: number;
    queued: number;
    rejected: number;
    phase: string;
  }[] = [];
  for (let t = 0; t < LOAD_WAVE.length; t++) {
    const arrived = LOAD_WAVE[t];
    const capacity = simConcurrent.value;
    const totalDemand = inQueue + arrived;
    const completed = Math.min(totalDemand, capacity);
    const remaining = totalDemand - completed;
    const rejected = Math.max(0, remaining - simQueueCap.value);
    inQueue = Math.min(remaining, simQueueCap.value);
    const phase = rejected > 0 ? 'Shedding (503)' : inQueue > 0 ? 'Queueing' : 'Healthy';
    rows.push({ t, arrived, completed, queued: inQueue, rejected, phase });
  }
  return rows;
});

const currentSim = computed(() => simTrace.value[Math.min(simTick.value, simTrace.value.length - 1)]);

function stopSim() {
  simPlaying.value = false;
  if (simTimer !== null) {
    window.clearInterval(simTimer);
    simTimer = null;
  }
}

function toggleSim() {
  if (simPlaying.value) {
    stopSim();
    return;
  }
  if (simTick.value >= simTrace.value.length - 1) simTick.value = 0;
  simPlaying.value = true;
  simTimer = window.setInterval(() => {
    if (simTick.value >= simTrace.value.length - 1) stopSim();
    else simTick.value += 1;
  }, 700);
}

onUnmounted(stopSim);

const bugFixes = [
  'Apples-to-oranges reporting error: M1 13.923 ms was median of 32 d4 positions (sum 1,591.8 ms), whereas M3 18.49 ms was the sum.',
  'Two-word lockless XOR TT race could leave permanently mismatched (key_W2 ^ d_W2, d_W1) enabling false hits; replaced with 1,024-stripe StampedLock.',
  'BitboardPosition.makeNullMove() lacked irreversiblePly reset, risking false repetition matches across null moves.',
  'SearchAdmissionService timeout signaled an unused stop flag when externalCancel was passed; added secondaryStopFlag.',
  'StaticExchangeEvaluator.see() off-by-one loop skipped d=1 recaptures and allocated int[32] per call (92.6% of M4 allocations).',
];
</script>

<template>
  <div class="space-y-8">
    <div class="space-y-2">
      <div class="flex flex-wrap items-center gap-2">
        <Badge theme="green" variant="subtle" size="sm">Inside the Engine · Architecture</Badge>
        <ProvenanceTag kind="recorded" label="Apple M4 Loopback (-Xmx512m)" />
        <ProvenanceTag kind="unmeasured" label="Render Free Capacity Unmeasured" />
      </div>
      <h1 class="text-2xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-3xl">
        Serving Infrastructure &amp; Architecture Lab
      </h1>
      <p class="max-w-3xl text-sm text-[var(--ink-secondary)]">
        Explore the complete request path, inspect recorded open-loop saturation vs mixed-endpoint benchmarks,
        and step through a deterministic admission-control simulation without sending traffic to any backend.
      </p>
    </div>

    <!-- Interactive Architecture Explorer -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Interactive System Architecture Explorer</h2>
      <div class="grid gap-5 lg:grid-cols-12">
        <div class="grid gap-2 sm:grid-cols-2 lg:col-span-7">
          <button
            v-for="comp in COMPONENTS"
            :key="comp.id"
            type="button"
            class="rounded-lg border p-3 text-left transition-colors"
            :class="
              selectedComp.id === comp.id
                ? 'border-[var(--accent-primary)] bg-[var(--accent-soft)]'
                : 'border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40 hover:border-[var(--border-strong)]'
            "
            @click="selectedCompId = comp.id"
          >
            <div class="flex items-center justify-between gap-2">
              <strong class="text-xs font-semibold text-[var(--ink-primary)]">{{ comp.name }}</strong>
              <Badge
                :theme="comp.layer === 'Client' ? 'blue' : comp.layer === 'API' ? 'amber' : comp.layer === 'Engine' ? 'green' : 'gray'"
                variant="subtle"
                size="sm"
              >
                {{ comp.layer }}
              </Badge>
            </div>
            <p class="mt-1 line-clamp-2 text-[11px] text-[var(--ink-secondary)]">{{ comp.summary }}</p>
          </button>
        </div>

        <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/60 p-4 space-y-3 lg:col-span-5">
          <div class="flex items-center justify-between gap-2">
            <h3 class="text-base font-semibold text-[var(--ink-primary)]">{{ selectedComp.name }}</h3>
            <Badge theme="gray" variant="outline" size="sm">{{ selectedComp.layer }}</Badge>
          </div>
          <p class="text-xs leading-relaxed text-[var(--ink-secondary)]">{{ selectedComp.summary }}</p>
          <div class="rounded-lg bg-[var(--surface-card)] p-3 text-xs">
            <div class="text-[10px] font-semibold uppercase tracking-wider text-[var(--ink-muted)]">System Boundary</div>
            <p class="mt-1 text-[var(--ink-primary)]">{{ selectedComp.boundary }}</p>
          </div>
          <a
            :href="`https://github.com/SohamxP/chess-engine/blob/main/${selectedComp.source}`"
            target="_blank"
            rel="noreferrer"
            class="inline-flex max-w-full items-start gap-1 font-mono text-xs text-[var(--accent-primary)] hover:underline"
          >
            <span class="[overflow-wrap:anywhere]">{{ selectedComp.source }}</span>
            <ExternalLink class="mt-0.5 h-3 w-3 shrink-0" />
          </a>
        </div>
      </div>
    </section>

    <!-- Open-Loop Pure Search Saturation -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <Alert
        theme="amber"
        variant="subtle"
        title="Short-duration local saturation experiment — NOT sustained production capacity"
        description="Recorded on Apple M4 loopback (-Xmx512m, max-concurrent=1, max-queue=2, 1 MiB TT). Render Free tier (512 MiB, shared vCPU) capacity has NOT been measured."
      />

      <div class="flex flex-wrap items-center justify-between gap-2">
        <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Open-Loop 100% Pure <code class="font-mono text-base">/ai</code> d3 Middlegame Saturation</h2>
        <ProvenanceTag kind="recorded" label="milestone-m10/open_loop_saturation.json" />
      </div>

      <div class="overflow-x-auto rounded-lg border border-[var(--border-subtle)]">
        <table class="w-full text-left text-xs tabular-nums">
          <thead class="bg-[var(--surface-elevated)] text-[var(--ink-muted)]">
            <tr>
              <th class="px-3 py-2">Phase</th>
              <th class="px-3 py-2 text-right">Offered RPS</th>
              <th class="px-3 py-2 text-right">SLO Goodput (50ms)</th>
              <th class="px-3 py-2 text-right">503 Shed %</th>
              <th class="px-3 py-2 text-right">p50 / p95 / p99 (ms)</th>
              <th class="px-3 py-2">Load Profile</th>
            </tr>
          </thead>
          <tbody class="font-mono">
            <tr
              v-for="p in satPhases"
              :key="String(p.phase)"
              class="border-t border-[var(--border-subtle)]"
              :class="Number(p.rejection_rate) > 0 ? 'bg-amber-50/40 dark:bg-amber-950/20' : ''"
            >
              <td class="px-3 py-2 font-sans font-medium text-[var(--ink-primary)]">{{ p.phase }}</td>
              <td class="px-3 py-2 text-right">{{ Number(p.actual_offered_rps).toFixed(1) }}</td>
              <td class="px-3 py-2 text-right font-semibold text-[var(--accent-primary)]">{{ Number(p.slo_goodput_rps).toFixed(1) }}</td>
              <td class="px-3 py-2 text-right" :class="Number(p.rejection_rate) > 0 ? 'text-amber-700 dark:text-amber-300 font-semibold' : 'text-[var(--ink-muted)]'">
                {{ (Number(p.rejection_rate) * 100).toFixed(1) }}%
              </td>
              <td class="px-3 py-2 text-right">{{ Number(p.p50_ms).toFixed(2) }} / {{ Number(p.p95_ms).toFixed(2) }} / {{ Number(p.p99_ms).toFixed(2) }}</td>
              <td class="w-40 px-3 py-2">
                <div class="flex h-2 w-full overflow-hidden rounded-full bg-[var(--surface-muted)]">
                  <div class="bg-[var(--accent-primary)]" :style="{ width: `${(Number(p.slo_goodput_rps) / maxOfferedSat) * 100}%` }" />
                  <div class="bg-amber-500" :style="{ width: `${((Number(p.actual_offered_rps) - Number(p.slo_goodput_rps)) / maxOfferedSat) * 100}%` }" />
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- Pure Search Opening/Midgame vs Mixed Endpoint (Kept strictly separate!) -->
      <div class="grid gap-4 pt-2 lg:grid-cols-2">
        <div class="rounded-lg border border-[var(--border-subtle)] p-4 space-y-2">
          <div class="flex items-center justify-between">
            <h3 class="text-sm font-semibold text-[var(--ink-primary)]">Pure <code class="font-mono text-xs">/ai</code> d3 (max-concurrent=2, q=4)</h3>
            <Badge theme="green" variant="subtle" size="sm">Pure Search</Badge>
          </div>
          <p class="text-[11px] text-[var(--ink-muted)]">1,695/1,695 completed · 0 503s · 100% met 50 ms SLO · 32 MiB heap used.</p>
          <div class="space-y-1 text-xs font-mono tabular-nums">
            <div v-for="p in purePhases" :key="String(p.phase)" class="flex justify-between">
              <span class="text-[var(--ink-secondary)]">{{ p.phase }}</span>
              <span>{{ Number(p.actual_offered_rps).toFixed(0) }} RPS · p99 {{ Number(p.p99_ms).toFixed(2) }} ms</span>
            </div>
          </div>
        </div>

        <div class="rounded-lg border border-[var(--border-subtle)] p-4 space-y-2">
          <div class="flex items-center justify-between">
            <h3 class="text-sm font-semibold text-[var(--ink-primary)]">Mixed 5-Endpoint Lifecycle (M1 → M8)</h3>
            <Badge theme="gray" variant="subtle" size="sm">20% AI / 80% CRUD</Badge>
          </div>
          <p class="text-[11px] text-[var(--ink-muted)]">Kept separate from pure-search metrics: 4/5 requests are session/move/undo/delete calls.</p>
          <div class="space-y-1 text-xs font-mono tabular-nums">
            <div v-for="(m8, i) in mixedM8" :key="m8.workers" class="flex justify-between">
              <span class="text-[var(--ink-secondary)]">{{ m8.workers }}w clients</span>
              <span>
                {{ Math.round(mixedM1[i]?.rps ?? 0).toLocaleString() }} → <strong>{{ Math.round(m8.rps).toLocaleString() }}</strong> req/s
                (d3 p99 {{ (mixedM1[i]?.ai_depth3_p99_ms ?? 0).toFixed(2) }} → {{ (m8.ai_depth3_p99_ms ?? 0).toFixed(2) }} ms)
              </span>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- Deterministic Admission-Control Simulation -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Deterministic Admission-Control Simulation</h2>
            <ProvenanceTag kind="simulation" label="Client-side Only · Zero Backend Traffic" />
          </div>
          <p class="mt-1 text-xs text-[var(--ink-secondary)]">
            Adjust pool concurrency and bounded queue capacity to observe how overload bursts transition cleanly into HTTP 503 shedding and recovery.
          </p>
        </div>
        <div class="flex gap-2">
          <Button variant="solid" size="sm" @click="toggleSim">
            <template #prefix>
              <Pause v-if="simPlaying" class="h-3.5 w-3.5" />
              <Play v-else class="h-3.5 w-3.5" />
            </template>
            {{ simPlaying ? 'Pause' : 'Play wave' }}
          </Button>
          <Button variant="subtle" size="sm" aria-label="Reset simulation" @click="stopSim(); simTick = 0">
            <template #icon><RotateCcw class="h-3.5 w-3.5" /></template>
          </Button>
        </div>
      </div>

      <div class="grid gap-4 sm:grid-cols-2">
        <div class="space-y-1">
          <div class="flex justify-between text-xs"><span class="text-[var(--ink-secondary)]">Worker Pool (<code>maxConcurrent</code>)</span><strong class="font-mono">{{ simConcurrent }}</strong></div>
          <Slider v-model="simConcurrentArr" :min="1" :max="6" :step="1" />
        </div>
        <div class="space-y-1">
          <div class="flex justify-between text-xs"><span class="text-[var(--ink-secondary)]">Bounded Queue (<code>queueCapacity</code>)</span><strong class="font-mono">{{ simQueueCap }}</strong></div>
          <Slider v-model="simQueueCapArr" :min="1" :max="10" :step="1" />
        </div>
      </div>

      <div class="grid grid-cols-12 items-end gap-1.5 rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40 p-4 h-36">
        <div
          v-for="row in simTrace"
          :key="row.t"
          class="flex h-full flex-col justify-end items-center gap-0.5 cursor-pointer"
          @click="stopSim(); simTick = row.t"
        >
          <div
            class="w-full rounded-t bg-amber-500 transition-all"
            :style="{ height: `${(row.rejected / 16) * 100}%` }"
            :title="`t=${row.t}: ${row.rejected} shed (503)`"
          />
          <div
            class="w-full bg-blue-500 transition-all"
            :style="{ height: `${(row.queued / 16) * 100}%` }"
            :title="`t=${row.t}: ${row.queued} queued`"
          />
          <div
            class="w-full rounded-b bg-[var(--accent-primary)] transition-all"
            :style="{ height: `${(row.completed / 16) * 100}%` }"
            :title="`t=${row.t}: ${row.completed} completed`"
          />
          <span
            class="mt-1 font-mono text-[9px]"
            :class="simTick === row.t ? 'font-bold text-[var(--ink-primary)] underline' : 'text-[var(--ink-muted)]'"
          >
            t{{ row.t }}
          </span>
        </div>
      </div>

      <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
        <div class="flex flex-wrap gap-3 tabular-nums font-mono">
          <span>t={{ currentSim.t }}</span>
          <span>arrived=<strong>{{ currentSim.arrived }}</strong></span>
          <span class="text-[var(--accent-primary)]">completed={{ currentSim.completed }}</span>
          <span class="text-blue-600 dark:text-blue-400">queued={{ currentSim.queued }}</span>
          <span class="text-amber-600 dark:text-amber-400">503_shed={{ currentSim.rejected }}</span>
        </div>
        <Badge
          :theme="currentSim.rejected > 0 ? 'amber' : currentSim.queued > 0 ? 'blue' : 'green'"
          variant="subtle"
          size="sm"
        >
          {{ currentSim.phase }}
        </Badge>
      </div>
    </section>

    <!-- Engineering Case Study Summary -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Engineering Case Study Summary</h2>
        <a
          href="https://github.com/SohamxP/chess-engine/blob/main/docs/ENGINEERING_CASE_STUDY.md"
          target="_blank"
          rel="noreferrer"
          class="inline-flex items-center gap-1 text-xs font-medium text-[var(--accent-primary)] hover:underline"
        >
          Full Case Study &amp; Reproducibility Guide
          <ExternalLink class="h-3 w-3" />
        </a>
      </div>

      <div class="grid gap-4 md:grid-cols-2">
        <div class="space-y-2">
          <h3 class="text-sm font-semibold text-[var(--ink-primary)]">Real Correctness &amp; Reporting Bugs Caught</h3>
          <ul class="list-disc space-y-1.5 pl-4 text-xs leading-relaxed text-[var(--ink-secondary)]">
            <li v-for="bug in bugFixes" :key="bug">{{ bug }}</li>
          </ul>
        </div>
        <div class="space-y-2">
          <h3 class="text-sm font-semibold text-[var(--ink-primary)]">Reproduce Locally</h3>
          <pre class="overflow-x-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)] p-3 font-mono text-[11px] leading-relaxed text-[var(--ink-primary)]"><code># Java engine &amp; API verification
mvn --batch-mode clean verify

# Rebuild canonical benchmark JSON from raw CSV/JSON
python3 scripts/bench/build_lab_datasets.py

# Vue 3 + Frappe UI frontend
cd web-vue &amp;&amp; npm ci &amp;&amp; npm test &amp;&amp; npm run build</code></pre>
        </div>
      </div>
    </section>
  </div>
</template>
