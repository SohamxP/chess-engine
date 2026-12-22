import { computed, onUnmounted, ref } from 'vue';
import { api, ApiError } from '@/lib/api';
import { downloadPgn } from '@/lib/archive';
import { frameAtPly, parseFen, stepHistory, type GameState, type LegalMove } from '@/lib/chess';
import { saveGameSnapshot } from '@/lib/gameLibrary';

const ACTIVE_GAME_KEY = 'plysense-active-game-id';
const MOTION_MS = 280;

export function useGameSession() {
  const game = ref<GameState | null>(null);
  const reviewPly = ref<number | null>(null);
  const whiteAtBottom = ref(true);
  const busy = ref(false);
  const thinking = ref(false);
  const loading = ref(false);
  const error = ref<string | null>(null);
  const errorKind = ref<ApiError['kind'] | null>(null);
  const retryAfter = ref<number | null>(null);
  const notice = ref<string | null>(null);
  const motion = ref<{ from: string; to: string; piece: string } | null>(null);

  let activeRequest: AbortController | null = null;
  let requestSeq = 0;
  let motionTimer: number | null = null;

  const currentFrame = computed(() =>
    game.value ? frameAtPly(game.value, reviewPly.value) : null,
  );
  const canMove = computed(
    () =>
      Boolean(game.value) &&
      !busy.value &&
      !thinking.value &&
      reviewPly.value === null &&
      game.value!.status === 'IN_PROGRESS' &&
      !game.value!.aiTurn,
  );
  const canRetryAi = computed(
    () =>
      Boolean(game.value) &&
      game.value!.status === 'IN_PROGRESS' &&
      game.value!.aiTurn &&
      !busy.value &&
      !thinking.value,
  );

  function clearFeedback() {
    error.value = null;
    errorKind.value = null;
    retryAfter.value = null;
    notice.value = null;
  }

  function handleError(err: unknown) {
    if (err instanceof ApiError) {
      if (err.kind === 'aborted') return;
      error.value = err.message;
      errorKind.value = err.kind;
      retryAfter.value = err.retryAfterSeconds ?? null;
      return;
    }
    error.value = err instanceof Error ? err.message : 'An unexpected error occurred.';
    errorKind.value = 'server';
  }

  function persistSnapshot(state: GameState) {
    try {
      window.sessionStorage.setItem(ACTIVE_GAME_KEY, state.id);
    } catch {
      // Ignore restricted sessionStorage.
    }
    void saveGameSnapshot(JSON.parse(JSON.stringify(state)) as GameState).catch(() => {
      // Local backup errors should not break live gameplay.
    });
  }

  function nextAbort(): { signal: AbortSignal; seq: number } {
    activeRequest?.abort();
    activeRequest = new AbortController();
    requestSeq += 1;
    return { signal: activeRequest.signal, seq: requestSeq };
  }

  function isCurrent(seq: number) {
    return seq === requestSeq;
  }

  function animateMove(beforeFen: string, after: GameState) {
    if (!after.lastMove) return;
    try {
      const board = parseFen(beforeFen);
      const piece = board[after.lastMove.from];
      if (!piece) return;
      if (motionTimer !== null) window.clearTimeout(motionTimer);
      motion.value = { from: after.lastMove.from, to: after.lastMove.to, piece };
      motionTimer = window.setTimeout(() => {
        motion.value = null;
        motionTimer = null;
      }, MOTION_MS);
    } catch {
      motion.value = null;
    }
  }

  async function requestAiMove(id: string, seq: number, signal: AbortSignal) {
    thinking.value = true;
    try {
      const beforeFen = game.value?.fen ?? '';
      const updated = await api.ai(id, { signal });
      if (!isCurrent(seq)) return;
      if (beforeFen) animateMove(beforeFen, updated);
      game.value = updated;
      reviewPly.value = null;
      persistSnapshot(updated);
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) {
        thinking.value = false;
      }
    }
  }

  async function startGame(playAsWhite: boolean, depth: number) {
    clearFeedback();
    loading.value = true;
    busy.value = true;
    reviewPly.value = null;
    const { signal, seq } = nextAbort();
    try {
      const created = await api.create(playAsWhite, depth, { signal });
      if (!isCurrent(seq)) return;
      game.value = created;
      whiteAtBottom.value = created.humanWhite;
      persistSnapshot(created);
      if (created.aiTurn && created.status === 'IN_PROGRESS') {
        loading.value = false;
        await requestAiMove(created.id, seq, signal);
      }
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) {
        loading.value = false;
        busy.value = false;
      }
    }
  }

  async function restoreOrStart(defaultDepth = 2) {
    let savedId: string | null = null;
    try {
      savedId = window.sessionStorage.getItem(ACTIVE_GAME_KEY);
    } catch {
      savedId = null;
    }
    if (savedId) {
      loading.value = true;
      const { signal, seq } = nextAbort();
      try {
        const existing = await api.get(savedId, { signal });
        if (!isCurrent(seq)) return;
        game.value = existing;
        whiteAtBottom.value = existing.humanWhite;
        loading.value = false;
        return;
      } catch {
        // Session expired or backend restarted — create a fresh game cleanly.
      } finally {
        if (isCurrent(seq)) loading.value = false;
      }
    }
    await startGame(true, defaultDepth);
  }

  async function submitMove(move: LegalMove) {
    if (!game.value || !canMove.value) return;
    clearFeedback();
    busy.value = true;
    const id = game.value.id;
    const beforeFen = game.value.fen;
    const { signal, seq } = nextAbort();
    try {
      const updated = await api.move(id, move, { signal });
      if (!isCurrent(seq)) return;
      animateMove(beforeFen, updated);
      game.value = updated;
      reviewPly.value = null;
      persistSnapshot(updated);
      if (updated.aiTurn && updated.status === 'IN_PROGRESS') {
        await requestAiMove(id, seq, signal);
      }
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) busy.value = false;
    }
  }

  async function retryAi() {
    if (!game.value || !canRetryAi.value) return;
    clearFeedback();
    busy.value = true;
    const { signal, seq } = nextAbort();
    try {
      await requestAiMove(game.value.id, seq, signal);
    } finally {
      if (isCurrent(seq)) busy.value = false;
    }
  }

  function cancelPending() {
    activeRequest?.abort();
    activeRequest = null;
    requestSeq += 1;
    busy.value = false;
    thinking.value = false;
    loading.value = false;
    notice.value = 'Pending request cancelled. Retry the engine move when ready.';
  }

  async function undo() {
    if (!game.value?.canUndo || busy.value) return;
    clearFeedback();
    busy.value = true;
    const { signal, seq } = nextAbort();
    try {
      const updated = await api.undo(game.value.id, { signal });
      if (!isCurrent(seq)) return;
      game.value = updated;
      reviewPly.value = null;
      persistSnapshot(updated);
      notice.value = 'Last turn undone.';
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) busy.value = false;
    }
  }

  async function resign() {
    if (!game.value || game.value.status !== 'IN_PROGRESS' || busy.value) return;
    clearFeedback();
    busy.value = true;
    const { signal, seq } = nextAbort();
    try {
      const updated = await api.resign(game.value.id, { signal });
      if (!isCurrent(seq)) return;
      game.value = updated;
      reviewPly.value = null;
      persistSnapshot(updated);
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) busy.value = false;
    }
  }

  async function offerDraw() {
    if (!game.value || game.value.status !== 'IN_PROGRESS' || busy.value) return;
    clearFeedback();
    busy.value = true;
    const { signal, seq } = nextAbort();
    try {
      const res = await api.offerDraw(game.value.id, { signal });
      if (!isCurrent(seq)) return;
      game.value = res.game;
      notice.value = res.message;
      persistSnapshot(res.game);
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) busy.value = false;
    }
  }

  async function claimDraw(claim: 'THREEFOLD_REPETITION' | 'FIFTY_MOVE_RULE') {
    if (!game.value || game.value.status !== 'IN_PROGRESS' || busy.value) return;
    clearFeedback();
    busy.value = true;
    const { signal, seq } = nextAbort();
    try {
      const updated = await api.claim(game.value.id, claim, { signal });
      if (!isCurrent(seq)) return;
      game.value = updated;
      notice.value = claim === 'THREEFOLD_REPETITION' ? 'Draw claimed (threefold repetition).' : 'Draw claimed (50-move rule).';
      persistSnapshot(updated);
    } catch (err) {
      if (!isCurrent(seq)) return;
      handleError(err);
    } finally {
      if (isCurrent(seq)) busy.value = false;
    }
  }

  function exportPgn() {
    if (!game.value) return;
    downloadPgn(game.value, new Date().toISOString());
    notice.value = 'PGN downloaded.';
  }

  function stepPly(delta: -1 | 1) {
    if (!game.value) return;
    reviewPly.value = stepHistory(reviewPly.value, game.value.moveHistory.length, delta);
  }

  function selectPly(ply: number | null) {
    if (!game.value) return;
    if (ply === null || ply >= game.value.moveHistory.length) {
      reviewPly.value = null;
    } else {
      reviewPly.value = Math.max(0, ply);
    }
  }

  function flipBoard() {
    whiteAtBottom.value = !whiteAtBottom.value;
  }

  onUnmounted(() => {
    activeRequest?.abort();
    if (motionTimer !== null) window.clearTimeout(motionTimer);
  });

  return {
    game,
    reviewPly,
    currentFrame,
    whiteAtBottom,
    busy,
    thinking,
    loading,
    error,
    errorKind,
    retryAfter,
    notice,
    motion,
    canMove,
    canRetryAi,
    startGame,
    restoreOrStart,
    submitMove,
    retryAi,
    cancelPending,
    undo,
    resign,
    offerDraw,
    claimDraw,
    exportPgn,
    stepPly,
    selectPly,
    flipBoard,
    clearFeedback,
  };
}
