<script setup lang="ts">
import { computed, ref } from 'vue';
import { Badge, Button, TabButtons } from 'frappe-ui';
import { ChevronLeft, ChevronRight, RotateCcw, ExternalLink, ShieldAlert, ShieldCheck } from 'lucide-vue-next';
import ProvenanceTag from '@/components/ProvenanceTag.vue';
import { computeHeadlineEvidence, labDataset } from '@/data/labData';

const h = computed(() => computeHeadlineEvidence());
const raceMode = ref<'xor' | 'stamped'>('xor');
const raceStep = ref(0);

const xorSteps = [
  {
    title: 'Initial empty slot',
    t1: 'Idle',
    t2: 'Idle',
    reader: 'Idle',
    slotKey: '0x0000',
    slotData: '0x0000',
    state: 'clean',
    note: 'Slot i holds zeros. Two threads (W1, W2) are about to store colliding positions (key_1, d_1) and (key_2, d_2) into the same index i.',
  },
  {
    title: 'W1 writes key XOR data',
    t1: 'keys[i] = key_1 ^ d_1',
    t2: 'Preparing write…',
    reader: 'Idle',
    slotKey: 'key_1 ^ d_1',
    slotData: '0x0000',
    state: 'mid',
    note: 'Without mutual exclusion, W1 updates keys[i] first, before updating data[i].',
  },
  {
    title: 'W2 preempts and writes BOTH words',
    t1: 'STALLED before data[i]',
    t2: 'keys[i] = key_2 ^ d_2; data[i] = d_2',
    reader: 'Idle',
    slotKey: 'key_2 ^ d_2',
    slotData: 'd_2',
    state: 'mid',
    note: 'W2 completes its entire store cleanly while W1 is paused by the OS scheduler.',
  },
  {
    title: 'W1 resumes and overwrites data[i] ONLY',
    t1: 'data[i] = d_1  (DONE!)',
    t2: 'Done',
    reader: 'Idle',
    slotKey: 'key_2 ^ d_2',
    slotData: 'd_1  ← MISMATCH!',
    state: 'corrupt',
    note: 'Permanently corrupted resting state! Neither word is currently being written, yet keys[i] came from W2 and data[i] came from W1.',
  },
  {
    title: 'Later reader gets FALSE colliding hit',
    t1: 'Done',
    t2: 'Done',
    reader: "probe(K') where K' = key_2 ^ d_2 ^ d_1",
    slotKey: 'key_2 ^ d_2',
    slotData: 'd_1  (CORRUPT HIT)',
    state: 'corrupt',
    note: "Even after writes stop, a completely different position K' = (key_2 ^ d_2) ^ d_1 matches keys[i] ^ data[i] and returns W1's wrong move/bound!",
  },
];

const stampedSteps = [
  {
    title: 'Initial empty slot (1,024 stripes)',
    t1: 'Idle',
    t2: 'Idle',
    reader: 'Idle',
    stamp: 'v=10 (even = unlocked)',
    slotKey: '0x0000',
    slotData: '0x0000',
    state: 'clean',
    note: 'Stripe s = i & 1023 protects slot i. Full 64-bit key is stored directly (no XOR folding needed).',
  },
  {
    title: 'W1 acquires stripe writeLock',
    t1: 'stamp = writeLock(s) → v=11 (odd)',
    t2: 'Blocks until W1 unlocks',
    reader: 'tryOptimisticRead() → 0 (safe miss)',
    stamp: 'v=11 (odd = writing)',
    slotKey: 'key_1',
    slotData: 'd_1',
    state: 'mid',
    note: 'W2 cannot interleave because writers are strictly mutually excluded on stripe s. Concurrent readers immediately see odd stamp and return 0L (safe miss).',
  },
  {
    title: 'W1 releases stripe writeLock',
    t1: 'unlockWrite(11) → v=12 (even)',
    t2: 'Can now acquire v=13',
    reader: 'Ready for wait-free read',
    stamp: 'v=12 (even)',
    slotKey: 'key_1',
    slotData: 'd_1  (CONSISTENT)',
    state: 'clean',
    note: 'Both key_1 and d_1 are published atomically relative to validated readers via StampedLock’s 56-bit monotonic stamp (prevents realistic ABA).',
  },
  {
    title: 'Reader executes wait-free optimistic probe',
    t1: 'Idle',
    t2: 'Acquires v=13 later',
    reader: 'tryOptimisticRead()=12; read d,k; validate(12)=true!',
    stamp: 'v=12 (even)',
    slotKey: 'key_1',
    slotData: 'd_1  (VERIFIED)',
    state: 'safe',
    note: 'validate(12) performs a load-load fence and confirms no write started or finished during the read. If a write raced, probe returns 0L (safe miss). Zero allocation.',
  },
];

