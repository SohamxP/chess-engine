<script setup lang="ts">
import ChessPiece from "./ChessPiece.vue";
import { computed } from 'vue';
import { Spinner, Badge } from 'frappe-ui';
import { capturedGlyph, capturedMaterial } from '@/lib/captures';
import type { GameState } from '@/lib/chess';

const props = withDefaults(
  defineProps<{
    game: GameState;
    role: 'human' | 'computer';
    ply?: number;
    label?: string;
    thinking?: boolean;
  }>(),
  {
    ply: undefined,
    label: undefined,
    thinking: false,
  },
);

const isWhite = computed(() => (props.role === 'human' ? props.game.humanWhite : !props.game.humanWhite));
const material = computed(() => capturedMaterial(props.game, props.ply));
const capturedPieces = computed(() => (isWhite.value ? material.value.byWhite : material.value.byBlack));
const delta = computed(() => (isWhite.value ? material.value.advantage : -material.value.advantage));
const activeTurn = computed(
  () => props.game.status === 'IN_PROGRESS' && props.game.whiteToMove === isWhite.value,
);
const displayLabel = computed(() => {
  if (props.label) return props.label;
  return props.role === 'human' ? 'You' : `PlySense Java Engine · Depth ${props.game.depth}`;
});
</script>

<template>
  <div
    class="flex min-h-[44px] items-center justify-between gap-3 rounded-lg border px-3 py-2 transition-colors"
    :class="
      activeTurn
        ? 'border-[var(--accent-primary)]/45 bg-[var(--surface-card)]'
        : 'border-[var(--border-subtle)] bg-[var(--surface-elevated)]/60'
    "
  >
    <div class="flex min-w-0 items-center gap-2.5">
      <span
        aria-hidden="true"
        class="h-4 w-4 shrink-0 rounded-sm border"
        :class="
          isWhite
            ? 'border-zinc-400 bg-[#f8f9f5]'
            : 'border-zinc-600 bg-[#1a1f1c]'
        "
      />
      <span class="truncate text-sm font-medium text-[var(--ink-primary)]">{{ displayLabel }}</span>
      <Badge v-if="activeTurn && !thinking" theme="green" variant="subtle" size="sm">To move</Badge>
      <span v-if="thinking" class="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--accent-primary)]">
        <Spinner class="h-3.5 w-3.5" />
        Thinking…
      </span>
    </div>

    <div class="flex shrink-0 items-center gap-1.5">
      <span
        v-if="capturedPieces.length"
        class="flex flex-wrap items-center -space-x-1 text-base leading-none"
        :aria-label="`Captured pieces: ${capturedPieces.join(' ')}`"
      >
        <span
          v-for="(piece, i) in capturedPieces" class="h-5 w-5"
          :key="`${piece}-${i}`"
          :class="piece === piece.toUpperCase() ? 'chess-glyph-white' : 'chess-glyph-black'"
        >
          <ChessPiece :piece="piece" />
        </span>
      </span>
      <span
        v-if="delta > 0"
        class="tabular-nums rounded bg-[var(--surface-muted)] px-1.5 py-0.5 text-xs font-semibold text-[var(--ink-primary)]"
      >
        +{{ delta }}
      </span>
    </div>
  </div>
</template>
