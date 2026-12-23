<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { Badge, Button, Select, TabButtons } from 'frappe-ui';
import {
  Play,
  Pause,
  ChevronLeft,
  ChevronRight,
  RotateCcw,
  ExternalLink,
} from 'lucide-vue-next';
import ChessBoard from '@/components/ChessBoard.vue';
import ProvenanceTag from '@/components/ProvenanceTag.vue';
import { labDataset, computeHeadlineEvidence } from '@/data/labData';
import {
  bitIsSet,
  computeAttackMask,
  decodeBitMove,
  encodeBitMove,
  formatHex64,
  indexToSquare,
  parseFenToBitboards,
  PIECE_CHARS,
  PIECE_LABELS,
  popcount64,
  squareToIndex,
  ZOBRIST_SEED,
} from '@/lib/bitboard';
import {
  getSearchSimulation,
  SEARCH_ALGO_OPTIONS,
  type SearchAlgoId,
} from '@/lib/searchSim';

const props = withDefaults(
  defineProps<{
    initialTab?: 'search' | 'bitboards';
  }>(),
  { initialTab: 'search' },
);

const router = useRouter();
const activeTab = ref<'search' | 'bitboards'>(props.initialTab);

watch(
  () => props.initialTab,
  (next) => {
    activeTab.value = next;
  },
);

watch(activeTab, (tab) => {
  const target = tab === 'bitboards' ? '/lab/bitboards' : '/lab/search';
  if (router.currentRoute.value.path !== target) {
    void router.replace(target);
  }
});

// ================= SEARCH SIMULATION STATE =================
const selectedAlgo = ref<SearchAlgoId>('alpha-beta');
const sim = computed(() => getSearchSimulation(selectedAlgo.value));
const stepIndex = ref(0);
const playing = ref(false);
let playTimer: number | null = null;

const currentStep = computed(() => sim.value.steps[Math.min(stepIndex.value, sim.value.steps.length - 1)]);
const headline = computed(() => computeHeadlineEvidence());
const maxAblationMs = computed(() =>
  Math.max(...labDataset.search_ablation_depth4.map((r) => r.total_ms)),
);

function stopAutoplay() {
  playing.value = false;
  if (playTimer !== null) {
    window.clearInterval(playTimer);
    playTimer = null;
  }
}

function togglePlay() {
  if (playing.value) {
    stopAutoplay();
    return;
  }
  if (stepIndex.value >= sim.value.steps.length - 1) stepIndex.value = 0;
  playing.value = true;
  playTimer = window.setInterval(() => {
    if (stepIndex.value >= sim.value.steps.length - 1) {
      stopAutoplay();
    } else {
      stepIndex.value += 1;
    }
  }, 950);
}

watch(selectedAlgo, () => {
  stopAutoplay();
  stepIndex.value = 0;
});

onUnmounted(stopAutoplay);

function nodeFill(nodeId: string): string {
  const st = currentStep.value;
  if (st.activeNodeId === nodeId) return 'var(--accent-primary)';
  if (st.prunedIds.includes(nodeId)) return '#7f1d1d22';
  if (st.pv.includes(nodeId)) return 'var(--accent-soft)';
  if (st.visitedIds.includes(nodeId)) return 'var(--surface-elevated)';
  return 'var(--surface-card)';
}

function nodeStroke(nodeId: string): string {
  const st = currentStep.value;
  if (st.activeNodeId === nodeId) return 'var(--accent-primary)';
  if (st.prunedIds.includes(nodeId)) return '#dc2626';
  if (st.pv.includes(nodeId)) return 'var(--accent-primary)';
  return 'var(--border-strong)';
}

function edgeIsPruned(childId: string): boolean {
  return currentStep.value.prunedIds.includes(childId);
}

function edgeIsPv(parentId: string, childId: string): boolean {
  const pv = currentStep.value.pv;
  const idx = pv.indexOf(parentId);
  return idx !== -1 && pv[idx + 1] === childId;
}

