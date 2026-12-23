<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { RouterLink, useRouter } from 'vue-router';
import { Alert, Badge, Button, Dialog, Textarea } from 'frappe-ui';
import { Download, Upload, Trash2, Microscope, Plus, Play } from 'lucide-vue-next';
import StatusCard from '@/components/StatusCard.vue';
import { downloadPgn, type ArchivedGame } from '@/lib/archive';
import { resultScore, statusLabel } from '@/lib/chess';
import {
  deleteLibraryGame,
  exportGameLibraryBackup,
  importLibraryPgn,
  loadGameLibrary,
  MAX_BACKUP_BYTES,
  restoreGameLibraryBackup,
} from '@/lib/gameLibrary';
import { parsePgnBatch, type PgnPreview } from '@/lib/pgnImport';

import { evaluationCacheKey, readCachedEvaluationBatch } from '@/lib/analysisCache';
import { REVIEW_BASE_DEPTH } from '@/lib/review';

const router = useRouter();
const games = ref<ArchivedGame[]>([]);
const ready = ref(false);
const error = ref<string | null>(null);
const message = ref<string | null>(null);
const working = ref(false);
const visible = ref(24);
const pendingDelete = ref<ArchivedGame | null>(null);

const shownGames = computed(() => games.value.slice(0, visible.value));
const analyzedFinalPositions = ref(new Set<string>());
watch(shownGames, async (items, _, onCleanup) => {
  let current = true;
  onCleanup(() => { current = false; });
  const fens = items.map(item => item.game.fen);
  const scores = await readCachedEvaluationBatch(fens, [REVIEW_BASE_DEPTH]);
  if (current) analyzedFinalPositions.value = new Set(fens.filter(fen =>
    scores.has(evaluationCacheKey(fen, REVIEW_BASE_DEPTH))));
});

// PGN Import state
const pgnText = ref('');
const pgnPreview = ref<PgnPreview | null>(null);
const pgnError = ref<string | null>(null);
const selectedPgnIds = ref<Set<string>>(new Set());

async function refresh() {
  try {
    games.value = await loadGameLibrary();
    error.value = null;
  } catch (err) {
    error.value = err instanceof Error ? err.message : 'Could not open IndexedDB game library.';
  } finally {
    ready.value = true;
  }
}

function previewPgn() {
  pgnError.value = null;
  pgnPreview.value = null;
  if (!pgnText.value.trim()) {
    pgnError.value = 'Paste one or more PGN games first.';
    return;
  }
  const result = parsePgnBatch(pgnText.value);
  pgnPreview.value = result;
  selectedPgnIds.value = new Set(result.games.map((g) => g.game.id));
  if (!result.games.length && result.errors.length) {
    pgnError.value = result.errors[0].message;
  }
}

function togglePgn(id: string) {
  const next = new Set(selectedPgnIds.value);
  if (next.has(id)) next.delete(id);
  else next.add(id);
  selectedPgnIds.value = next;
}

async function importSelected() {
  if (!pgnPreview.value || !selectedPgnIds.value.size) return;
  working.value = true;
  message.value = null;
  try {
    const choices = pgnPreview.value.games
      .filter((g) => selectedPgnIds.value.has(g.game.id))
      .map((parsed) => ({
        parsed: JSON.parse(JSON.stringify(parsed)) as typeof parsed,
        humanWhite: true,
      }));
    const res = await importLibraryPgn(choices);
    games.value = res.games;
    message.value = `Imported ${res.imported} game${res.imported === 1 ? '' : 's'} (${res.duplicates} duplicate, ${res.full} skipped at capacity).`;
    pgnText.value = '';
    pgnPreview.value = null;
    selectedPgnIds.value = new Set();
  } catch (err) {
    pgnError.value = err instanceof Error ? err.message : 'PGN import failed.';
  } finally {
    working.value = false;
  }
}

