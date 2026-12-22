<script setup lang="ts">
import ChessPiece from "./ChessPiece.vue";
import { computed } from 'vue';
import { glyphs, isLightSquare, parseFen, squareOrder } from '@/lib/chess';

const props = withDefaults(
  defineProps<{
    fen: string;
    lastMove?: { from: string; to: string } | null;
    caption?: string;
    whiteAtBottom?: boolean;
  }>(),
  {
    lastMove: null,
    caption: '',
    whiteAtBottom: true,
  },
);

const board = computed(() => parseFen(props.fen));
const squares = computed(() => squareOrder(props.whiteAtBottom));
</script>

<template>
  <figure class="mx-auto w-full max-w-[360px]">
    <div
      class="grid aspect-square w-full grid-cols-8 grid-rows-8 overflow-hidden rounded-lg border border-[var(--board-border)] shadow-sm"
      role="img"
      :aria-label="caption || 'Chess position preview'"
    >
      <div
        v-for="sq in squares"
        :key="sq"
        class="relative flex items-center justify-center select-none"
        :style="{
          backgroundColor:
            lastMove && (lastMove.from === sq || lastMove.to === sq)
              ? isLightSquare(sq)
                ? 'var(--board-last-light)'
                : 'var(--board-last-dark)'
              : isLightSquare(sq)
                ? 'var(--board-light)'
                : 'var(--board-dark)',
        }"
      >
        <span
          v-if="board[sq]"
          aria-hidden="true"
          class="h-[88%] w-[88%] text-[clamp(1.25rem,4.5vw,2rem)] leading-none"
          :class="board[sq] === board[sq].toUpperCase() ? 'chess-glyph-white' : 'chess-glyph-black'"
        >
          <ChessPiece :piece="board[sq]" />
        </span>
      </div>
    </div>
    <figcaption
      v-if="caption"
      class="mt-2.5 flex items-center justify-between text-xs text-[var(--ink-muted)]"
    >
      <span>{{ caption }}</span>
      <span class="font-mono text-[11px]">FEN</span>
    </figcaption>
  </figure>
</template>