// ================= BITBOARD INSPECTOR STATE =================
const FEN_PRESETS = [
  { label: 'Starting Position', value: 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1' },
  { label: 'Kiwipete (Perft Stress)', value: 'r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1' },
  { label: 'Rook & Pawn Endgame', value: '8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1' },
  { label: 'Open Center Midgame', value: 'r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/2NP1N2/PPP2PPP/R1BQK2R w KQkq - 4 5' },
];

const selectedFen = ref(FEN_PRESETS[0].value);
const parsed = computed(() => parseFenToBitboards(selectedFen.value));
const maskMode = ref<string>('allOcc');
const opMode = ref<'none' | 'and' | 'or' | 'xor' | 'not' | 'andnot'>('none');
const attackPiece = ref<'N' | 'K' | 'P' | 'p' | 'B' | 'R' | 'Q'>('N');
const selectedSq = ref('e4');

const MASK_OPTIONS = [
  { label: 'Combined Occupancy (allOcc)', value: 'allOcc' },
  { label: 'White Occupancy (whiteOcc)', value: 'whiteOcc' },
  { label: 'Black Occupancy (blackOcc)', value: 'blackOcc' },
  { label: 'Attack Mask from Selected Square', value: 'attack' },
  ...PIECE_CHARS.map((ch, idx) => ({ label: `${PIECE_LABELS[idx]} (${ch}) [pieces[${idx}]]`, value: `piece:${idx}` })),
];

const primaryMask = computed<bigint>(() => {
  if (maskMode.value === 'allOcc') return parsed.value.allOcc;
  if (maskMode.value === 'whiteOcc') return parsed.value.whiteOcc;
  if (maskMode.value === 'blackOcc') return parsed.value.blackOcc;
  if (maskMode.value === 'attack') {
    return computeAttackMask(attackPiece.value, squareToIndex(selectedSq.value), parsed.value.allOcc);
  }
  const idx = Number(maskMode.value.split(':')[1]);
  return parsed.value.pieces[idx] ?? 0n;
});

const secondaryMask = computed<bigint>(() =>
  computeAttackMask(attackPiece.value, squareToIndex(selectedSq.value), parsed.value.allOcc),
);

const displayMask = computed<bigint>(() => {
  const a = primaryMask.value;
  const b = secondaryMask.value;
  switch (opMode.value) {
    case 'and': return a & b;
    case 'or': return a | b;
    case 'xor': return a ^ b;
    case 'not': return (~a) & 0xffffffffffffffffn;
    case 'andnot': return a & (~b & 0xffffffffffffffffn);
    default: return a;
  }
});

const boardHighlights = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {};
  for (let idx = 0; idx < 64; idx++) {
    const sq = indexToSquare(idx);
    if (bitIsSet(displayMask.value, idx)) {
      map[sq] = 'rgba(45, 76, 59, 0.72)';
    }
  }
  map[selectedSq.value] = 'rgba(217, 119, 6, 0.78)';
  return map;
});

const rankRows = computed(() => {
  const rows: { rank: number; bits: number[] }[] = [];
  for (let r = 0; r < 8; r++) {
    const bits: number[] = [];
    for (let c = 0; c < 8; c++) {
      bits.push(bitIsSet(displayMask.value, (r << 3) | c) ? 1 : 0);
    }
    rows.push({ rank: 8 - r, bits });
  }
  return rows;
});

// 32-bit BitMove interactive encoder
const bmFrom = ref('e2');
const bmTo = ref('e4');
const bmPiece = ref('0');
const bmCap = ref('15');
const bmPromo = ref('0');
const bmFlag = ref('4');