async function exportBackup() {
  working.value = true;
  message.value = null;
  try {
    const json = await exportGameLibraryBackup();
    const blob = new Blob([json], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `plysense-backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
    message.value = 'Backup JSON downloaded.';
  } catch (err) {
    error.value = err instanceof Error ? err.message : 'Could not export backup.';
  } finally {
    working.value = false;
  }
}

async function handleRestore(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;
  if (file.size > MAX_BACKUP_BYTES) {
    error.value = 'Backup exceeds the 50 MB import limit.';
    return;
  }
  working.value = true;
  message.value = null;
  try {
    const res = await restoreGameLibraryBackup(await file.text());
    games.value = res.games;
    message.value = `Restored ${res.gamesImported} games, ${res.cardsImported} training cards, and ${res.evaluationsImported} cached evaluations (${res.gamesSkipped} skipped).`;
  } catch (err) {
    error.value = err instanceof Error ? err.message : 'Could not restore backup.';
  } finally {
    working.value = false;
  }
}

async function confirmDelete() {
  if (!pendingDelete.value) return;
  const id = pendingDelete.value.id;
  pendingDelete.value = null;
  try {
    games.value = await deleteLibraryGame(id);
    message.value = 'Game removed from local library.';
  } catch (err) {
    error.value = err instanceof Error ? err.message : 'Could not remove game.';
  }
}

function formatDate(iso: string) {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? 'Unknown' : d.toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' });
}

onMounted(() => void refresh());
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-end">
      <div>
        <h1 class="text-2xl font-bold leading-tight tracking-tight text-[var(--ink-primary)] sm:text-[1.875rem]">My Games</h1>
        <p class="mt-1 text-sm text-[var(--ink-secondary)]">
          Your games are saved on this device.
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <Badge theme="gray" variant="subtle" size="md">{{ ready ? `${games.length} saved` : 'Loading…' }}</Badge>
        <Button variant="subtle" size="sm" :disabled="!ready || working" @click="exportBackup">
          <template #prefix><Download class="h-4 w-4" /></template>
          Export JSON backup
        </Button>
        <label class="inline-flex cursor-pointer items-center gap-1.5 rounded-md border border-[var(--border-subtle)] bg-[var(--surface-card)] px-3 py-1.5 text-sm font-medium text-[var(--ink-primary)] hover:bg-[var(--surface-elevated)]">
          <Upload class="h-4 w-4" aria-hidden="true" />
          Restore backup
          <input type="file" accept=".json,application/json" class="sr-only" :disabled="!ready || working" @change="handleRestore" />
        </label>
      </div>
    </div>

    <Alert v-if="error" theme="red" variant="subtle" title="Library error" :description="error" />
    <div v-if="message" role="status" class="rounded-lg border border-[var(--border-subtle)] bg-[var(--accent-soft)] px-4 py-2.5 text-sm text-[var(--ink-primary)]">
      {{ message }}
    </div>

    <!-- PGN Import -->
    <details class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-3">
      <summary class="cursor-pointer font-medium">Import PGN</summary>
      <div class="flex items-center justify-between gap-2">
        <div>

          <p class="text-xs text-[var(--ink-secondary)]">
            Paste PGN games from Chess.com, Lichess, or anywhere else (up to 50 games / batch).
          </p>
        </div>
      </div>

      <Textarea
        v-model="pgnText"
        :rows="4"
        placeholder="[Event &quot;Casual&quot;]&#10;[White &quot;You&quot;]&#10;[Black &quot;Opponent&quot;]&#10;&#10;1. e4 e5 2. Nf3 Nc6 ..."
      />

      <div class="flex flex-wrap items-center gap-2">
        <Button variant="solid" size="sm" :disabled="!pgnText.trim() || working" @click="previewPgn">
          <template #prefix><Plus class="h-4 w-4" /></template>
          Preview PGN
        </Button>
        <Button
          v-if="pgnPreview && selectedPgnIds.size"
          variant="outline"
          size="sm"
          :disabled="working"
          @click="importSelected"
        >
          Import {{ selectedPgnIds.size }} selected game{{ selectedPgnIds.size === 1 ? '' : 's' }}
        </Button>
      </div>

      <p v-if="pgnError" role="alert" class="text-xs text-red-600 dark:text-red-400">{{ pgnError }}</p>

      <div v-if="pgnPreview?.games.length" class="space-y-1.5 rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)] p-3">
        <label
          v-for="item in pgnPreview.games"
          :key="item.game.id"
          class="flex cursor-pointer items-center justify-between gap-2 rounded px-2 py-1.5 text-xs hover:bg-[var(--surface-muted)]"
        >
          <span class="flex items-center gap-2">
            <input type="checkbox" :checked="selectedPgnIds.has(item.game.id)" @change="togglePgn(item.game.id)" />
            <strong class="text-[var(--ink-primary)]">{{ item.source.white }} vs. {{ item.source.black }}</strong>
            <span class="text-[var(--ink-muted)]">{{ item.game.moveHistory.length }} plies</span>
          </span>
          <span class="text-[var(--ink-muted)]">{{ resultScore(item.game) ?? 'Unfinished' }}</span>
        </label>
      </div>
    </details>

    <!-- Game List -->
    <StatusCard v-if="!ready" kind="loading" title="Opening your game library" />

    <StatusCard
      v-else-if="games.length === 0"
      kind="empty"
      title="No saved games yet"
      description="Play against the PlySense Java engine or import a PGN above to start reviewing."
    >
      <template #actions>
        <RouterLink to="/play">
          <Button variant="solid">
            <template #prefix><Play class="h-4 w-4" /></template>
            Play chess
          </Button>
        </RouterLink>
      </template>
    </StatusCard>

    <div v-else class="space-y-4">
      <div class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
        <article
          v-for="item in shownGames"
          :key="item.id"
          class="flex flex-col rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-4"
        >
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <div class="text-[11px] text-[var(--ink-muted)]">{{ formatDate(item.savedAt) }}</div>
              <h3 class="mt-0.5 truncate text-sm font-semibold text-[var(--ink-primary)]">
                {{ item.source ? `${item.source.white} vs. ${item.source.black}` : 'You vs. PlySense Java Engine' }}
              </h3>
            </div>
            <Badge :theme="resultScore(item.game) ? 'blue' : 'gray'" variant="subtle" size="sm">
              {{ resultScore(item.game) ?? 'Open' }}
            </Badge>
          </div>
          <p class="mt-2 text-xs text-[var(--ink-secondary)]">
            {{ statusLabel(item.game) }} · {{ item.game.moveHistory.length }} plies
            <span v-if="analyzedFinalPositions.has(item.game.fen)"> · Final position analyzed</span>
          </p>
          <p class="mt-0.5 text-[11px] text-[var(--ink-muted)]">
            {{ item.source ? `PGN import · ${item.source.event}` : `Depth ${item.game.depth}` }} · Playing {{ item.game.humanWhite ? 'White' : 'Black' }}
          </p>
          <div class="mt-4 flex flex-wrap gap-2 pt-1">
            <Button variant="solid" size="sm" @click="router.push(`/review/${encodeURIComponent(item.id)}`)">
              <template #prefix><Microscope class="h-3.5 w-3.5" /></template>
              Review
            </Button>
            <Button variant="subtle" size="sm" @click="downloadPgn(item.game, item.savedAt, item.source)">
              PGN
            </Button>
            <Button variant="ghost" size="sm" aria-label="Remove game" @click="pendingDelete = item">
              <template #icon><Trash2 class="h-3.5 w-3.5 text-red-600 dark:text-red-400" /></template>
            </Button>
          </div>
        </article>
      </div>

      <div v-if="visible < games.length" class="flex justify-center">
        <Button variant="subtle" @click="visible += 24">
          Show more ({{ games.length - visible }} remaining)
        </Button>
      </div>
    </div>

    <Dialog
      :model-value="pendingDelete !== null"
      title="Remove saved game?" size="sm"
      @update:model-value="if (!$event) pendingDelete = null;"
    >
      <template #default>
        <p class="text-sm text-[var(--ink-secondary)]">
          Remove {{ pendingDelete?.source ? pendingDelete.source.white + ' vs. ' + pendingDelete.source.black : 'You vs. PlySense Java Engine' }} from this device? Export a JSON backup first if you want to keep it.
        </p>
      </template>
      <template #actions>
        <div class="flex justify-end gap-2">
          <Button variant="subtle" @click="pendingDelete = null">Cancel</Button>
          <Button variant="solid" theme="red" @click="confirmDelete">Remove</Button>
        </div>
      </template>
    </Dialog>
  </div>
</template>
