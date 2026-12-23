<script setup lang="ts">
import ChessPiece from "./ChessPiece.vue";
import { computed, onUnmounted, ref, watch } from 'vue';
import { Dialog, Button } from 'frappe-ui';
import {
  glyphs,
  isLightSquare,
  kingSquare,
  parseFen,
  squareOrder,
  type LegalMove,
} from '@/lib/chess';

const PROMOTIONS = ['Q', 'R', 'B', 'N'] as const;
const PROMOTION_NAMES: Record<string, string> = {
  Q: 'Queen',
  R: 'Rook',
  B: 'Bishop',
  N: 'Knight',
};

const props = withDefaults(
  defineProps<{
    fen: string;
    lastMove?: LegalMove | null;
    inCheck?: boolean;
    legalMoves?: LegalMove[];
    whiteAtBottom?: boolean;
    humanWhite?: boolean;
    interactive?: boolean;
    busy?: boolean;
    ariaLabel?: string;
    /** Optional square highlight map (e.g. for Bitboard Lab) */
    highlights?: Record<string, string>;
    /** If provided, allows clicking ANY square (e.g. for Bitboard Lab) */
    allowAnySquareClick?: boolean;
    /** Motion piece flight animation */
    motion?: { from: string; to: string; piece: string } | null;
  }>(),
  {
    lastMove: null,
    inCheck: false,
    legalMoves: () => [],
    whiteAtBottom: true,
    humanWhite: true,
    interactive: true,
    busy: false,
    ariaLabel: 'Interactive chess board',
    highlights: () => ({}),
    allowAnySquareClick: false,
    motion: null,
  },
);

const emit = defineEmits<{
  move: [move: LegalMove];
  squareClick: [square: string];
}>();

const board = computed(() => parseFen(props.fen));
const squares = computed(() => squareOrder(props.whiteAtBottom));
const sideToMoveWhite = computed(() => props.fen.split(' ')[1] !== 'b');
const checkedKing = computed(() => (props.inCheck ? kingSquare(board.value, sideToMoveWhite.value) : null));
const canInteract = computed(() => (props.interactive && !props.busy) || props.allowAnySquareClick);

const selected = ref<string | null>(null);
const promotionChoices = ref<LegalMove[]>([]);
const promotionOpen = computed({
  get: () => promotionChoices.value.length > 0,
  set: (v) => {
    if (!v) promotionChoices.value = [];
  },
});

const dragVisual = ref<{
  from: string;
  piece: string;
  x: number;
  y: number;
  hover: string | null;
} | null>(null);

let dragSession: {
  from: string;
  piece: string;
  pointerId: number;
  x: number;
  y: number;
  active: boolean;
} | null = null;
let skipClick = false;
let skipClickTimer: number | null = null;

const possibleMoves = computed(() =>
  selected.value ? props.legalMoves.filter((m) => m.from === selected.value) : [],
);
const targetSet = computed(() => new Set(possibleMoves.value.map((m) => m.to)));

const flightStyle = computed(() => {
  if (!props.motion) return null;
  const fromIdx = squares.value.indexOf(props.motion.from);
  const toIdx = squares.value.indexOf(props.motion.to);
  if (fromIdx === -1 || toIdx === -1) return null;
  return {
    left: `${(fromIdx % 8) * 12.5}%`,
    top: `${Math.floor(fromIdx / 8) * 12.5}%`,
    '--flight-x': `${((toIdx % 8) - (fromIdx % 8)) * 100}%`,
    '--flight-y': `${(Math.floor(toIdx / 8) - Math.floor(fromIdx / 8)) * 100}%`,
  } as Record<string, string>;
});

watch(
  () => props.fen,
  () => {
    selected.value = null;
    promotionChoices.value = [];
  },
);

onUnmounted(() => {
  if (skipClickTimer !== null) window.clearTimeout(skipClickTimer);
});

function isOwnMovablePiece(piece: string | undefined): boolean {
  if (!piece) return false;
  const isWhitePiece = piece === piece.toUpperCase();
  return isWhitePiece === props.humanWhite;
}

function squareBg(sq: string): string {
  if (props.highlights[sq]) return props.highlights[sq];
  if (checkedKing.value === sq) return 'var(--board-check)';
  if (selected.value === sq) return 'var(--board-selected)';
  if (props.lastMove && (props.lastMove.from === sq || props.lastMove.to === sq)) {
    return isLightSquare(sq) ? 'var(--board-last-light)' : 'var(--board-last-dark)';
  }
  return isLightSquare(sq) ? 'var(--board-light)' : 'var(--board-dark)';
}

