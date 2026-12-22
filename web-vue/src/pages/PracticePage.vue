<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue';
import { RouterLink } from 'vue-router';
import { Chess } from 'chess.js';
import { Alert, Badge, Button, Spinner, Textarea } from 'frappe-ui';
import { Trash2, ArrowRight, Microscope, BookOpen } from 'lucide-vue-next';
import ChessBoard from '@/components/ChessBoard.vue';
import StatusCard from '@/components/StatusCard.vue';
import { analyzePositions, REVIEW_DEPTH } from '@/lib/analysis';
import type { LegalMove } from '@/lib/chess';
import {
  duePracticeCards,
  readPracticeCards,
  recordPracticeAttempt,
  removePracticeCard,
  trainingProgress,
  writePracticeCards,
  type PracticeCard,
} from '@/lib/practice';
import { gradeMove, uciToSan } from '@/lib/review';

interface AttemptResult {
  san: string;
  grade: string;
  bestSan: string | null;
  lossCp: number | null;
  success: boolean | null;
  objectiveMate: boolean;
}

const cards = ref<PracticeCard[]>(readPracticeCards());
const activeId = ref<string | null>(null);
const plan = ref('');
const checking = ref(false);
const attemptFen = ref<string | null>(null);
const attempt = ref<AttemptResult | null>(null);
const workError = ref<string | null>(null);
const storageError = ref<string | null>(null);

let abortController: AbortController | null = null;

const due = computed(() => duePracticeCards(cards.value));
const progress = computed(() => trainingProgress(cards.value));
const card = computed(() =>
  activeId.value ? cards.value.find((c) => c.id === activeId.value) ?? null : due.value[0] ?? cards.value[0] ?? null,
);
const nextDue = computed(() => due.value.find((c) => c.id !== card.value?.id) ?? null);

const legalMoves = computed<LegalMove[]>(() => {
  if (!card.value || attemptFen.value || checking.value) return [];
  try {
    const chess = new Chess(card.value.fen);
    return chess.moves({ verbose: true }).map((m) => ({
      from: m.from,
      to: m.to,
      promotion: m.promotion ? m.promotion.toUpperCase() : null,
    }));
  } catch {
    return [];
  }
});

watch(
  () => card.value?.id,
  () => {
    abortController?.abort();
    abortController = null;
    plan.value = '';
    attemptFen.value = null;
    attempt.value = null;
    checking.value = false;
    workError.value = null;
  },
);

onUnmounted(() => abortController?.abort());

async function submitMove(move: LegalMove) {
  const current = card.value;
  if (!current || checking.value || attempt.value) return;
  const chess = new Chess(current.fen);
  let played;
  try {
    played = chess.move({
      from: move.from,
      to: move.to,
      ...(move.promotion ? { promotion: move.promotion.toLowerCase() } : {}),
    });
    if (!played) return;
  } catch {
    workError.value = 'That move is not legal from this position.';
    return;
  }

  const uci = move.from + move.to + (move.promotion?.toLowerCase() ?? '');
  activeId.value = current.id;
  attemptFen.value = chess.fen();
  checking.value = true;
  workError.value = null;

  abortController?.abort();
  const controller = new AbortController();
  abortController = controller;

  try {
    if (current.patterns?.includes('missed-mate-one')) {
      const mateMove = new Chess(current.fen).moves({ verbose: true }).find((cand) => {
        const probe = new Chess(current.fen);
        probe.move(cand);
        return probe.isCheckmate();
      });
      if (mateMove) {
        const success = chess.isCheckmate();
        const latest = readPracticeCards();
        const updated = recordPracticeAttempt(latest, current.id, success, plan.value);
        if (writePracticeCards(updated)) cards.value = updated;
        attempt.value = {
          san: played.san,
          grade: success ? 'Best' : 'Mistake',
          bestSan: mateMove.san,
          lossCp: null,
          success,
          objectiveMate: true,
        };
        return;
      }
    }

    const original = new Chess(current.fen);
    original.move({
      from: current.originalUci.slice(0, 2),
      to: current.originalUci.slice(2, 4),
      ...(current.originalUci.length === 5 ? { promotion: current.originalUci[4] } : {}),
    });

    const [before, candidate] = await analyzePositions([current.fen, chess.fen(), original.fen()], controller.signal);
    if (controller.signal.aborted) return;

    const graded = gradeMove(before, candidate, { white: current.white, uci });
    const reliable = graded.grade !== 'Unrated' && (graded.lossCp !== null || (before.mate !== null && candidate.mate !== null));
    const success = reliable
      ? before.bestMove?.toLowerCase() === uci.toLowerCase() || (graded.lossCp !== null ? graded.lossCp <= 60 : graded.grade !== 'Blunder')
      : null;

    if (success !== null && Date.parse(current.dueAt) <= Date.now()) {
      const latest = readPracticeCards();
      const updated = recordPracticeAttempt(latest, current.id, success, plan.value);
      if (writePracticeCards(updated)) cards.value = updated;
      else storageError.value = 'Could not save practice progress. Storage may be full.';
    }

    attempt.value = {
      san: played.san,
      grade: graded.grade,
      bestSan: before.bestMove ? uciToSan(current.fen, before.bestMove) : null,
      lossCp: graded.lossCp,
      success,
      objectiveMate: false,
    };
  } catch (err) {
    if (!controller.signal.aborted) {
      workError.value = err instanceof Error ? err.message : 'Local Stockfish check failed.';
    }
  } finally {
    if (abortController === controller) {
      checking.value = false;
      abortController = null;
    }
  }
}

