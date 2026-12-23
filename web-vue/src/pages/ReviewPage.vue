<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRoute, useRouter, RouterLink } from 'vue-router';
import { Alert, Badge, Button, Divider, Progress } from 'frappe-ui';
import {
  ArrowLeft,
  Play,
  Square,
  Download,
  Target,
  SkipBack,
  ChevronLeft,
  ChevronRight,
  SkipForward,
  Microscope,
  FlipVertical2,
  History,
} from 'lucide-vue-next';
import { Chess } from 'chess.js';
import ChessBoard from '@/components/ChessBoard.vue';
import PlayerStrip from '@/components/PlayerStrip.vue';
import EvalBar from '@/components/EvalBar.vue';
import StatusCard from '@/components/StatusCard.vue';
import { api } from '@/lib/api';
import { downloadPgn, type ArchivedGame } from '@/lib/archive';
import { analyzeGame, REVIEW_CONFIRM_DEPTH, REVIEW_DEPTH, type AnalysisProgress } from '@/lib/analysis';
import { frameAtPly, resultScore, type GameState } from '@/lib/chess';
import { loadGameLibrary } from '@/lib/gameLibrary';
import { makePracticeCards, readPracticeCards, writePracticeCards } from '@/lib/practice';
import {
  analysisSummary,
  buildReviewedMoves,
  formatEvaluation,
  numericEvaluation,
  uciToSan,
  type PositionEvaluation,
} from '@/lib/review';

const route = useRoute();
const router = useRouter();

const loading = ref(true);
const loadError = ref<string | null>(null);
const savedGames = ref<ArchivedGame[]>([]);
const activeItem = ref<ArchivedGame | null>(null);
const game = ref<GameState | null>(null);
const ply = ref(0);
const whiteAtBottom = ref(true);

const positions = ref<PositionEvaluation[]>([]);
const totalPositions = ref(0);
const running = ref(false);
const analysisError = ref<string | null>(null);
const progress = ref<AnalysisProgress | undefined>(undefined);
const deckMessage = ref<string | null>(null);

let abortController: AbortController | null = null;
let analysisSeq = 0;

const count = computed(() => game.value?.moveHistory.length ?? 0);
const frame = computed(() => (game.value ? frameAtPly(game.value, ply.value) : null));
const currentEval = computed(() => positions.value[ply.value]);

const reviewed = computed(() =>
  game.value && positions.value.length ? buildReviewedMoves(game.value.moveHistory, positions.value) : [],
);
const selectedReview = computed(() => reviewed.value.find((m) => m.move.ply === ply.value));
const summary = computed(() =>
  game.value ? analysisSummary(reviewed.value, game.value.humanWhite) : { blunders: 0, mistakes: 0, inaccuracies: 0 },
);
const misses = computed(() =>
  game.value
    ? reviewed.value.filter(
        (item) =>
          item.move.white === game.value!.humanWhite &&
          ['Blunder', 'Mistake', 'Inaccuracy'].includes(item.grade),
      )
    : [],
);

const beforeFen = computed(() =>
  game.value && selectedReview.value
    ? frameAtPly(game.value, selectedReview.value.move.ply - 1).fen
    : game.value?.initialFen ?? '',
);
const betterSan = computed(() =>
  selectedReview.value?.betterMove && beforeFen.value
    ? uciToSan(beforeFen.value, selectedReview.value.betterMove)
    : null,
);

const preview = ref(false);
watch([ply, game], () => { preview.value = false; });
const alternativeLine = computed(() => {
  const bestUci = selectedReview.value?.betterMove;
  if (!bestUci || !beforeFen.value) return null;
  try {
    const probe = new Chess(beforeFen.value);
    const m = probe.move({
      from: bestUci.slice(0, 2),
      to: bestUci.slice(2, 4),
      ...(bestUci.length === 5 ? { promotion: bestUci[4] } : {}),
    });
    return m ? probe.fen() : null;
  } catch {
    return null;
  }
});