function pieceAria(sq: string): string {
  const piece = board.value[sq];
  const isTarget = targetSet.value.has(sq);
  const base = piece
    ? `${sq} ${piece === piece.toUpperCase() ? 'white' : 'black'} ${piece.toLowerCase()}`
    : `${sq} empty`;
  return isTarget ? `${base}, legal destination` : base;
}

function handleSquareClick(sq: string) {
  if (skipClick) {
    skipClick = false;
    return;
  }
  if (props.allowAnySquareClick && !props.interactive) {
    emit('squareClick', sq);
    return;
  }
  if (!canInteract.value || promotionChoices.value.length > 0) return;
  emit('squareClick', sq);
  if (!props.interactive || props.busy) return;

  const piece = board.value[sq];
  if (selected.value === sq) {
    selected.value = null;
    return;
  }
  if (isOwnMovablePiece(piece)) {
    selected.value = sq;
    return;
  }
  const choices = possibleMoves.value.filter((m) => m.to === sq);
  if (choices.length > 1) {
    promotionChoices.value = choices;
  } else if (choices.length === 1) {
    selected.value = null;
    emit('move', choices[0]);
  } else {
    selected.value = null;
  }
}

function squareUnderPointer(x: number, y: number): string | null {
  const el = document.elementFromPoint(x, y)?.closest<HTMLElement>('[data-square]');
  return el?.dataset.square ?? null;
}

function beginDrag(event: PointerEvent, sq: string) {
  if (!props.interactive || props.busy || promotionChoices.value.length > 0 || event.button !== 0) return;
  const piece = board.value[sq];
  if (!isOwnMovablePiece(piece)) return;
  dragSession = {
    from: sq,
    piece: piece!,
    pointerId: event.pointerId,
    x: event.clientX,
    y: event.clientY,
    active: false,
  };
  (event.currentTarget as HTMLElement | null)?.setPointerCapture?.(event.pointerId);
}

function updateDrag(event: PointerEvent) {
  if (!dragSession || dragSession.pointerId !== event.pointerId) return;
  if (!dragSession.active && Math.hypot(event.clientX - dragSession.x, event.clientY - dragSession.y) < 8) return;
  dragSession.active = true;
  selected.value = dragSession.from;
  dragVisual.value = {
    from: dragSession.from,
    piece: dragSession.piece,
    x: event.clientX,
    y: event.clientY,
    hover: squareUnderPointer(event.clientX, event.clientY),
  };
}

function finishDrag(event: PointerEvent) {
  if (!dragSession || dragSession.pointerId !== event.pointerId) return;
  const session = dragSession;
  dragSession = null;
  if (!session.active) return;

  event.preventDefault();
  skipClick = true;
  skipClickTimer = window.setTimeout(() => {
    skipClick = false;
  }, 0);
  dragVisual.value = null;

  const destination = squareUnderPointer(event.clientX, event.clientY);
  const choices = props.legalMoves.filter((m) => m.from === session.from && m.to === destination);
  if (choices.length > 1) {
    promotionChoices.value = choices;
  } else if (choices.length === 1) {
    selected.value = null;
    emit('move', choices[0]);
  } else {
    selected.value = null;
  }
}

function cancelDrag() {
  dragSession = null;
  dragVisual.value = null;
  selected.value = null;
}

function choosePromotion(piece: string) {
  const choice = promotionChoices.value.find((m) => m.promotion?.toUpperCase() === piece);
  promotionChoices.value = [];
  selected.value = null;
  if (choice) emit('move', choice);
}
</script>

