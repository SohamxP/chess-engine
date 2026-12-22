<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { Alert, Badge, Button, Dialog, Divider, Select, Tooltip } from 'frappe-ui';
import {
  RotateCcw,
  Flag,
  Handshake,
  Download,
  Copy,
  Check,
  FlipVertical2,
  Plus,
  Microscope,
  SkipBack,
  ChevronLeft,
  ChevronRight,
  SkipForward,
  Cpu,
  XCircle,
  RefreshCw,
} from 'lucide-vue-next';
import ChessBoard from '@/components/ChessBoard.vue';
import PlayerStrip from '@/components/PlayerStrip.vue';
import StatusCard from '@/components/StatusCard.vue';
import { useGameSession } from '@/composables/useGameSession';
import { resultScore, statusLabel } from '@/lib/chess';

const router = useRouter();
const session = useGameSession();

const newGameOpen = ref(false);
const resignOpen = ref(false);
const selectedSide = ref<'white' | 'black'>('white');
const selectedDepth = ref('2');
const copiedFen = ref(false);
const historyContainer = ref<HTMLElement | null>(null);

const depthOptions = [
  { label: 'Easy (Depth 1)', value: '1' },
  { label: 'Medium (Depth 2)', value: '2' },
  { label: 'Hard (Depth 3)', value: '3' },
];

const sideOptions = [
  { label: 'Play as White', value: 'white' },
  { label: 'Play as Black', value: 'black' },
];

const moveRows = computed(() => {
  const g = session.game.value;
  if (!g) return [];
  const rows: { num: number; white?: (typeof g.moveHistory)[number]; black?: (typeof g.moveHistory)[number] }[] = [];
  for (const m of g.moveHistory) {
    const num = Math.ceil(m.ply / 2);
    let row = rows.find((r) => r.num === num);
    if (!row) {
      row = { num };
      rows.push(row);
    }
    if (m.white) row.white = m;
    else row.black = m;
  }
  return rows;
});

const activePly = computed(() => {
  const g = session.game.value;
  if (!g) return 0;
  return session.reviewPly.value === null ? g.moveHistory.length : session.reviewPly.value;
});

const gameScore = computed(() => (session.game.value ? resultScore(session.game.value) : null));
const currentStatus = computed(() => (session.game.value ? statusLabel(session.game.value) : ''));

const scoreText = computed(() => {
  const cp = session.game.value?.aiStats?.scoreCentipawns;
  if (cp === undefined || cp === null) return '—';
  const pawns = cp / 100;
  return `${pawns >= 0 ? '+' : ''}${pawns.toFixed(2)}`;
});

watch(
  () => session.game.value?.moveHistory.length,
  () => {
    if (session.reviewPly.value === null && historyContainer.value) {
      requestAnimationFrame(() => {
        if (historyContainer.value) {
          historyContainer.value.scrollTop = historyContainer.value.scrollHeight;
        }
      });
    }
  },
);

function handleKeydown(event: KeyboardEvent) {
  const target = event.target as HTMLElement | null;
  if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return;
  if (!session.game.value) return;
  if (event.key === 'ArrowLeft') {
    event.preventDefault();
    session.stepPly(-1);
  } else if (event.key === 'ArrowRight') {
    event.preventDefault();
    session.stepPly(1);
  } else if (event.key === 'Home') {
    event.preventDefault();
    session.selectPly(0);
  } else if (event.key === 'End') {
    event.preventDefault();
    session.selectPly(null);
  }
}

async function confirmNewGame() {
  newGameOpen.value = false;
  await session.startGame(selectedSide.value === 'white', Number(selectedDepth.value));
}

async function confirmResign() {
  resignOpen.value = false;
  await session.resign();
}

async function copyFen() {
  const fen = session.currentFrame.value?.fen;
  if (!fen) return;
  try {
    await navigator.clipboard.writeText(fen);
    copiedFen.value = true;
    window.setTimeout(() => {
      copiedFen.value = false;
    }, 1800);
  } catch {
    // Clipboard blocked
  }
}

function openReview() {
  if (!session.game.value) return;
  void router.push(`/review/${encodeURIComponent(session.game.value.id)}`);
}

onMounted(() => {
  window.addEventListener('keydown', handleKeydown);
  void session.restoreOrStart(Number(selectedDepth.value));
});

onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown);
});
</script>