function removeCard(id: string) {
  const updated = removePracticeCard(cards.value, id);
  if (writePracticeCards(updated)) {
    cards.value = updated;
    if (activeId.value === id) activeId.value = null;
  } else {
    storageError.value = 'Could not remove decision card.';
  }
}

function decisionLabel(c: PracticeCard) {
  const num = Number(c.fen.split(' ')[5]);
  return `${Number.isInteger(num) && num > 0 ? num : Math.ceil(c.ply / 2)}${c.white ? '.' : '…'}`;
}
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-end">
      <div>
        <div class="flex flex-wrap items-center gap-2">
          <h1 class="text-2xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-3xl">Decision Lab</h1>
          <Badge theme="blue" variant="subtle" size="sm">Stockfish d{{ REVIEW_DEPTH }} Local Check</Badge>
        </div>
        <p class="mt-1 text-sm text-[var(--ink-secondary)]">
          Practice confirmed decisions from your own games with spaced repetition. Everything stays in this browser.
        </p>
      </div>
      <div class="flex flex-wrap gap-2">
        <RouterLink to="/patterns">
          <Button variant="subtle" size="sm">
            <template #prefix><BookOpen class="h-4 w-4" /></template>
            Mistake patterns
          </Button>
        </RouterLink>
        <RouterLink to="/review">
          <Button variant="outline" size="sm">
            <template #prefix><Microscope class="h-4 w-4" /></template>
            Review a game
          </Button>
        </RouterLink>
      </div>
    </div>

    <div class="grid gap-3 sm:grid-cols-4">
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">{{ due.length }}</div>
        <div class="text-xs text-[var(--ink-muted)]">Due now</div>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">{{ cards.length }}</div>
        <div class="text-xs text-[var(--ink-muted)]">Saved decisions</div>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">{{ progress.totalAttempts }}</div>
        <div class="text-xs text-[var(--ink-muted)]">Recorded attempts</div>
      </div>
      <div class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
        <div class="tabular-nums text-2xl font-semibold text-[var(--ink-primary)]">
          {{ progress.last30Days ? `${Math.round((progress.correctLast30Days / progress.last30Days) * 100)}%` : '—' }}
        </div>
        <div class="text-xs text-[var(--ink-muted)]">30-day accuracy</div>
      </div>
    </div>

    <Alert v-if="storageError" theme="red" variant="subtle" title="Storage issue" :description="storageError" />

    <StatusCard
      v-if="!card"
      kind="empty"
      title="Your Decision Lab deck is empty"
      description="Analyze any game in Game Review, then click “Build practice deck” to create spaced-repetition positions from your confirmed mistakes."
    >
      <template #actions>
        <RouterLink to="/review"><Button variant="solid">Open Game Review</Button></RouterLink>
        <RouterLink to="/games"><Button variant="subtle">My Games</Button></RouterLink>
      </template>
    </StatusCard>

    <div v-else class="grid items-start gap-6 lg:grid-cols-12">
      <section class="mx-auto w-full max-w-[560px] space-y-3 lg:col-span-7">
        <ChessBoard
          :fen="attemptFen ?? card.fen"
          :white-at-bottom="card.white"
          :human-white="card.white"
          :legal-moves="legalMoves"
          :interactive="!attemptFen && !checking"
          :busy="checking"
          aria-label="Decision Lab practice board"
          @move="submitMove"
        />
      </section>

      <aside class="space-y-4 lg:col-span-5">
        <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4 space-y-3">
          <div class="flex items-center justify-between gap-2">
            <h2 class="text-base font-semibold text-[var(--ink-primary)]">
              Move {{ decisionLabel(card) }} · {{ card.white ? 'White' : 'Black' }} to play
            </h2>
            <Badge theme="gray" variant="subtle" size="sm">Streak {{ card.streak }}</Badge>
          </div>
          <p class="text-xs text-[var(--ink-secondary)]">
            Previously played <strong class="font-mono text-[var(--ink-primary)]">{{ card.originalSan }}</strong>.
            Think of your candidate move and write down a brief plan before moving on the board.
          </p>

          <Textarea
            v-model="plan"
            :rows="2"
            :disabled="Boolean(attempt)"
            placeholder="Optional: what is the main threat or idea here?"
          />

          <div v-if="checking" class="flex items-center gap-2 text-xs text-[var(--ink-secondary)]">
            <Spinner class="h-4 w-4" />
            Evaluating your move locally with Stockfish 19 Lite…
          </div>

          <Alert v-if="workError" theme="red" variant="subtle" title="Evaluation error" :description="workError" />

          <div v-if="attempt" class="space-y-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)] p-3">
            <div class="flex items-center justify-between">
              <strong class="font-mono text-sm text-[var(--ink-primary)]">{{ attempt.san }}</strong>
              <Badge
                :theme="attempt.success ? 'green' : attempt.success === false ? 'red' : 'gray'"
                variant="subtle"
                size="sm"
              >
                {{ attempt.success ? 'Solved' : attempt.success === false ? attempt.grade : 'Unrated' }}
              </Badge>
            </div>
            <p class="text-xs text-[var(--ink-secondary)]">
              <template v-if="attempt.objectiveMate">
                Verified directly by legal checkmate check.
              </template>
              <template v-else-if="attempt.lossCp !== null">
                Estimated eval loss vs best: {{ (attempt.lossCp / 100).toFixed(2) }} pawns.
              </template>
            </p>
            <p v-if="attempt.bestSan" class="text-xs text-[var(--ink-primary)]">
              Engine best move: <strong class="font-mono">{{ attempt.bestSan }}</strong>
            </p>
            <div class="flex flex-wrap gap-2 pt-1">
              <Button v-if="nextDue" variant="solid" size="sm" @click="activeId = nextDue.id">
                Next due
                <template #suffix><ArrowRight class="h-3.5 w-3.5" /></template>
              </Button>
              <Button variant="subtle" size="sm" @click="attemptFen = null; attempt = null;">
                Retry position
              </Button>
            </div>
          </div>

          <div class="flex justify-between border-t border-[var(--border-subtle)] pt-3">
            <span class="text-[11px] text-[var(--ink-muted)]">Best move stays hidden until you move.</span>
            <Button variant="ghost" size="sm" @click="removeCard(card.id)">
              <template #prefix><Trash2 class="h-3.5 w-3.5 text-red-600 dark:text-red-400" /></template>
              Remove
            </Button>
          </div>
        </section>

        <section v-if="cards.length > 1" class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4">
          <h3 class="text-xs font-semibold uppercase tracking-wider text-[var(--ink-muted)]">Saved deck ({{ cards.length }})</h3>
          <div class="mt-2 max-h-[200px] space-y-1 overflow-y-auto">
            <button
              v-for="item in cards"
              :key="item.id"
              type="button"
              class="flex w-full items-center justify-between rounded-md px-2.5 py-1.5 text-left text-xs transition-colors"
              :class="
                card.id === item.id
                  ? 'bg-[var(--accent-soft)] font-medium text-[var(--accent-primary)]'
                  : 'text-[var(--ink-secondary)] hover:bg-[var(--surface-elevated)]'
              "
              @click="activeId = item.id"
            >
              <span>{{ decisionLabel(item) }} {{ item.originalSan }}</span>
              <span class="text-[10px] text-[var(--ink-muted)]">streak {{ item.streak }}</span>
            </button>
          </div>
        </section>
      </aside>
    </div>
  </div>
</template>