const activeSteps = computed(() => (raceMode.value === 'xor' ? xorSteps : stampedSteps));
const currentRaceStep = computed(() => activeSteps.value[Math.min(raceStep.value, activeSteps.value.length - 1)]);
const currentStamp = computed(() => ('stamp' in currentRaceStep.value ? (currentRaceStep.value as { stamp?: string }).stamp ?? null : null));

function switchRaceMode(mode: 'xor' | 'stamped') {
  raceMode.value = mode;
  raceStep.value = 0;
}

const maxTtMs = computed(() => Math.max(...labDataset.jvm_memory_m4.tt_sweep.map((r) => r.total_ms)));

const bitLayout = [
  { bits: '63', field: 'unused', desc: '1 bit', color: 'bg-zinc-400/30' },
  { bits: '55..62', field: 'age', desc: '8 bits (0..255)', color: 'bg-purple-500/25' },
  { bits: '53..54', field: 'bound', desc: '2 bits (EXACT/LOWER/UPPER)', color: 'bg-amber-500/25' },
  { bits: '46..52', field: 'depth', desc: '7 bits (0..127)', color: 'bg-blue-500/25' },
  { bits: '27..45', field: 'score', desc: '19 bits (biased +200,000)', color: 'bg-emerald-500/25' },
  { bits: '0..26', field: 'bestMove', desc: '27 bits (matches BitMove)', color: 'bg-[var(--accent-soft)]' },
];

// Recorded XOR vs StampedLock scaling (from docs/benchmarks/milestone-m10/tt_*_scaling.csv)
const ttConcurrencyComparison = [
  { threads: '1t (d8)', xorNps: '5.86M', stampedNps: '6.30M', delta: '+7.5%', note: 'Single-thread d4 also improved 0.449 → 0.388 ms' },
  { threads: '2t (d8)', xorNps: '11.71M', stampedNps: '11.92M', delta: '+1.8%', note: 'Optimistic read path stays wait-free' },
  { threads: '4t (d8)', xorNps: '21.73M', stampedNps: '21.59M', delta: '-0.7%', note: 'Negligible contention across 1,024 stripes' },
  { threads: '8t (d8)', xorNps: '28.33M', stampedNps: '26.53M', delta: '-6.4%', note: 'Accepted trade-off: correctness over peak 8t NPS' },
];
</script>

