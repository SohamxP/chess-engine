<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { RouterLink, useRouter } from 'vue-router';
import { Badge, Button, Progress } from 'frappe-ui';
import { Microscope, History, Target } from 'lucide-vue-next';
import StatusCard from '@/components/StatusCard.vue';
import type { ArchivedGame } from '@/lib/archive';
import { loadGameLibrary } from '@/lib/gameLibrary';
import { loadPatternReport, PATTERN_CATALOG, type PatternKind, type PatternReport } from '@/lib/mistakePatterns';

const router = useRouter();
const games = ref<ArchivedGame[]>([]);
const report = ref<PatternReport | null>(null);
const loading = ref(true);
const failure = ref<string | null>(null);
const expanded = ref<Set<PatternKind>>(new Set());

let abortController: AbortController | null = null;

const findings = computed(() => report.value?.groups.filter((g) => g.occurrences > 0) ?? []);
const pct = computed(() =>
  games.value.length ? Math.round(((report.value?.processedGames ?? 0) / games.value.length) * 100) : 0,
);

function toggleExpand(kind: PatternKind) {
  const next = new Set(expanded.value);
  if (next.has(kind)) next.delete(kind);
  else next.add(kind);
  expanded.value = next;
}

onMounted(async () => {
  abortController = new AbortController();
  try {
    games.value = await loadGameLibrary();
    report.value = await loadPatternReport(games.value, abortController.signal, (partial) => {
      if (!abortController?.signal.aborted) report.value = partial;
    });
  } catch (err) {
    if (!abortController?.signal.aborted) {
      failure.value = err instanceof Error ? err.message : 'Could not scan cached analysis.';
    }
  } finally {
    loading.value = false;
  }
});

