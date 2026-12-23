<script setup lang="ts">
import { computed } from 'vue';
import { formatEvaluation, numericEvaluation, type PositionEvaluation } from '@/lib/review';

const props = withDefaults(
  defineProps<{
    evaluation?: PositionEvaluation;
    whiteAtBottom?: boolean;
  }>(),
  {
    evaluation: undefined,
    whiteAtBottom: true,
  },
);

const whitePct = computed(() => {
  if (!props.evaluation) return 50;
  const score = numericEvaluation(props.evaluation);
  if (score === null) return 50;
  const clamped = 50 + (Math.atan(score / 320) / (Math.PI / 2)) * 46;
  return Math.max(4, Math.min(96, clamped));
});

const label = computed(() => (props.evaluation ? formatEvaluation(props.evaluation) : '—'));
const whiteBetter = computed(() => whitePct.value >= 50);
</script>

<template>
  <!-- Vertical bar on sm+, horizontal compact bar on narrow mobile -->
  <div
    class="relative flex h-6 w-full shrink-0 overflow-hidden rounded-md border border-[var(--border-subtle)] bg-[#202723] sm:h-auto sm:w-7 sm:flex-col"
    :class="{ flipped: !whiteAtBottom }"
    role="img"
    :aria-label="`Stockfish evaluation: ${label}`"
  >
    <div
      class="h-full bg-[#f4f3ec] transition-all duration-300 ease-out sm:w-full"
      :style="{ '--white-fill': whitePct + '%' }"
      data-eval-bar-fill
    />
    <span
      class="pointer-events-none absolute inset-0 flex items-center justify-center px-1 font-mono text-[10px] font-semibold sm:items-end sm:pb-1.5"
      :class="whiteBetter ? 'text-[#1c241f]' : 'text-[#f4f3ec]'"
    >
      {{ label }}
    </span>
  </div>
</template>

<style scoped>
[data-eval-bar-fill] { width: var(--white-fill); }
.flipped [data-eval-bar-fill] { margin-left: auto; }
@media (min-width: 640px) {
  [data-eval-bar-fill] { width: 100%; height: var(--white-fill); margin-top: auto; }
  .flipped [data-eval-bar-fill] { margin-top: 0; }
}
</style>