<template>
  <div class="space-y-5">
    <!-- Header -->
    <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-end">
      <div>
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-2xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-3xl">Play</h1>
          <Badge theme="green" variant="subtle" size="sm">
            <Cpu class="mr-1 inline h-3 w-3" />
            PlySense Java Engine
          </Badge>
        </div>
        <p class="mt-1 text-sm text-[var(--ink-secondary)]">
          Server-authoritative bitboard engine with legal move validation. Never substituted with Stockfish.
        </p>
      </div>

      <div class="flex flex-wrap items-center gap-2">
        <Tooltip text="Flip board orientation">
          <Button variant="subtle" size="sm" aria-label="Flip board" @click="session.flipBoard">
            <template #prefix><FlipVertical2 class="h-4 w-4" /></template>
            Flip
          </Button>
        </Tooltip>
        <Button variant="subtle" size="sm" :disabled="!session.game.value" @click="session.exportPgn">
          <template #prefix><Download class="h-4 w-4" /></template>
          PGN
        </Button>
        <Button variant="outline" size="sm" :disabled="!session.game.value" @click="openReview">
          <template #prefix><Microscope class="h-4 w-4" /></template>
          Review game
        </Button>
        <Button
          variant="solid"
          size="sm"
          @click="
            selectedSide = session.game.value?.humanWhite === false ? 'black' : 'white';
            selectedDepth = String(session.game.value?.depth ?? 2);
            newGameOpen = true;
          "
        >
          <template #prefix><Plus class="h-4 w-4" /></template>
          New game
        </Button>
      </div>
    </div>

    <!-- Error / Capacity / Notice Alerts -->
    <Alert
      v-if="session.error.value"
      :theme="session.errorKind.value === 'capacity' ? 'amber' : 'red'"
      variant="subtle"
      :title="
        session.errorKind.value === 'capacity'
          ? 'Search queue busy (HTTP 503)'
          : 'Unable to reach or apply action'
      "
      :description="session.error.value"
    >
      <template #actions>
        <div class="flex flex-wrap gap-2">
          <Button
            v-if="session.canRetryAi.value"
            variant="solid"
            size="sm"
            @click="session.retryAi"
          >
            <template #prefix><RefreshCw class="h-3.5 w-3.5" /></template>
            Retry Java engine move{{ session.retryAfter.value ? ` (~${session.retryAfter.value}s)` : '' }}
          </Button>
          <Button
            variant="subtle"
            size="sm"
            @click="session.startGame(selectedSide === 'white', Number(selectedDepth))"
          >
            Start new game
          </Button>
          <Button variant="ghost" size="sm" @click="session.clearFeedback">Dismiss</Button>
        </div>
      </template>
    </Alert>

    <div
      v-else-if="session.notice.value"
      role="status"
      class="flex items-center justify-between rounded-lg border border-[var(--border-subtle)] bg-[var(--accent-soft)] px-4 py-2.5 text-sm text-[var(--ink-primary)]"
    >
      <span>{{ session.notice.value }}</span>
      <Button variant="ghost" size="sm" @click="session.clearFeedback">Dismiss</Button>
    </div>

    <!-- Initial Loading / Offline fallback -->
    <StatusCard
      v-if="session.loading.value && !session.game.value"
      kind="loading"
      title="Starting PlySense Java engine session"
      description="Connecting to the Spring Boot API and initializing an isolated bitboard game."
    />

    <StatusCard
      v-else-if="!session.game.value"
      kind="error"
      title="No active game session"
      description="Start a new game once the PlySense Java API is reachable."
    >
      <template #actions>
        <Button variant="solid" @click="session.startGame(true, 2)">Retry connection</Button>
      </template>
    </StatusCard>

    <!-- Main Workspace -->
    <div v-else class="grid items-start gap-6 lg:grid-cols-12">
      <!-- Board column -->
      <section class="mx-auto w-full max-w-[600px] space-y-2.5 lg:col-span-7" aria-label="Chessboard workspace">
        <PlayerStrip
          :game="session.game.value"
          :role="session.whiteAtBottom.value === session.game.value.humanWhite ? 'computer' : 'human'"
          :ply="activePly"
          :thinking="
            session.thinking.value &&
            session.whiteAtBottom.value === session.game.value.humanWhite
          "
        />

        <ChessBoard
          :fen="session.currentFrame.value!.fen"
          :last-move="session.currentFrame.value!.lastMove"
          :in-check="session.currentFrame.value!.inCheck"
          :legal-moves="session.game.value.legalMoves"
          :white-at-bottom="session.whiteAtBottom.value"
          :human-white="session.game.value.humanWhite"
          :interactive="session.canMove.value"
          :busy="session.busy.value || session.thinking.value"
          :motion="session.motion.value"
          @move="session.submitMove"
        />

        <PlayerStrip
          :game="session.game.value"
          :role="session.whiteAtBottom.value === session.game.value.humanWhite ? 'human' : 'computer'"
          :ply="activePly"
          :thinking="
            session.thinking.value &&
            session.whiteAtBottom.value !== session.game.value.humanWhite
          "
        />

        <!-- History playback bar -->
        <nav
          aria-label="Move navigation"
          class="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-card)] px-3 py-2"
        >
          <div class="flex items-center gap-1">
            <Button
              variant="ghost"
              size="sm"
              aria-label="First position"
              :disabled="activePly === 0"
              @click="session.selectPly(0)"
            >
              <template #icon><SkipBack class="h-4 w-4" /></template>
            </Button>
            <Button
              variant="ghost"
              size="sm"
              aria-label="Previous move"
              :disabled="activePly === 0"
              @click="session.stepPly(-1)"
            >
              <template #icon><ChevronLeft class="h-4 w-4" /></template>
            </Button>
          </div>

          <span class="tabular-nums text-xs font-medium text-[var(--ink-secondary)]" aria-live="polite">
            <template v-if="session.reviewPly.value === null">
              Live · Move {{ session.game.value.moveHistory.length }}
            </template>
            <template v-else>
              Viewing {{ activePly }} / {{ session.game.value.moveHistory.length }}
            </template>
          </span>

          <div class="flex items-center gap-1">
            <Button
              variant="ghost"
              size="sm"
              aria-label="Next move"
              :disabled="activePly >= session.game.value.moveHistory.length"
              @click="session.stepPly(1)"
            >
              <template #icon><ChevronRight class="h-4 w-4" /></template>
            </Button>
            <Button
              variant="ghost"
              size="sm"
              aria-label="Latest position"
              :disabled="session.reviewPly.value === null"
              @click="session.selectPly(null)"
            >
              <template #icon><SkipForward class="h-4 w-4" /></template>
            </Button>
          </div>
        </nav>

        <div
          v-if="session.reviewPly.value !== null"
          class="flex items-center justify-between rounded-lg border border-amber-300/60 bg-amber-50/70 px-3 py-2 text-xs text-amber-900 dark:border-amber-700/50 dark:bg-amber-950/40 dark:text-amber-200"
        >
          <span>Inspecting past position (board locked).</span>
          <Button variant="subtle" size="sm" @click="session.selectPly(null)">Return to live game</Button>
        </div>
      </section>

      <!-- Side panel -->
      <aside class="space-y-4 lg:col-span-5" aria-label="Game controls and telemetry">
        <!-- Status card -->
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
          <div class="flex items-start justify-between gap-2">
            <div>
              <div class="text-xs font-medium uppercase tracking-wider text-[var(--ink-muted)]">Status</div>
              <h2 class="mt-0.5 text-lg font-semibold text-[var(--ink-primary)]" aria-live="polite">
                {{ currentStatus }}
              </h2>
            </div>
            <Badge
              :theme="gameScore ? 'blue' : session.game.value.inCheck ? 'red' : 'green'"
              variant="subtle"
              size="md"
            >
              {{ gameScore ?? (session.game.value.inCheck ? 'Check' : 'Active') }}
            </Badge>
          </div>

          <div class="mt-4 flex flex-wrap gap-2">
            <Button
              v-if="session.thinking.value || session.busy.value"
              variant="subtle"
              size="sm"
              @click="session.cancelPending"
            >
              <template #prefix><XCircle class="h-4 w-4" /></template>
              Cancel request
            </Button>
            <Button
              v-if="session.canRetryAi.value"
              variant="solid"
              size="sm"
              @click="session.retryAi"
            >
              <template #prefix><RefreshCw class="h-4 w-4" /></template>
              Ask engine to move
            </Button>
            <Button
              variant="subtle"
              size="sm"
              :disabled="!session.game.value.canUndo || session.busy.value"
              @click="session.undo"
            >
              <template #prefix><RotateCcw class="h-4 w-4" /></template>
              Undo
            </Button>
            <Button
              variant="subtle"
              size="sm"
              :disabled="session.game.value.status !== 'IN_PROGRESS' || session.busy.value"
              @click="session.offerDraw"
            >
              <template #prefix><Handshake class="h-4 w-4" /></template>
              Offer draw
            </Button>
            <Button
              variant="subtle"
              size="sm"
              :disabled="session.game.value.status !== 'IN_PROGRESS' || session.busy.value"
              @click="resignOpen = true"
            >
              <template #prefix><Flag class="h-4 w-4" /></template>
              Resign
            </Button>
          </div>

          <div v-if="session.game.value.canClaimThreefold || session.game.value.canClaimFifty" class="mt-3 flex flex-wrap gap-2">
            <Button
              v-if="session.game.value.canClaimThreefold"
              variant="outline"
              size="sm"
              :disabled="session.busy.value"
              @click="session.claimDraw('THREEFOLD_REPETITION')"
            >
              Claim threefold draw
            </Button>
            <Button
              v-if="session.game.value.canClaimFifty"
              variant="outline"
              size="sm"
              :disabled="session.busy.value"
              @click="session.claimDraw('FIFTY_MOVE_RULE')"
            >
              Claim 50-move draw
            </Button>
          </div>

          <div v-if="gameScore" class="mt-4 rounded-lg bg-[var(--surface-elevated)] p-3">
            <p class="text-xs text-[var(--ink-secondary)]">
              Game finished ({{ gameScore }}). Automatically saved to your local browser library.
            </p>
            <div class="mt-2.5 flex flex-wrap gap-2">
              <Button variant="solid" size="sm" @click="openReview">
                <template #prefix><Microscope class="h-3.5 w-3.5" /></template>
                Review with Stockfish
              </Button>
              <Button variant="subtle" size="sm" @click="newGameOpen = true">Play again</Button>
            </div>
          </div>
        </section>

        <!-- Java Engine Search Telemetry -->
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
          <div class="flex items-center justify-between gap-2">
            <h2 class="text-sm font-semibold text-[var(--ink-primary)]">Last Java Engine Search</h2>
            <Badge theme="green" variant="subtle" size="sm">Live API Telemetry</Badge>
          </div>
          <div v-if="session.game.value.aiStats" class="mt-3 grid grid-cols-3 gap-2.5 text-center">
            <div class="rounded-lg bg-[var(--surface-elevated)] px-2 py-2.5">
              <div class="tabular-nums text-base font-semibold text-[var(--ink-primary)]">
                {{ scoreText }}
              </div>
              <div class="text-[11px] text-[var(--ink-muted)]">Score (pawns)</div>
            </div>
            <div class="rounded-lg bg-[var(--surface-elevated)] px-2 py-2.5">
              <div class="tabular-nums text-base font-semibold text-[var(--ink-primary)]">
                {{ session.game.value.aiStats.nodesVisited.toLocaleString() }}
              </div>
              <div class="text-[11px] text-[var(--ink-muted)]">Nodes (d{{ session.game.value.aiStats.depth }})</div>
            </div>
            <div class="rounded-lg bg-[var(--surface-elevated)] px-2 py-2.5">
              <div class="tabular-nums text-base font-semibold text-[var(--ink-primary)]">
                {{ session.game.value.aiStats.transpositionHits.toLocaleString() }}
              </div>
              <div class="text-[11px] text-[var(--ink-muted)]">TT hits</div>
            </div>
          </div>
          <p v-else class="mt-2 text-xs text-[var(--ink-muted)]">
            Search metrics (nodes, TT hits, cutoffs, quiescence nodes) appear after the Java engine plays its first move.
          </p>
          <div v-if="session.game.value.aiStats" class="mt-2.5 flex justify-between text-[11px] text-[var(--ink-muted)]">
            <span>Cutoffs: {{ session.game.value.aiStats.alphaBetaCutoffs.toLocaleString() }}</span>
            <span>Q-nodes: {{ session.game.value.aiStats.quiescenceNodes.toLocaleString() }}</span>
          </div>
        </section>

        <!-- Move History -->
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
          <div class="flex items-center justify-between">
            <h2 class="text-sm font-semibold text-[var(--ink-primary)]">Move History</h2>
            <span class="tabular-nums text-xs text-[var(--ink-muted)]">
              {{ session.game.value.moveHistory.length }} plies
            </span>
          </div>

          <div
            ref="historyContainer"
            class="mt-3 max-h-[260px] overflow-y-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40"
          >
            <div
              v-if="moveRows.length === 0"
              class="px-4 py-6 text-center text-xs text-[var(--ink-muted)]"
            >
              No moves yet. Select a piece on the board or drag it to a legal square.
            </div>
            <table v-else class="w-full text-left text-sm">
              <tbody>
                <tr
                  v-for="row in moveRows"
                  :key="row.num"
                  class="border-b border-[var(--border-subtle)]/60 last:border-b-0"
                >
                  <td class="tabular-nums w-10 px-2.5 py-1.5 text-xs text-[var(--ink-muted)]">
                    {{ row.num }}.
                  </td>
                  <td class="w-1/2 px-1 py-1">
                    <button
                      v-if="row.white"
                      type="button"
                      class="w-full rounded px-2 py-1 text-left font-mono text-xs transition-colors"
                      :class="
                        activePly === row.white.ply
                          ? 'bg-[var(--accent-primary)] font-semibold text-white'
                          : 'text-[var(--ink-primary)] hover:bg-[var(--surface-muted)]'
                      "
                      @click="session.selectPly(row.white.ply)"
                    >
                      {{ row.white.san }}
                    </button>
                  </td>
                  <td class="w-1/2 px-1 py-1">
                    <button
                      v-if="row.black"
                      type="button"
                      class="w-full rounded px-2 py-1 text-left font-mono text-xs transition-colors"
                      :class="
                        activePly === row.black.ply
                          ? 'bg-[var(--accent-primary)] font-semibold text-white'
                          : 'text-[var(--ink-primary)] hover:bg-[var(--surface-muted)]'
                      "
                      @click="session.selectPly(row.black.ply)"
                    >
                      {{ row.black.san }}
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <Divider class="my-3" />

          <!-- FEN box -->
          <div class="space-y-1.5">
            <div class="flex items-center justify-between">
              <span class="text-xs font-medium text-[var(--ink-muted)]">Current FEN</span>
              <Button variant="ghost" size="sm" @click="copyFen">
                <template #prefix>
                  <Check v-if="copiedFen" class="h-3.5 w-3.5 text-emerald-600" />
                  <Copy v-else class="h-3.5 w-3.5" />
                </template>
                {{ copiedFen ? 'Copied' : 'Copy' }}
              </Button>
            </div>
            <div class="overflow-x-auto rounded-md border border-[var(--border-subtle)] bg-[var(--surface-elevated)] px-2.5 py-1.5 font-mono text-[11px] text-[var(--ink-secondary)]">
              {{ session.currentFrame.value!.fen }}
            </div>
          </div>
        </section>
      </aside>
    </div>

    <!-- New Game Dialog -->
    <Dialog v-model="newGameOpen" :options="{ title: 'Start a new game', size: 'sm' }">
      <template #body-content>
        <div class="space-y-4">
          <p class="text-sm text-[var(--ink-secondary)]">
            Choose your color and search depth for the custom PlySense Java bitboard engine.
          </p>
          <div class="space-y-1.5">
            <label class="text-xs font-medium text-[var(--ink-secondary)]">Your side</label>
            <Select v-model="selectedSide" :options="sideOptions" />
          </div>
          <div class="space-y-1.5">
            <label class="text-xs font-medium text-[var(--ink-secondary)]">Engine difficulty</label>
            <Select v-model="selectedDepth" :options="depthOptions" />
          </div>
        </div>
      </template>
      <template #actions>
        <div class="flex justify-end gap-2">
          <Button variant="subtle" @click="newGameOpen = false">Cancel</Button>
          <Button variant="solid" @click="confirmNewGame">Start game</Button>
        </div>
      </template>
    </Dialog>

    <!-- Resign Confirmation Dialog -->
    <Dialog v-model="resignOpen" :options="{ title: 'Resign current game?', size: 'sm' }">
      <template #body-content>
        <p class="text-sm text-[var(--ink-secondary)]">
          Resigning ends the game immediately. Your completed game will remain saved locally for Stockfish review.
        </p>
      </template>
      <template #actions>
        <div class="flex justify-end gap-2">
          <Button variant="subtle" @click="resignOpen = false">Keep playing</Button>
          <Button variant="solid" theme="red" @click="confirmResign">Resign</Button>
        </div>
      </template>
    </Dialog>
  </div>
</template>