const encodedMove = computed(() =>
  encodeBitMove(
    squareToIndex(bmFrom.value),
    squareToIndex(bmTo.value),
    Number(bmPiece.value),
    Number(bmCap.value),
    Number(bmPromo.value),
    Number(bmFlag.value),
  ),
);
const decodedMove = computed(() => decodeBitMove(encodedMove.value));
const encodedBinary = computed(() => (encodedMove.value >>> 0).toString(2).padStart(27, '0'));
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
      <div>
        <div class="flex flex-wrap items-center gap-2">
          <Badge theme="green" variant="subtle" size="sm">Inside the Engine · Search</Badge>
          <a
            href="https://github.com/SohamxP/chess-engine/tree/main/src/main/java/com/chessengine/engine"
            target="_blank"
            rel="noreferrer"
            class="inline-flex items-center gap-1 text-xs text-[var(--accent-primary)] hover:underline"
          >
            Java engine source
            <ExternalLink class="h-3 w-3" />
          </a>
        </div>
        <h1 class="mt-2 text-2xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-3xl">
          Search Algorithms &amp; Bitboard Representation
        </h1>
      </div>

      <TabButtons
        v-model="activeTab"
        :options="[
          { label: 'Search Algorithms', value: 'search' },
          { label: '64-Bit Bitboards', value: 'bitboards' },
        ]"
      />
    </div>

    <!-- ================= SEARCH TAB ================= -->
    <div v-if="activeTab === 'search'" class="space-y-8">
      <!-- Educational Simulation -->
      <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div>
            <div class="flex flex-wrap items-center gap-2">
              <h2 class="text-lg font-semibold text-[var(--ink-primary)]">{{ sim.title }}</h2>
              <ProvenanceTag kind="simulation" label="Toy Educational Tree (Not Engine Trace)" />
            </div>
            <p class="mt-1 text-xs text-[var(--ink-secondary)]">{{ sim.summary }}</p>
          </div>
          <div class="flex flex-wrap gap-1.5">
            <Button
              v-for="opt in SEARCH_ALGO_OPTIONS"
              :key="opt.id"
              :variant="selectedAlgo === opt.id ? 'solid' : 'subtle'"
              size="sm"
              @click="selectedAlgo = opt.id"
            >
              {{ opt.label }}
            </Button>
          </div>
        </div>

        <div class="grid gap-5 lg:grid-cols-12">
          <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40 p-3 lg:col-span-8">
            <svg viewBox="0 0 720 250" class="w-full" role="img" :aria-label="`${sim.title} search tree visualization`">
              <!-- Edges -->
              <template v-for="node in sim.nodes" :key="`edges-${node.id}`">
                <line
                  v-for="childId in node.children ?? []"
                  :key="`${node.id}-${childId}`"
                  :x1="node.x"
                  :y1="node.y"
                  :x2="sim.nodes.find((n) => n.id === childId)!.x"
                  :y2="sim.nodes.find((n) => n.id === childId)!.y"
                  :stroke="edgeIsPruned(childId) ? '#dc2626' : edgeIsPv(node.id, childId) ? 'var(--accent-primary)' : 'var(--border-strong)'"
                  :stroke-width="edgeIsPv(node.id, childId) ? 3 : 1.5"
                  :stroke-dasharray="edgeIsPruned(childId) ? '5 4' : undefined"
                />
              </template>

              <!-- Nodes -->
              <g v-for="node in sim.nodes" :key="node.id">
                <rect
                  :x="node.x - 40"
                  :y="node.y - 20"
                  width="80"
                  height="40"
                  rx="8"
                  :fill="nodeFill(node.id)"
                  :stroke="nodeStroke(node.id)"
                  :stroke-width="currentStep.activeNodeId === node.id ? 2.5 : 1.5"
                />
                <text
                  :x="node.x"
                  :y="node.y - 2"
                  text-anchor="middle"
                  class="text-[11px] font-semibold"
                  :fill="currentStep.activeNodeId === node.id ? 'var(--accent-text)' : 'var(--ink-primary)'"
                >
                  {{ node.label }}
                </text>
                <text
                  :x="node.x"
                  :y="node.y + 12"
                  text-anchor="middle"
                  class="font-mono text-[9.5px]"
                  :fill="currentStep.activeNodeId === node.id ? 'var(--accent-text)' : 'var(--ink-muted)'"
                >
                  {{ currentStep.scores[node.id] ?? currentStep.bounds[node.id] ?? (currentStep.prunedIds.includes(node.id) ? 'PRUNED' : '') }}
                </text>
              </g>
            </svg>

            <div class="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-[var(--border-subtle)] pt-3">
              <div class="flex items-center gap-1.5">
                <Button variant="subtle" size="sm" aria-label="Previous step" :disabled="stepIndex === 0" @click="stopAutoplay(); stepIndex -= 1">
                  <template #icon><ChevronLeft class="h-4 w-4" /></template>
                </Button>
                <Button variant="solid" size="sm" @click="togglePlay">
                  <template #prefix>
                    <Pause v-if="playing" class="h-3.5 w-3.5" />
                    <Play v-else class="h-3.5 w-3.5" />
                  </template>
                  {{ playing ? 'Pause' : 'Step Play' }}
                </Button>
                <Button
                  variant="subtle"
                  size="sm"
                  aria-label="Next step"
                  :disabled="stepIndex >= sim.steps.length - 1"
                  @click="stopAutoplay(); stepIndex += 1"
                >
                  <template #icon><ChevronRight class="h-4 w-4" /></template>
                </Button>
                <Button variant="ghost" size="sm" aria-label="Reset simulation" @click="stopAutoplay(); stepIndex = 0">
                  <template #icon><RotateCcw class="h-3.5 w-3.5" /></template>
                </Button>
              </div>
              <span class="tabular-nums font-mono text-xs text-[var(--ink-muted)]">
                Step {{ stepIndex + 1 }} / {{ sim.steps.length }}
              </span>
            </div>
          </div>

          <div class="space-y-3 lg:col-span-4">
            <div class="rounded-lg bg-[var(--surface-elevated)] p-3 text-xs leading-relaxed text-[var(--ink-primary)]">
              {{ currentStep.note }}
            </div>
            <div class="grid grid-cols-2 gap-2 text-center">
              <div class="rounded-lg border border-[var(--border-subtle)] p-2.5">
                <div class="tabular-nums text-xl font-semibold text-[var(--ink-primary)]">{{ currentStep.visitedCount }}</div>
                <div class="text-[11px] text-[var(--ink-muted)]">Visited nodes</div>
              </div>
              <div class="rounded-lg border border-[var(--border-subtle)] p-2.5">
                <div class="tabular-nums text-xl font-semibold text-red-600 dark:text-red-400">{{ currentStep.prunedCount }}</div>
                <div class="text-[11px] text-[var(--ink-muted)]">Pruned branches</div>
              </div>
            </div>
            <div class="rounded-lg border border-[var(--border-subtle)] p-3 text-xs space-y-1">
              <div class="text-[11px] font-medium text-[var(--ink-muted)]">Current PV Path</div>
              <div class="font-mono text-[var(--ink-primary)]">{{ currentStep.pv.join(' → ') }}</div>
            </div>
          </div>
        </div>
      </section>

      <!-- Recorded Results (Strictly separate from simulation!) -->
      <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <div class="flex flex-wrap items-center gap-2">
              <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Recorded M3 Search Ablation (Depth 4, 32-Pos Corpus)</h2>
              <ProvenanceTag kind="recorded" label="Apple M4 · milestone-m3/ablation.csv" />
            </div>
            <p class="mt-1 text-xs text-[var(--ink-secondary)]">
              Audit correction: {{ labDataset.m10_audit.aggregation_correction }}
            </p>
          </div>
        </div>

        <div class="space-y-2">
          <div
            v-for="row in labDataset.search_ablation_depth4"
            :key="row.config"
            class="grid items-center gap-2 rounded-lg border border-[var(--border-subtle)] px-3 py-2 text-xs sm:grid-cols-12"
            :class="row.config === 'plus_see' ? 'bg-red-50/40 dark:bg-red-950/20' : row.config === 'full_lazy_qsee' ? 'bg-[var(--accent-soft)]/60' : ''"
          >
            <div class="font-mono font-medium text-[var(--ink-primary)] sm:col-span-3">
              {{ row.config }}
              <Badge v-if="row.config === 'plus_see'" theme="red" variant="subtle" size="sm" class="ml-1">Rejected</Badge>
              <Badge v-if="row.config === 'full_lazy_qsee'" theme="green" variant="subtle" size="sm" class="ml-1">Selected</Badge>
            </div>
            <div class="sm:col-span-5">
              <div class="h-2.5 w-full overflow-hidden rounded-full bg-[var(--surface-muted)]">
                <div
                  class="h-full rounded-full"
                  :class="row.config === 'plus_see' ? 'bg-red-500' : 'bg-[var(--accent-primary)]'"
                  :style="{ width: `${(row.total_ms / maxAblationMs) * 100}%` }"
                />
              </div>
            </div>
            <div class="tabular-nums text-right font-mono sm:col-span-2">{{ row.total_ms.toFixed(2) }} ms</div>
            <div class="tabular-nums text-right text-[var(--ink-muted)] sm:col-span-2">{{ row.total_nodes.toLocaleString() }} n · EBF {{ row.ebf_ratio.toFixed(2) }}</div>
          </div>
        </div>

        <!-- M10 3-Fork Summary -->
        <div class="overflow-x-auto rounded-lg border border-[var(--border-subtle)]">
          <table class="w-full text-left text-xs">
            <thead class="bg-[var(--surface-elevated)] text-[var(--ink-muted)]">
              <tr>
                <th class="px-3 py-2">Revision (3-Fork Alternating, d4)</th>
                <th class="px-3 py-2 text-right">Median Case p50</th>
                <th class="px-3 py-2 text-right">p95 Case</th>
                <th class="px-3 py-2 text-right">Total Sum (32 pos)</th>
                <th class="px-3 py-2 text-right">Alloc / Node</th>
                <th class="px-3 py-2 text-right">NPS</th>
              </tr>
            </thead>
            <tbody class="tabular-nums font-mono">
              <tr class="border-t border-[var(--border-subtle)]">
                <td class="px-3 py-2 font-sans text-[var(--ink-primary)]">c8ee578 (origin/main baseline)</td>
                <td class="px-3 py-2 text-right">{{ headline.orig.medianCaseMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.orig.p95CaseMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.orig.totalSumMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.orig.bytesPerNode.toFixed(2) }} B/n</td>
                <td class="px-3 py-2 text-right">{{ Math.round(headline.orig.nps).toLocaleString() }}</td>
              </tr>
              <tr class="border-t border-[var(--border-subtle)]">
                <td class="px-3 py-2 font-sans text-[var(--ink-primary)]">final (BASELINE eval)</td>
                <td class="px-3 py-2 text-right">{{ headline.base.medianCaseMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.base.p95CaseMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.base.totalSumMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.base.bytesPerNode.toFixed(2) }} B/n</td>
                <td class="px-3 py-2 text-right">{{ Math.round(headline.base.nps).toLocaleString() }}</td>
              </tr>
              <tr class="border-t border-[var(--border-subtle)] bg-[var(--accent-soft)]/50 font-semibold">
                <td class="px-3 py-2 font-sans text-[var(--ink-primary)]">final (TAPERED eval)</td>
                <td class="px-3 py-2 text-right">{{ headline.tap.medianCaseMs.toFixed(3) }} ms ({{ headline.medianSpeedupX.toFixed(1) }}×)</td>
                <td class="px-3 py-2 text-right">{{ headline.tap.p95CaseMs.toFixed(3) }} ms</td>
                <td class="px-3 py-2 text-right">{{ headline.tap.totalSumMs.toFixed(3) }} ms ({{ headline.totalSpeedupX.toFixed(1) }}×)</td>
                <td class="px-3 py-2 text-right">{{ headline.tap.bytesPerNode.toFixed(2) }} B/n</td>
                <td class="px-3 py-2 text-right">{{ Math.round(headline.tap.nps).toLocaleString() }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>

    <!-- ================= BITBOARD TAB ================= -->
    <div v-else class="space-y-8">
      <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-5">
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Interactive 64-Bit Bitboard Inspector</h2>
            <p class="mt-1 text-xs text-[var(--ink-secondary)]">
              Matches Java <code class="font-mono">BitboardPosition</code> exact square convention:
              <code class="font-mono">sq = (row &lt;&lt; 3) | col</code> (<code class="font-mono">0 = a8</code>, <code class="font-mono">63 = h1</code>).
            </p>
          </div>
          <Badge theme="green" variant="subtle" size="sm">Exact Java Convention</Badge>
        </div>

        <div class="grid gap-6 lg:grid-cols-12">
          <div class="mx-auto w-full max-w-[420px] space-y-2 lg:col-span-5">
            <ChessBoard
              :fen="selectedFen"
              :interactive="false"
              :allow-any-square-click="true"
              :highlights="boardHighlights"
              aria-label="Bitboard inspector board"
              @square-click="selectedSq = $event"
            />
            <p class="text-center text-xs text-[var(--ink-muted)]">
              Click any square · Selected: <strong class="font-mono text-[var(--ink-primary)]">{{ selectedSq }}</strong>
              (idx <strong class="font-mono text-[var(--ink-primary)]">{{ squareToIndex(selectedSq) }}</strong>)
            </p>
          </div>

          <div class="space-y-4 lg:col-span-7">
            <div class="grid gap-3 sm:grid-cols-2">
              <div class="space-y-1">
                <label class="text-xs font-medium text-[var(--ink-secondary)]">Position preset</label>
                <Select aria-label="Position preset" v-model="selectedFen" :options="FEN_PRESETS" />
              </div>
              <div class="space-y-1">
                <label class="block text-xs font-medium text-[var(--ink-secondary)]">Bitboard layer (Operand A)</label>
                <Select aria-label="Bitboard layer (Operand A)" v-model="maskMode" :options="MASK_OPTIONS" />
              </div>
              <div class="space-y-1">
                <label class="text-xs font-medium text-[var(--ink-secondary)]">Attack piece (Operand B from {{ selectedSq }})</label>
                <Select
                  v-model="attackPiece"
                  :options="[
                    { label: 'Knight (N)', value: 'N' },
                    { label: 'King (K)', value: 'K' },
                    { label: 'White Pawn (P)', value: 'P' },
                    { label: 'Black Pawn (p)', value: 'p' },
                    { label: 'Bishop (B)', value: 'B' },
                    { label: 'Rook (R)', value: 'R' },
                    { label: 'Queen (Q)', value: 'Q' },
                  ]"
                />
              </div>
              <div class="space-y-1">
                <label class="text-xs font-medium text-[var(--ink-secondary)]">Bitwise operator</label>
                <Select aria-label="Bitwise operator"
                  v-model="opMode"
                  :options="[
                    { label: 'Show A only', value: 'none' },
                    { label: 'A & B (AND)', value: 'and' },
                    { label: 'A | B (OR)', value: 'or' },
                    { label: 'A ^ B (XOR)', value: 'xor' },
                    { label: '~A (NOT)', value: 'not' },
                    { label: 'A & ~B (AND NOT)', value: 'andnot' },
                  ]"
                />
              </div>
            </div>

            <!-- Readouts -->
            <div class="grid gap-2 sm:grid-cols-2">
              <div class="rounded-lg bg-[var(--surface-elevated)] p-3 font-mono text-xs">
                <div class="text-[10px] uppercase text-[var(--ink-muted)]">Result 64-bit hex (popcount={{ popcount64(displayMask) }})</div>
                <div class="mt-0.5 font-semibold text-[var(--ink-primary)]">{{ formatHex64(displayMask) }}</div>
              </div>
              <div class="rounded-lg bg-[var(--surface-elevated)] p-3 font-mono text-xs">
                <div class="text-[10px] uppercase text-[var(--ink-muted)]">Java Zobrist Hash (SplitMix64 · {{ `0x${ZOBRIST_SEED.toString(16).toUpperCase()}` }})</div>
                <div class="mt-0.5 font-semibold text-[var(--ink-primary)]">{{ formatHex64(parsed.zobristHash) }}</div>
              </div>
            </div>

            <!-- 8x8 bit matrix -->
            <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/50 p-3">
              <div class="mb-2 text-[11px] font-medium text-[var(--ink-muted)]">8×8 Bit Matrix (bit index 0..63, row-major from rank 8)</div>
              <div class="grid gap-0.5 font-mono text-xs">
                <div v-for="r in rankRows" :key="r.rank" class="flex items-center gap-1">
                  <span class="w-4 text-[10px] text-[var(--ink-muted)]">{{ r.rank }}</span>
                  <span
                    v-for="(bit, c) in r.bits"
                    :key="c"
                    class="inline-flex h-5 w-5 items-center justify-center rounded text-[11px]"
                    :class="bit ? 'bg-[var(--accent-primary)] font-semibold text-[var(--accent-text)]' : 'bg-[var(--surface-card)] text-[var(--ink-muted)]'"
                  >
                    {{ bit }}
                  </span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <!-- 32-bit BitMove Encoder -->
      <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-3">
        <h2 class="text-base font-semibold text-[var(--ink-primary)]">32-Bit <code class="font-mono">BitMove</code> Encoding (Zero Allocation)</h2>
        <div class="grid gap-3 sm:grid-cols-3 lg:grid-cols-6">
          <div><label class="text-[11px] text-[var(--ink-muted)]">From</label><Select aria-label="From" v-model="bmFrom" :options="['e2', 'e4', 'g1', 'e1', 'd7', 'a8'].map((s) => ({ label: `${s} (${squareToIndex(s)})`, value: s }))" /></div>
          <div><label class="text-[11px] text-[var(--ink-muted)]">To</label><Select aria-label="To" v-model="bmTo" :options="['e4', 'e5', 'f3', 'g1', 'd8', 'b8'].map((s) => ({ label: `${s} (${squareToIndex(s)})`, value: s }))" /></div>
          <div><label class="text-[11px] text-[var(--ink-muted)]">Piece (0..11)</label><Select aria-label="Piece (0..11)" v-model="bmPiece" :options="PIECE_CHARS.slice(0, 6).map((c, i) => ({ label: `${i} (${c})`, value: String(i) }))" /></div>
          <div><label class="text-[11px] text-[var(--ink-muted)]">Captured</label><Select aria-label="Captured" v-model="bmCap" :options="[{ label: '15 (None)', value: '15' }, { label: '6 (p)', value: '6' }, { label: '7 (n)', value: '7' }, { label: '10 (q)', value: '10' }]" /></div>
          <div><label class="text-[11px] text-[var(--ink-muted)]">Promo</label><Select aria-label="Promo" v-model="bmPromo" :options="[{ label: '0 (None)', value: '0' }, { label: '1 (N)', value: '1' }, { label: '2 (B)', value: '2' }, { label: '3 (R)', value: '3' }, { label: '4 (Q)', value: '4' }]" /></div>
          <div><label class="text-[11px] text-[var(--ink-muted)]">Flags</label><Select aria-label="Flags" v-model="bmFlag" :options="[{ label: '0 (Quiet)', value: '0' }, { label: '1 (EP)', value: '1' }, { label: '2 (Castle)', value: '2' }, { label: '4 (Double)', value: '4' }, { label: '8 (Capture)', value: '8' }]" /></div>
        </div>
        <div class="overflow-x-auto rounded-lg bg-[var(--surface-elevated)] p-3 font-mono text-xs space-y-1">
          <div><span class="text-[var(--ink-muted)]">Packed int32:</span> <strong>0x{{ (encodedMove >>> 0).toString(16).toUpperCase().padStart(8, '0') }}</strong> ({{ encodedMove }})</div>
          <div><span class="text-[var(--ink-muted)]">Bits 26..0:</span> {{ encodedBinary }}</div>
          <div class="text-[11px] text-[var(--ink-secondary)]">
            decoded → from={{ decodedMove.from }} ({{ indexToSquare(decodedMove.from) }}), to={{ decodedMove.to }} ({{ indexToSquare(decodedMove.to) }}),
            piece={{ decodedMove.piece }}, captured={{ decodedMove.captured }}, promo={{ decodedMove.promo }}, flags={{ decodedMove.flags }}
          </div>
        </div>
      </section>

      <!-- Perft & python-chess Differential -->
      <section class="grid gap-4 lg:grid-cols-3">
        <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 lg:col-span-2 space-y-3">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h2 class="text-base font-semibold text-[var(--ink-primary)]">Recorded Perft: M1 char[][] vs M2b Bitboards</h2>
            <ProvenanceTag kind="recorded" label="milestone-m2/bitboard_bench.csv" />
          </div>
          <div class="overflow-x-auto">
            <table class="w-full text-left text-xs tabular-nums font-mono">
              <thead class="text-[var(--ink-muted)]">
                <tr>
                  <th class="py-1.5 pr-3 font-sans">Position</th>
                  <th class="py-1.5 px-2 text-right">Nodes</th>
                  <th class="py-1.5 px-2 text-right">M1 ms</th>
                  <th class="py-1.5 px-2 text-right">M2b ms</th>
                  <th class="py-1.5 px-2 text-right">M2b NPS</th>
                  <th class="py-1.5 pl-2 text-right">M2b Alloc</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="r in labDataset.perft_comparison" :key="`${r.id}-${r.depth}`" class="border-t border-[var(--border-subtle)]">
                  <td class="py-1.5 pr-3 font-sans text-[var(--ink-primary)]">{{ r.id }} d{{ r.depth }}</td>
                  <td class="py-1.5 px-2 text-right">{{ r.nodes.toLocaleString() }}</td>
                  <td class="py-1.5 px-2 text-right text-[var(--ink-muted)]">{{ r.m1_ms ? r.m1_ms.toFixed(1) : '—' }}</td>
                  <td class="py-1.5 px-2 text-right font-semibold">{{ r.m2b_ms.toFixed(2) }}</td>
                  <td class="py-1.5 px-2 text-right text-[var(--accent-primary)]">{{ (r.m2b_nps / 1e6).toFixed(1) }}M</td>
                  <td class="py-1.5 pl-2 text-right">{{ r.m2b_alloc_bytes.toLocaleString() }} B</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-3">
          <ProvenanceTag kind="recorded" label="Independent Oracle" />
          <h2 class="text-base font-semibold text-[var(--ink-primary)]">python-chess Differential</h2>
          <div class="tabular-nums text-3xl font-semibold text-[var(--accent-primary)]">
            {{ labDataset.m10_audit.python_chess_differential.positions_checked.toLocaleString() }} / {{ labDataset.m10_audit.python_chess_differential.positions_checked.toLocaleString() }}
          </div>
          <dl class="space-y-1 text-xs">
            <div class="flex justify-between"><dt class="text-[var(--ink-muted)]">Reference</dt><dd class="font-mono">{{ labDataset.m10_audit.python_chess_differential.reference }}</dd></div>
            <div class="flex justify-between"><dt class="text-[var(--ink-muted)]">Seed</dt><dd class="font-mono">{{ labDataset.m10_audit.python_chess_differential.seed }}</dd></div>
            <div class="flex justify-between"><dt class="text-[var(--ink-muted)]">Mismatches</dt><dd class="font-mono text-emerald-600 dark:text-emerald-400">{{ labDataset.m10_audit.python_chess_differential.mismatches }}</dd></div>
            <div class="flex justify-between"><dt class="text-[var(--ink-muted)]">EP / Promo / Castle</dt><dd class="font-mono">{{ labDataset.m10_audit.python_chess_differential.en_passant_positions }} / {{ labDataset.m10_audit.python_chess_differential.promotion_positions }} / {{ labDataset.m10_audit.python_chess_differential.castling_positions }}</dd></div>
          </dl>
        </div>
      </section>
    </div>
  </div>
</template>