onUnmounted(() => abortController?.abort());
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-end">
      <div>
        <h1 class="text-2xl font-bold leading-tight tracking-tight text-[var(--ink-primary)] sm:text-[1.875rem]">
          Mistake Patterns
        </h1>
        <p class="mt-1 text-sm text-[var(--ink-secondary)]">
          Explore confirmed mistakes in your analyzed games and revisit the positions.
        </p>
      </div>
      <div class="flex flex-wrap gap-2">
        <RouterLink to="/games">
          <Button variant="subtle" size="sm">
            <template #prefix><History class="h-4 w-4" /></template>
            My Games
          </Button>
        </RouterLink>
        <RouterLink to="/practice">
          <Button variant="outline" size="sm">
            <template #prefix><Target class="h-4 w-4" /></template>
            Practice
          </Button>
        </RouterLink>
      </div>
    </div>



    <StatusCard v-if="failure" kind="error" title="Could not read analysis cache" :description="failure" />

    <StatusCard
      v-else-if="!loading && games.length === 0"
      kind="empty"
      title="No games in your library yet"
      description="Play against the Java engine or import a PGN in My Games, then analyze it in Game Review."
    >
      <template #actions>
        <RouterLink to="/games"><Button variant="solid">Open My Games</Button></RouterLink>
      </template>
    </StatusCard>

    <StatusCard
      v-else-if="!loading && findings.length === 0"
      kind="empty"
      title="No supported patterns detected yet"
      description="Only missed mate-in-one, missed free captures, and exposed major pieces with confirmed evaluation loss (≥ 1.40 pawns) are reported."
    >
      <template #actions>
        <RouterLink to="/review"><Button variant="solid">Analyze a game</Button></RouterLink>
      </template>
    </StatusCard>

    <div v-else class="space-y-4">
      <section
        v-for="group in findings"
        :key="group.kind"
        class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-3"
      >
        <div class="flex flex-wrap items-start justify-between gap-2">
          <div>
            <div class="flex items-center gap-2">
              <h2 class="text-base font-semibold text-[var(--ink-primary)]">{{ PATTERN_CATALOG[group.kind].title }}</h2>
              <Badge :theme="group.games >= 2 ? 'amber' : 'gray'" variant="subtle" size="sm">
                {{ group.games >= 2 ? 'Recurring' : 'Single game' }}
              </Badge>
            </div>
            <p class="mt-1 text-xs text-[var(--ink-secondary)]">{{ PATTERN_CATALOG[group.kind].description }}</p>
          </div>
          <div class="text-right">
            <div class="tabular-nums text-xl font-semibold text-[var(--ink-primary)]">{{ group.occurrences }}</div>
            <div class="text-[11px] text-[var(--ink-muted)]">{{ group.games }} distinct game{{ group.games === 1 ? '' : 's' }}</div>
          </div>
        </div>

        <div class="space-y-2">
          <article
            v-for="ev in expanded.has(group.kind) ? group.evidence : group.evidence.slice(0, 5)"
            :key="ev.id"
            class="flex flex-col justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/60 p-3 sm:flex-row sm:items-center"
          >
            <div class="space-y-0.5 text-xs">
              <div>
                <strong class="font-mono text-[var(--ink-primary)]">{{ ev.number }} {{ ev.moveSan }}</strong>
                <span class="ml-2 text-[var(--ink-muted)]">{{ ev.gameTitle }}</span>
              </div>
              <p class="text-[var(--ink-secondary)]">{{ ev.explanation }}</p>
              <p class="text-[11px] text-[var(--ink-muted)]">
                Suggested: <strong>{{ ev.betterSan ?? 'See review' }}</strong>
                · {{ ev.lossCp !== null ? `${(ev.lossCp / 100).toFixed(2)} pawns` : 'Legal checkmate verified' }}
              </p>
            </div>
            <Button
              variant="subtle"
              size="sm"
              @click="router.push({ path: `/review/${encodeURIComponent(ev.gameId)}`, query: { ply: String(ev.ply) } })"
            >
              <template #prefix><Microscope class="h-3.5 w-3.5" /></template>
              Review
            </Button>
          </article>
        </div>

        <Button
          v-if="group.evidence.length > 5"
          variant="ghost"
          size="sm"
          @click="toggleExpand(group.kind)"
        >
          {{ expanded.has(group.kind) ? 'Show fewer' : `Show all ${group.occurrences} examples` }}
        </Button>
      </section>
    </div>
    <details class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5">
      <summary class="cursor-pointer text-sm font-semibold text-[var(--ink-primary)]">Analysis coverage</summary>
      <div class="mt-3 space-y-3">
        <span v-if="loading" class="block text-xs text-[var(--ink-muted)]" role="status">
          Scanning {{ report?.processedGames ?? 0 }} / {{ games.length }} games…
        </span>

        <div class="grid gap-3 sm:grid-cols-4">
          <div class="rounded-lg bg-[var(--surface-elevated)] p-3">
            <div class="tabular-nums text-xl font-semibold text-[var(--ink-primary)]">
              {{ report?.fullyScannedGames ?? 0 }} / {{ games.length }}
            </div>
            <div class="text-[11px] text-[var(--ink-muted)]">Games fully scanned</div>
          </div>
          <div class="rounded-lg bg-[var(--surface-elevated)] p-3">
            <div class="tabular-nums text-xl font-semibold text-[var(--ink-primary)]">{{ report?.gradedDecisions ?? 0 }}</div>
            <div class="text-[11px] text-[var(--ink-muted)]">Graded decisions</div>
          </div>
          <div class="rounded-lg bg-[var(--surface-elevated)] p-3">
            <div class="tabular-nums text-xl font-semibold text-[var(--ink-primary)]">{{ report?.confirmedErrors ?? 0 }}</div>
            <div class="text-[11px] text-[var(--ink-muted)]">Confirmed errors</div>
          </div>
          <div class="rounded-lg bg-[var(--surface-elevated)] p-3">
            <div class="tabular-nums text-xl font-semibold text-[var(--ink-primary)]">{{ report?.unverifiedDecisions ?? 0 }}</div>
            <div class="text-[11px] text-[var(--ink-muted)]">Awaiting deeper depth</div>
          </div>
        </div>

        <Progress v-if="games.length" :value="pct" size="sm" />
      </div>
    </details>
  </div>
</template>