<template>
  <div class="space-y-8">
    <div class="space-y-2">
      <div class="flex flex-wrap items-center gap-2">
        <Badge theme="green" variant="subtle" size="sm">Engineering Lab · F6</Badge>
        <ProvenanceTag kind="recorded" label="Apple M4 · JFR + M4/M10 Benchmarks" />
        <a
          href="https://github.com/SohamxP/chess-engine/blob/main/src/main/java/com/chessengine/engine/TranspositionTable.java"
          target="_blank"
          rel="noreferrer"
          class="inline-flex items-center gap-1 text-xs text-[var(--accent-primary)] hover:underline"
        >
          TranspositionTable.java
          <ExternalLink class="h-3 w-3" />
        </a>
      </div>
      <h1 class="text-2xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-3xl">
        JVM Memory Engineering &amp; Transposition Table Lab
      </h1>
      <p class="max-w-3xl text-sm text-[var(--ink-secondary)]">
        How eliminating per-node allocations erased GC pauses, how 16-byte primitive packing fits L2/L3 cache,
        and why the M10 JMM audit replaced lockless two-word XOR with 1,024-stripe <code class="font-mono">StampedLock</code>.
      </p>
    </div>

    <!-- M4 JFR Allocation & GC Cards -->
    <section class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="text-xs text-[var(--ink-muted)]">M4 Alloc / Node (7.27M nodes)</div>
        <div class="mt-1 tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">
          {{ labDataset.jvm_memory_m4.before_alloc_bytes_per_node }} → {{ labDataset.jvm_memory_m4.after_alloc_bytes_per_node }} B
        </div>
        <div class="mt-1 text-xs font-medium text-emerald-600 dark:text-emerald-400">
          {{ h.m4ReductionPct.toFixed(2) }}% reduction (zero-alloc SEE)
        </div>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="text-xs text-[var(--ink-muted)]">M4 GC Pauses (7.27M nodes)</div>
        <div class="mt-1 tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">
          {{ labDataset.jvm_memory_m4.before_gc_pauses }} → {{ labDataset.jvm_memory_m4.after_gc_pauses }}
        </div>
        <div class="mt-1 text-xs text-[var(--ink-secondary)]">5.12 ms pause time → 0.00 ms</div>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="text-xs text-[var(--ink-muted)]">M10 Baseline → Final (d4 corpus)</div>
        <div class="mt-1 tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">
          {{ Math.round(h.orig.bytesPerNode).toLocaleString() }} → {{ h.tap.bytesPerNode.toFixed(2) }} B/n
        </div>
        <div class="mt-1 text-xs text-[var(--ink-secondary)]">GC pauses: {{ h.orig.gcCount }} → {{ h.tap.gcCount }}</div>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="text-xs text-[var(--ink-muted)]">Sustained M4 Search Throughput</div>
        <div class="mt-1 tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">
          {{ (labDataset.jvm_memory_m4.before_nps / 1e6).toFixed(2) }}M → {{ (labDataset.jvm_memory_m4.after_nps / 1e6).toFixed(2) }}M
        </div>
        <div class="mt-1 text-xs text-[var(--accent-primary)]">+20.2% NPS after SEE buffer reuse</div>
      </div>
    </section>

    <!-- JFR Finding & SEE Fix -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-3">
      <h2 class="text-lg font-semibold text-[var(--ink-primary)]">JFR Profiling Finding: The Hidden 92.6% Allocator</h2>
      <p class="text-xs leading-relaxed text-[var(--ink-secondary)]">
        After moving to 64-bit bitboards and primitive undo stacks (M2b–M3), Java Flight Recorder (<code class="font-mono">settings=profile</code>)
        revealed that a single <code class="font-mono">int[] gain = new int[32]</code> inside
        <code class="font-mono">StaticExchangeEvaluator.see()</code> accounted for <strong>92.6% (432.7 MB)</strong> of all remaining search allocations.
        Passing a reusable thread-local <code class="font-mono">int[32]</code> buffer dropped search-loop <code class="font-mono">com.chessengine</code>
        allocation samples in JFR to <strong>zero</strong> (only startup <code class="font-mono">TranspositionTable.&lt;init&gt;</code> remained).
      </p>
      <div class="grid gap-3 pt-1 md:grid-cols-2">
        <div class="rounded-lg border border-red-300/60 bg-red-50/40 p-3 dark:border-red-800/50 dark:bg-red-950/20">
          <div class="text-xs font-semibold text-red-700 dark:text-red-300">Rejected in M3: Eager SEE in scoreMoves()</div>
          <p class="mt-1 text-xs text-[var(--ink-secondary)]">
            Computing SEE on every pseudo-legal capture cut nodes only <strong>4.1%</strong> (225,918 → 216,576) while
            <strong>slowing depth-4 search +68.8%</strong> (27.17 → 45.87 ms). Replaced with MVV-LVA ordering + lazy Q-SEE pruning.
          </p>
        </div>
        <div class="rounded-lg border border-emerald-300/60 bg-emerald-50/40 p-3 dark:border-emerald-800/50 dark:bg-emerald-950/20">
          <div class="text-xs font-semibold text-emerald-700 dark:text-emerald-300">Depth-6 Multi-Fork Consistency (M4)</div>
          <p class="mt-1 text-xs text-[var(--ink-secondary)]">
            Across 3 independent JVM forks × 5 warmups × 10 trials (466K nodes, <code class="font-mono">-Xmx2g</code>):
            <span class="font-mono">{{ labDataset.jvm_memory_m4.depth6_forks.map((f) => `${f.p50_ms.toFixed(2)} ms`).join(' / ') }}</span>,
            with <strong>0 GC pauses</strong> on every fork.
          </p>
        </div>
      </div>
    </section>

    <!-- Interactive Concurrency Audit Visualizer -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-lg font-semibold text-[var(--ink-primary)]">
              Concurrency Audit: Two-Word XOR Race vs Striped StampedLock
            </h2>
            <ProvenanceTag kind="simulation" label="Deterministic Interleaving Trace" />
          </div>
          <p class="mt-1 text-xs text-[var(--ink-secondary)]">
            The final implementation is <strong>NOT fully lock-free</strong> — writers acquire a stripe <code class="font-mono">writeLock()</code>
            (1,024 stripes) while readers stay wait-free via <code class="font-mono">tryOptimisticRead()</code> + <code class="font-mono">validate()</code>.
          </p>
        </div>
        <TabButtons
          :model-value="raceMode"
          :buttons="[
            { label: 'Unsafe XOR (Rejected)', value: 'xor' },
            { label: 'Striped StampedLock (Final)', value: 'stamped' },
          ]"
          @update:model-value="switchRaceMode($event as 'xor' | 'stamped')"
        />
      </div>

      <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40 p-4 space-y-4">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <ShieldAlert v-if="raceMode === 'xor' && currentRaceStep.state === 'corrupt'" class="h-5 w-5 text-red-600 dark:text-red-400" />
            <ShieldCheck v-else-if="raceMode === 'stamped'" class="h-5 w-5 text-emerald-600 dark:text-emerald-400" />
            <h3 class="text-sm font-semibold text-[var(--ink-primary)]">{{ currentRaceStep.title }}</h3>
          </div>
          <span class="tabular-nums font-mono text-xs text-[var(--ink-muted)]">Step {{ raceStep + 1 }} / {{ activeSteps.length }}</span>
        </div>

        <div class="grid gap-3 md:grid-cols-4">
          <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-card)] p-3 text-xs">
            <div class="font-semibold text-[var(--ink-muted)]">Writer 1</div>
            <div class="mt-1 font-mono text-[var(--ink-primary)]">{{ currentRaceStep.t1 }}</div>
          </div>
          <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-card)] p-3 text-xs">
            <div class="font-semibold text-[var(--ink-muted)]">Writer 2</div>
            <div class="mt-1 font-mono text-[var(--ink-primary)]">{{ currentRaceStep.t2 }}</div>
          </div>
          <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-card)] p-3 text-xs">
            <div class="font-semibold text-[var(--ink-muted)]">Reader probe()</div>
            <div class="mt-1 font-mono text-[var(--ink-primary)]">{{ currentRaceStep.reader }}</div>
          </div>
          <div
            class="rounded-lg border p-3 font-mono text-xs"
            :class="
              currentRaceStep.state === 'corrupt'
                ? 'border-red-500 bg-red-50/70 text-red-900 dark:bg-red-950/40 dark:text-red-200'
                : currentRaceStep.state === 'safe'
                  ? 'border-emerald-500 bg-emerald-50/70 text-emerald-900 dark:bg-emerald-950/40 dark:text-emerald-200'
                  : 'border-[var(--border-subtle)] bg-[var(--surface-card)] text-[var(--ink-primary)]'
            "
          >
            <div class="font-sans font-semibold opacity-75">Slot i Memory</div>
            <div class="mt-1">keys[i]: <strong>{{ currentRaceStep.slotKey }}</strong></div>
            <div>data[i]: <strong>{{ currentRaceStep.slotData }}</strong></div>
            <div v-if="currentStamp" class="mt-0.5 text-[10px] opacity-80">
              {{ currentStamp }}
            </div>
          </div>
        </div>

        <p class="text-xs leading-relaxed text-[var(--ink-secondary)]">{{ currentRaceStep.note }}</p>

        <div class="flex items-center gap-2">
          <Button variant="subtle" size="sm" aria-label="Previous step" :disabled="raceStep === 0" @click="raceStep -= 1">
            <template #icon><ChevronLeft class="h-4 w-4" /></template>
          </Button>
          <Button
            variant="solid"
            size="sm"
            :disabled="raceStep >= activeSteps.length - 1"
            @click="raceStep += 1"
          >
            Next step
            <template #suffix><ChevronRight class="h-3.5 w-3.5" /></template>
          </Button>
          <Button variant="ghost" size="sm" aria-label="Reset trace" @click="raceStep = 0">
            <template #icon><RotateCcw class="h-4 w-4" /></template>
          </Button>
        </div>
      </div>

      <!-- Recorded throughput trade-off table -->
      <div class="overflow-x-auto rounded-lg border border-[var(--border-subtle)]">
        <table class="w-full text-left text-xs tabular-nums">
          <thead class="bg-[var(--surface-elevated)] text-[var(--ink-muted)]">
            <tr>
              <th class="px-3 py-2">Workload (Apple M4)</th>
              <th class="px-3 py-2 text-right">Unsafe XOR NPS</th>
              <th class="px-3 py-2 text-right">Striped StampedLock NPS</th>
              <th class="px-3 py-2 text-right">Delta</th>
              <th class="px-3 py-2">Audit Rationale</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in ttConcurrencyComparison" :key="r.threads" class="border-t border-[var(--border-subtle)]">
              <td class="px-3 py-2 font-mono text-[var(--ink-primary)]">{{ r.threads }}</td>
              <td class="px-3 py-2 text-right font-mono">{{ r.xorNps }}</td>
              <td class="px-3 py-2 text-right font-mono font-semibold">{{ r.stampedNps }}</td>
              <td class="px-3 py-2 text-right font-mono">{{ r.delta }}</td>
              <td class="px-3 py-2 text-[var(--ink-secondary)]">{{ r.note }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="text-[11px] text-[var(--ink-muted)]">
        Source: <code class="font-mono">docs/benchmarks/milestone-m10/tt_xor_before_scaling.csv</code> &amp;
        <code class="font-mono">tt_stamped_after_scaling.csv</code>.
      </p>
    </section>

    <!-- Entry Packing + TT Size Sweep -->
    <section class="grid gap-5 lg:grid-cols-12">
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4 lg:col-span-5">
        <h2 class="text-base font-semibold text-[var(--ink-primary)]">16-Byte Entry Packing</h2>
        <p class="text-xs text-[var(--ink-secondary)]">
          Flat primitive arrays <code class="font-mono">long[] keys</code> (64-bit full Zobrist hash) +
          <code class="font-mono">long[] data</code> (packed 64-bit payload). Zero object headers, zero GC tracing overhead.
        </p>
        <div class="space-y-1.5">
          <div
            v-for="b in bitLayout"
            :key="b.bits"
            class="flex items-center justify-between rounded-md px-3 py-2 text-xs"
            :class="b.color"
          >
            <span class="font-mono font-semibold text-[var(--ink-primary)]">bits {{ b.bits }} · {{ b.field }}</span>
            <span class="text-[11px] text-[var(--ink-secondary)]">{{ b.desc }}</span>
          </div>
        </div>
        <p class="text-[11px] text-[var(--ink-muted)]">
          Note: API defaults lowered per-worker TT from 4 MiB → 1 MiB (4× faster <code class="font-mono">clear()</code> per request for strict cross-game isolation).
        </p>
      </div>

      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4 lg:col-span-7">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-base font-semibold text-[var(--ink-primary)]">TT Memory Budget Sweep (1–64 MiB, 909K Nodes)</h2>
          <ProvenanceTag kind="recorded" label="milestone-m4/tt_sizes_after.csv" />
        </div>
        <div class="space-y-2">
          <div
            v-for="row in labDataset.jvm_memory_m4.tt_sweep"
            :key="row.tt_mib"
            class="grid items-center gap-2 rounded-lg border border-[var(--border-subtle)] px-3 py-2 text-xs sm:grid-cols-12"
            :class="row.tt_mib === 2 || row.tt_mib === 4 ? 'bg-[var(--accent-soft)]/50' : ''"
          >
            <div class="font-mono font-semibold sm:col-span-2">{{ row.tt_mib }} MiB</div>
            <div class="sm:col-span-4">
              <div class="h-2 w-full overflow-hidden rounded-full bg-[var(--surface-muted)]">
                <div class="h-full rounded-full bg-[var(--accent-primary)]" :style="{ width: `${(row.total_ms / maxTtMs) * 100}%` }" />
              </div>
            </div>
            <div class="tabular-nums text-right font-mono sm:col-span-2">{{ row.total_ms.toFixed(1) }} ms</div>
            <div class="tabular-nums text-right font-mono text-[var(--ink-secondary)] sm:col-span-2">{{ row.fill_pct.toFixed(1) }}% fill</div>
            <div class="tabular-nums text-right font-mono text-[var(--ink-muted)] sm:col-span-2">{{ (row.hit_rate * 100).toFixed(1) }}% hit</div>
          </div>
        </div>
        <p class="text-[11px] text-[var(--ink-muted)]">
          Replacement policy compares generation age, depth, and bound type. Mate scores are normalized by ply on store/probe so distance-to-mate stays accurate across transpositions.
        </p>
      </div>
    </section>
  </div>
</template>