<template>
  <div class="relative w-full select-none">
    <div
      class="relative grid aspect-square w-full grid-cols-8 grid-rows-8 overflow-hidden rounded-lg border-2 border-[var(--board-border)] shadow-sm"
      role="group"
      :aria-label="ariaLabel"
    >
      <button
        v-for="(sq, index) in squares"
        :key="sq"
        type="button"
        :data-square="sq"
        class="relative flex items-center justify-center p-0 transition-[filter] duration-75 focus-visible:z-20 focus-visible:outline focus-visible:outline-2 focus-visible:outline-inset focus-visible:outline-[var(--accent-primary)] disabled:cursor-default"
        :class="
          dragVisual?.hover === sq && targetSet.has(sq)
            ? 'ring-2 ring-inset ring-[var(--accent-primary)]'
            : ''
        "
        :style="{ backgroundColor: squareBg(sq) }"
        :aria-label="pieceAria(sq)"
        :aria-pressed="selected === sq"
        :disabled="!canInteract"
        @pointerdown="beginDrag($event, sq)"
        @pointermove="updateDrag"
        @pointerup="finishDrag"
        @pointercancel="cancelDrag"
        @click="handleSquareClick(sq)"
      >
        <span
          v-if="index % 8 === 0"
          aria-hidden="true"
          class="pointer-events-none absolute left-1 top-0.5 text-[11px] font-semibold leading-none opacity-90"
          :style="{ color: isLightSquare(sq) ? 'var(--board-dark)' : 'var(--board-light)' }"
        >
          {{ sq[1] }}
        </span>

        <span
          v-if="board[sq]"
          aria-hidden="true"
          class="pointer-events-none h-[88%] w-[88%] text-[clamp(1.7rem,6.6vw,3.3rem)] leading-none transition-opacity"
          :class="[
            board[sq] === board[sq].toUpperCase() ? 'chess-glyph-white' : 'chess-glyph-black',
            dragVisual?.from === sq || motion?.from === sq ? 'opacity-25' : 'opacity-100',
          ]"
        >
          <ChessPiece :piece="board[sq]" />
        </span>

        <span
          v-if="targetSet.has(sq)"
          aria-hidden="true"
          class="pointer-events-none absolute"
          :class="
            board[sq]
              ? 'inset-[10%] rounded-full border-[3.5px] border-black/30'
              : 'h-[26%] w-[26%] rounded-full bg-black/25'
          "
        />

        <span
          v-if="index >= 56"
          aria-hidden="true"
          class="pointer-events-none absolute bottom-0.5 right-1 text-[11px] font-semibold leading-none opacity-90"
          :style="{ color: isLightSquare(sq) ? 'var(--board-dark)' : 'var(--board-light)' }"
        >
          {{ sq[0] }}
        </span>
      </button>

      <div
        v-if="flightStyle && motion"
        aria-hidden="true"
        class="board-flight pointer-events-none absolute z-10 flex h-[12.5%] w-[12.5%] items-center justify-center text-[clamp(1.7rem,6.6vw,3.3rem)] leading-none"
        :class="motion.piece === motion.piece.toUpperCase() ? 'chess-glyph-white' : 'chess-glyph-black'"
        :style="flightStyle"
      >
        <ChessPiece :piece="motion.piece" />
      </div>
    </div>

    <Teleport to="body">
      <div
        v-if="dragVisual"
        aria-hidden="true"
        class="pointer-events-none fixed h-12 w-12 z-50 -translate-x-1/2 -translate-y-1/2 text-5xl leading-none drop-shadow-md"
        :class="dragVisual.piece === dragVisual.piece.toUpperCase() ? 'chess-glyph-white' : 'chess-glyph-black'"
        :style="{ left: `${dragVisual.x}px`, top: `${dragVisual.y}px` }"
      >
        <ChessPiece :piece="dragVisual.piece" />
      </div>
    </Teleport>

    <Dialog
      v-model="promotionOpen"
      title="Promote pawn" size="sm"
    >
      <template #default>
        <p class="mb-4 text-sm text-[var(--ink-secondary)]">Choose the piece to promote your pawn to.</p>
        <div class="grid grid-cols-4 gap-2">
          <button
            v-for="piece in PROMOTIONS"
            :key="piece"
            type="button"
            class="flex flex-col items-center justify-center rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)] py-3 transition-colors hover:border-[var(--accent-primary)] hover:bg-[var(--accent-soft)]"
            :aria-label="`Promote to ${PROMOTION_NAMES[piece]}`"
            :disabled="!promotionChoices.some((m) => m.promotion?.toUpperCase() === piece)"
            @click="choosePromotion(piece)"
          >
            <span
              class="h-12 w-12 text-4xl leading-none"
              :class="humanWhite ? 'chess-glyph-white' : 'chess-glyph-black'"
              aria-hidden="true"
            >
              <ChessPiece :piece="humanWhite ? piece : piece.toLowerCase()" />
            </span>
            <span class="mt-1.5 text-xs font-medium text-[var(--ink-secondary)]">
              {{ PROMOTION_NAMES[piece] }}
            </span>
          </button>
        </div>
        <div class="mt-4 flex justify-end">
          <Button variant="subtle" size="sm" @click="promotionChoices = []">Cancel</Button>
        </div>
      </template>
    </Dialog>
  </div>
</template>

<style scoped>
.board-flight {
  animation: piece-travel 280ms cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

@keyframes piece-travel {
  from {
    transform: translate(0, 0);
  }
  to {
    transform: translate(var(--flight-x), var(--flight-y));
  }
}
</style>