const positionDepth = computed(() => {
  if (!positions.value.length) return REVIEW_DEPTH;
  if (ply.value > 0 && ply.value < positions.value.length) {
    return Math.min(positions.value[ply.value - 1]?.depth ?? 0, positions.value[ply.value]?.depth ?? 0);
  }
  return positions.value[0]?.depth ?? REVIEW_DEPTH;
});

function fullMoveAt(movePly: number): number {
  if (!game.value) return Math.ceil(movePly / 2);
  const before = frameAtPly(game.value, movePly - 1).fen;
  const num = Number(before.split(' ')[5]);
  return Number.isInteger(num) && num > 0 ? num : Math.ceil(movePly / 2);
}

const moveRows = computed(() => {
  if (!game.value) return [];
  const rows: { num: number; white?: (typeof game.value.moveHistory)[number]; black?: (typeof game.value.moveHistory)[number] }[] = [];
  for (const move of game.value.moveHistory) {
    const num = fullMoveAt(move.ply);
    let row = rows.find((r) => r.num === num);
    if (!row) {
      row = { num };
      rows.push(row);
    }
    if (move.white) row.white = move;
    else row.black = move;
  }
  return rows;
});

const graphPath = computed(() => {
  if (!positions.value.length || !totalPositions.value) return '';
  const pts = positions.value
    .map((val, idx) => {
      const score = numericEvaluation(val);
      if (score === null) return null;
      return {
        x: 8 + (304 * idx) / Math.max(1, totalPositions.value - 1),
        y: 50 - Math.atan(score / 260) * 27,
      };
    })
    .filter((p): p is { x: number; y: number } => p !== null);
  return pts.map((p, i) => `${i ? 'L' : 'M'}${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' ');
});

const progressPct = computed(() => {
  if (!totalPositions.value) return 0;
  const done = progress.value?.scanned ?? positions.value.length;
  return Math.round((done / totalPositions.value) * 100);
});

function gradeBadgeTheme(grade: string): 'green' | 'blue' | 'amber' | 'red' | 'gray' {
  switch (grade) {
    case 'Best':
      return 'green';
    case 'Good':
      return 'blue';
    case 'Inaccuracy':
      return 'amber';
    case 'Mistake':
    case 'Blunder':
      return 'red';
    default:
      return 'gray';
  }
}

function stopAnalysis() {
  abortController?.abort();
  abortController = null;
  analysisSeq += 1;
  running.value = false;
}

async function runAnalysis() {
  if (!game.value || !count.value || running.value) return;
  stopAnalysis();
  const seq = analysisSeq;
  const controller = new AbortController();
  abortController = controller;
  running.value = true;
  analysisError.value = null;
  deckMessage.value = null;
  totalPositions.value = count.value + 1;

  try {
    const result = await analyzeGame(
      game.value,
      controller.signal,
      (partial, total, prog) => {
        if (seq !== analysisSeq) return;
        positions.value = partial;
        totalPositions.value = total;
        progress.value = prog;
      },
    );
    if (seq !== analysisSeq) return;
    positions.value = result;
  } catch (err) {
    if (seq !== analysisSeq || controller.signal.aborted) return;
    analysisError.value = err instanceof Error ? err.message : 'Stockfish analysis failed.';
  } finally {
    if (seq === analysisSeq) {
      running.value = false;
      abortController = null;
    }
  }
}

function buildPracticeDeck() {
  if (!game.value || !positions.value.length) return;
  const current = readPracticeCards();
  const { cards, added } = makePracticeCards(game.value, positions.value, current);
  if (writePracticeCards(cards)) {
    deckMessage.value = added
      ? `Added ${added} confirmed decision${added === 1 ? '' : 's'} to Practice.`
      : 'No new confirmed decisions needed — existing cards kept.';
  } else {
    deckMessage.value = 'Could not save to Practice. Browser storage may be full or blocked.';
  }
}

function exportPgn() {
  if (!game.value) return;
  downloadPgn(game.value, activeItem.value?.savedAt ?? new Date().toISOString(), activeItem.value?.source);
}

function selectPly(next: number) {
  ply.value = Math.max(0, Math.min(count.value, next));
}

function handleKeydown(event: KeyboardEvent) {
  const target = event.target as HTMLElement | null;
  if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return;
  if (!game.value) return;
  if (event.key === 'ArrowLeft') {
    event.preventDefault();
    selectPly(ply.value - 1);
  } else if (event.key === 'ArrowRight') {
    event.preventDefault();
    selectPly(ply.value + 1);
  } else if (event.key === 'Home') {
    event.preventDefault();
    selectPly(0);
  } else if (event.key === 'End') {
    event.preventDefault();
    selectPly(count.value);
  }
}

async function loadTarget() {
  stopAnalysis();
  loading.value = true;
  loadError.value = null;
  positions.value = [];
  totalPositions.value = 0;
  progress.value = undefined;
  analysisError.value = null;
  deckMessage.value = null;
  activeItem.value = null;
  game.value = null;

  try {
    const library = await loadGameLibrary().catch(() => []);
    savedGames.value = library;
    const paramId = typeof route.params.id === 'string' && route.params.id ? route.params.id : null;
    const requestedPly = Number(route.query.ply);

    if (paramId) {
      const archived = library.find((item) => item.id === paramId);
      if (archived) {
        activeItem.value = archived;
        game.value = archived.game;
      } else {
        try {
          game.value = await api.get(paramId);
        } catch {
          loadError.value = 'This game was not found in your local library or active server sessions.';
        }
      }
    } else if (library.length > 0) {
      activeItem.value = library[0];
      game.value = library[0].game;
    }

    if (game.value) {
      whiteAtBottom.value = game.value.humanWhite;
      ply.value = Number.isInteger(requestedPly) && requestedPly >= 0
        ? Math.min(game.value.moveHistory.length, requestedPly)
        : game.value.moveHistory.length;
    }
  } finally {
    loading.value = false;
  }
}

function handleGraphClick(event: MouseEvent) {
  if (!totalPositions.value) return;
  const svg = event.currentTarget as SVGSVGElement;
  const matrix = svg.getScreenCTM();
  if (!matrix) return;
  const point = new DOMPoint(event.clientX, event.clientY).matrixTransform(matrix.inverse());
  const relX = (point.x - 8) / 304;
  const idx = Math.round(relX * (totalPositions.value - 1));
  selectPly(Math.max(0, Math.min(positions.value.length - 1, idx)));
}

watch(() => route.params.id, () => void loadTarget());

onMounted(() => {
  window.addEventListener('keydown', handleKeydown);
  void loadTarget();
});

onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown);
  stopAnalysis();
});
</script>

<template>
  <div class="space-y-5">
    <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-end">
      <div>
        <div class="flex flex-wrap items-center gap-2">
          <Button variant="ghost" size="sm" @click="router.back()">
            <template #prefix><ArrowLeft class="h-4 w-4" /></template>
            Back
          </Button>
          <Badge theme="blue" variant="subtle" size="sm">
            <Microscope class="mr-1 inline h-3 w-3" />
            Stockfish 19 Lite
          </Badge>
        </div>
        <h1 class="mt-2 text-2xl font-bold leading-tight tracking-tight text-[var(--ink-primary)] sm:text-[1.875rem]">
          Game Review
        </h1>
        <p class="mt-1 text-sm text-[var(--ink-secondary)]">
          Explore the moves and practice missed opportunities.
        </p>
      </div>

      <div v-if="game" class="flex flex-wrap items-center gap-2">
        <Button variant="subtle" size="sm" @click="whiteAtBottom = !whiteAtBottom">
          <template #prefix><FlipVertical2 class="h-4 w-4" /></template>
          Flip
        </Button>
        <Button variant="subtle" size="sm" @click="exportPgn">
          <template #prefix><Download class="h-4 w-4" /></template>
          Download PGN
        </Button>
        <RouterLink to="/games">
          <Button variant="outline" size="sm">
            <template #prefix><History class="h-4 w-4" /></template>
            My Games
          </Button>
        </RouterLink>
      </div>
    </div>

    <StatusCard
      v-if="loading"
      kind="loading"
      title="Loading game for review"
      description="Checking your local IndexedDB library and active sessions."
    />

    <StatusCard
      v-else-if="loadError"
      kind="error"
      title="Could not open game"
      :description="loadError"
    >
      <template #actions>
        <RouterLink to="/games"><Button variant="solid">Open My Games</Button></RouterLink>
        <RouterLink to="/play"><Button variant="subtle">Play a game</Button></RouterLink>
      </template>
    </StatusCard>

    <StatusCard
      v-else-if="!game"
      kind="empty"
      title="No saved games to review yet"
      description="Play against the PlySense Java engine or import a PGN from Chess.com or Lichess in My Games."
    >
      <template #actions>
        <RouterLink to="/play"><Button variant="solid">Play a game</Button></RouterLink>
        <RouterLink to="/games"><Button variant="subtle">Import PGN</Button></RouterLink>
      </template>
    </StatusCard>

    <div v-else class="grid items-start gap-6 lg:grid-cols-12">
      <!-- Board + Eval Bar -->
      <section class="mx-auto w-full max-w-[640px] space-y-2.5 lg:col-span-7" aria-label="Review board">
        <PlayerStrip
          :game="game"
          :role="whiteAtBottom === game.humanWhite ? 'computer' : 'human'"
          :ply="ply"
          :label="activeItem?.source ? (game.humanWhite ? activeItem.source.black : activeItem.source.white) : undefined"
        />

        <div
          v-if="preview"
          role="status"
          class="rounded-lg border border-[var(--accent-primary)]/40 bg-[var(--accent-soft)] px-3 py-2 text-xs font-medium text-[var(--ink-primary)]"
        >
          Previewing suggested move · <strong class="font-mono">{{ betterSan }}</strong> (saved game unchanged)
        </div>
        <div class="flex flex-col gap-2 sm:flex-row sm:items-stretch">
          <EvalBar :evaluation="currentEval" :white-at-bottom="whiteAtBottom" />
          <div class="min-w-0 flex-1">

            <ChessBoard
              :fen="preview && alternativeLine ? alternativeLine : frame!.fen"
              :last-move="preview ? null : frame!.lastMove"
              :in-check="!preview && frame!.inCheck"
              :white-at-bottom="whiteAtBottom"
              :interactive="false"
              aria-label="Game review board"
            />
          </div>
        </div>

        <PlayerStrip
          :game="game"
          :role="whiteAtBottom === game.humanWhite ? 'human' : 'computer'"
          :ply="ply"
          :label="activeItem?.source ? (game.humanWhite ? activeItem.source.white : activeItem.source.black) : undefined"
        />

        <nav
          aria-label="Review playback controls"
          class="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-card)] px-3 py-2"
        >
          <div class="flex items-center gap-1">
            <Button variant="ghost" size="sm" aria-label="First position" :disabled="ply === 0" @click="selectPly(0)">
              <template #icon><SkipBack class="h-4 w-4" /></template>
            </Button>
            <Button variant="ghost" size="sm" aria-label="Previous move" :disabled="ply === 0" @click="selectPly(ply - 1)">
              <template #icon><ChevronLeft class="h-4 w-4" /></template>
            </Button>
          </div>
          <span class="tabular-nums text-xs font-medium text-[var(--ink-secondary)]" aria-live="polite">
            {{ ply === 0 ? 'Starting position' : `Move ${ply} of ${count}` }}
          </span>
          <div class="flex items-center gap-1">
            <Button variant="ghost" size="sm" aria-label="Next move" :disabled="ply >= count" @click="selectPly(ply + 1)">
              <template #icon><ChevronRight class="h-4 w-4" /></template>
            </Button>
            <Button variant="ghost" size="sm" aria-label="Last position" :disabled="ply >= count" @click="selectPly(count)">
              <template #icon><SkipForward class="h-4 w-4" /></template>
            </Button>
          </div>
        </nav>

        <p class="text-center text-xs text-[var(--ink-muted)]">
          Use ← → Home End keys or click any move / graph point to jump. Result:
          <strong class="text-[var(--ink-primary)]">{{ resultScore(game) ?? 'In progress' }}</strong>
        </p>
      </section>

      <!-- Sidebar -->
      <aside class="space-y-4 lg:col-span-5" aria-label="Review insights and controls">
        <!-- Analysis Runner -->
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4 space-y-3">
          <div class="flex items-center justify-between gap-2">
            <h2 class="text-sm font-semibold text-[var(--ink-primary)]">Evaluation</h2>
            <span class="font-mono text-[11px] text-[var(--ink-muted)]">d{{ REVIEW_DEPTH }} → d{{ REVIEW_CONFIRM_DEPTH }}</span>
          </div>

          <div class="flex flex-wrap gap-2">
            <Button v-if="running" variant="subtle" size="md" @click="stopAnalysis">
              <template #prefix><Square class="h-3.5 w-3.5" /></template>
              Stop analysis
            </Button>
            <Button v-else variant="solid" size="md" :disabled="!count" @click="runAnalysis">
              <template #prefix><Play class="h-3.5 w-3.5" /></template>
              {{
                analysisError
                  ? 'Resume analysis'
                  : (progress?.pending ?? 0) > 0
                    ? 'Continue verification'
                    : positions.length
                      ? 'Analyze again (cached)'
                      : 'Analyze game'
              }}
            </Button>
            <Button
              v-if="positions.length && !running && misses.length"
              variant="outline"
              size="sm"
              @click="buildPracticeDeck"
            >
              <template #prefix><Target class="h-3.5 w-3.5" /></template>
              Build practice deck
            </Button>
          </div>

          <div v-if="running" class="space-y-1.5">
            <Progress :value="progressPct" size="sm" />
            <p class="text-xs text-[var(--ink-secondary)]" role="status">
              <template v-if="progress?.phase === 'verify'">
                Verifying {{ progress.verified }} of {{ progress.suspects }} suspicious moves at depth {{ REVIEW_CONFIRM_DEPTH }}…
              </template>
              <template v-else>
                Scanning {{ progress?.scanned ?? positions.length }} of {{ totalPositions }} positions…
              </template>
            </p>
          </div>

          <Alert v-if="analysisError" theme="red" variant="subtle" title="Analysis stopped" :description="analysisError" />
          <p v-if="deckMessage" role="status" class="rounded-lg bg-[var(--accent-soft)] px-3 py-2 text-xs text-[var(--ink-primary)]">
            {{ deckMessage }}
            <RouterLink to="/practice" class="ml-1 font-medium text-[var(--accent-primary)] underline">Open Practice</RouterLink>
          </p>

          <p v-if="(progress?.cached ?? 0) > 0" class="text-xs text-[var(--ink-muted)]">
            Reused {{ progress?.cached }} cached browser evaluations.
          </p>

          <div v-if="positions.length" class="space-y-3 pt-1">
            <div class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/50 p-2.5">
              <div class="mb-1 flex items-center justify-between text-xs">
                <span class="text-[var(--ink-muted)]">Evaluation over time</span>
                <strong class="tabular-nums font-mono text-[var(--ink-primary)]">{{ formatEvaluation(currentEval) }}</strong>
              </div>
              <svg
                viewBox="0 0 320 100"
                class="h-24 w-full cursor-pointer"
                role="img"
                aria-label="Evaluation graph; higher favors White"
                @click="handleGraphClick"
              >
                <line x1="8" x2="312" y1="50" y2="50" stroke="var(--border-strong)" stroke-dasharray="3 4" />
                <path :d="graphPath" stroke="var(--accent-primary)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" fill="none" />
                <line
                  v-if="ply < positions.length && totalPositions > 1"
                  :x1="8 + (304 * ply) / Math.max(1, totalPositions - 1)"
                  :x2="8 + (304 * ply) / Math.max(1, totalPositions - 1)"
                  y1="4"
                  y2="96"
                  stroke="var(--ink-muted)"
                  stroke-dasharray="3 3"
                />
              </svg>
            </div>

            <div class="grid grid-cols-3 gap-2 text-center">
              <div class="rounded-lg bg-[var(--surface-elevated)] py-2">
                <div class="tabular-nums text-lg font-semibold text-red-600 dark:text-red-400">{{ summary.blunders }}</div>
                <div class="text-[11px] text-[var(--ink-muted)]">Blunders</div>
              </div>
              <div class="rounded-lg bg-[var(--surface-elevated)] py-2">
                <div class="tabular-nums text-lg font-semibold text-amber-600 dark:text-amber-400">{{ summary.mistakes }}</div>
                <div class="text-[11px] text-[var(--ink-muted)]">Mistakes</div>
              </div>
              <div class="rounded-lg bg-[var(--surface-elevated)] py-2">
                <div class="tabular-nums text-lg font-semibold text-blue-600 dark:text-blue-400">{{ summary.inaccuracies }}</div>
                <div class="text-[11px] text-[var(--ink-muted)]">Inaccuracies</div>
              </div>
            </div>
          </div>

          <p class="text-[11px] leading-relaxed text-[var(--ink-muted)]">
            Engine:
            <a href="https://github.com/nmrugg/stockfish.js" target="_blank" rel="noreferrer" class="underline">Stockfish.js</a>
            (GPLv3).
          </p>
        </section>

        <!-- Selected Move Feedback -->
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
          <div class="flex items-center justify-between gap-2">
            <h2 class="text-sm font-semibold text-[var(--ink-primary)]">Move Feedback</h2>
            <span class="font-mono text-[11px] text-[var(--ink-muted)]">Depth {{ positionDepth }}</span>
          </div>

          <div v-if="ply === 0" class="mt-2 text-xs text-[var(--ink-secondary)]">
            Starting position — select any move in the notation list to inspect its evaluation and alternative.
          </div>
          <div v-else class="mt-2.5 space-y-2">
            <div class="flex items-center gap-2">
              <strong class="font-mono text-base text-[var(--ink-primary)]">
                {{ fullMoveAt(ply) }}{{ game.moveHistory[ply - 1].white ? '. ' : '… ' }}{{ game.moveHistory[ply - 1].san }}
              </strong>
              <Badge v-if="selectedReview" :theme="gradeBadgeTheme(selectedReview.grade)" variant="subtle" size="sm">
                {{ selectedReview.grade }}
              </Badge>
            </div>

            <template v-if="selectedReview">
              <p class="text-xs leading-relaxed text-[var(--ink-secondary)]">
                <template v-if="selectedReview.grade === 'Best'">Matches Stockfish’s preferred continuation.</template>
                <template v-else-if="selectedReview.grade === 'Good'">No major error detected at this depth.</template>
                <template v-else-if="selectedReview.grade === 'Unrated'">
                  {{
                    selectedReview.pendingVerification
                      ? 'Possible error flagged at quick depth; deeper confirmation pending.'
                      : 'Insufficient comparable score depth to grade reliably.'
                  }}
                </template>
                <template v-else>Stockfish found a stronger alternative.</template>
              </p>

              <div v-if="betterSan || alternativeLine" class="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-[var(--surface-elevated)] px-3 py-2 text-xs">
                <span>
                  Suggested best move:
                  <strong class="ml-1 font-mono text-[var(--ink-primary)]">{{ betterSan }}</strong>
                </span>
                <Button v-if="alternativeLine" variant="subtle" size="sm" @click="preview = !preview">{{ preview ? 'Return to game' : 'Preview alternative' }}</Button>
              </div>

              <p v-if="selectedReview.lossCp !== null && selectedReview.grade !== 'Best'" class="text-xs text-[var(--ink-muted)]">
                Estimated eval loss: <strong class="tabular-nums">{{ (selectedReview.lossCp / 100).toFixed(2) }}</strong> pawns.
              </p>
            </template>
            <p v-else class="text-xs text-[var(--ink-muted)]">{{ running ? 'Evaluating this position…' : 'Analyze the game to evaluate this move.' }}</p>
          </div>
        </section>

        <!-- Move Notation -->
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
          <div class="flex items-center justify-between">
            <h2 class="text-sm font-semibold text-[var(--ink-primary)]">Moves</h2>
            <span class="tabular-nums text-xs text-[var(--ink-muted)]">{{ count }} plies</span>
          </div>
          <div class="mt-2.5 max-h-[240px] overflow-y-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40">
            <table class="w-full text-left text-xs">
              <tbody>
                <tr v-for="row in moveRows" :key="row.num" class="border-b border-[var(--border-subtle)]/50 last:border-b-0">
                  <td class="tabular-nums w-9 px-2 py-1 text-[var(--ink-muted)]">{{ row.num }}.</td>
                  <td class="w-1/2 px-1 py-1">
                    <button
                      v-if="row.white"
                      type="button"
                      class="flex w-full items-center justify-between rounded px-2 py-1 font-mono"
                      :class="
                        ply === row.white.ply
                          ? 'bg-[var(--accent-primary)] font-semibold text-[var(--accent-text)]'
                          : 'text-[var(--ink-primary)] hover:bg-[var(--surface-muted)]'
                      "
                      @click="selectPly(row.white.ply)"
                    >
                      <span>{{ row.white.san }}</span>
                      <span
                        v-if="reviewed.find((r) => r.move.ply === row.white!.ply)?.grade"
                        class="text-[10px] opacity-80"
                      >
                        {{
                          { Best: '★', Good: '', Inaccuracy: '?!', Mistake: '?', Blunder: '??', Unrated: '' }[
                            reviewed.find((r) => r.move.ply === row.white!.ply)!.grade
                          ]
                        }}
                      </span>
                    </button>
                  </td>
                  <td class="w-1/2 px-1 py-1">
                    <button
                      v-if="row.black"
                      type="button"
                      class="flex w-full items-center justify-between rounded px-2 py-1 font-mono"
                      :class="
                        ply === row.black.ply
                          ? 'bg-[var(--accent-primary)] font-semibold text-[var(--accent-text)]'
                          : 'text-[var(--ink-primary)] hover:bg-[var(--surface-muted)]'
                      "
                      @click="selectPly(row.black.ply)"
                    >
                      <span>{{ row.black.san }}</span>
                      <span
                        v-if="reviewed.find((r) => r.move.ply === row.black!.ply)?.grade"
                        class="text-[10px] opacity-80"
                      >
                        {{
                          { Best: '★', Good: '', Inaccuracy: '?!', Mistake: '?', Blunder: '??', Unrated: '' }[
                            reviewed.find((r) => r.move.ply === row.black!.ply)!.grade
                          ]
                        }}
                      </span>
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <Divider v-if="savedGames.length > 1" />
        <div v-if="savedGames.length > 1" class="text-xs text-[var(--ink-muted)]">
          Showing 1 of {{ savedGames.length }} saved games.
          <RouterLink to="/games" class="font-medium text-[var(--accent-primary)] hover:underline">Switch game</RouterLink>
        </div>
      </aside>
    </div>
  </div>
</template>
