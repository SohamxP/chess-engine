<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { Chess } from 'chess.js';
import { Alert, Badge, Button, Select } from 'frappe-ui';
import { SkipBack, ChevronLeft, ChevronRight, SkipForward, ExternalLink } from 'lucide-vue-next';
import ChessBoard from '@/components/ChessBoard.vue';
import ProvenanceTag from '@/components/ProvenanceTag.vue';
import { labDataset, type TournamentMatch } from '@/data/labData';
import m7PgnRaw from '@benchmarks/milestone-m7/tapered_vs_baseline_15ms.pgn?raw';

const holdout = computed(() => labDataset.m10_audit.holdout_tournament_100ms);
const allMatches = computed<TournamentMatch[]>(() => [
  holdout.value,
  ...labDataset.tournaments.evaluation_m7,
  ...labDataset.tournaments.search_ablation_m6,
]);

const maxAggNps = computed(() => Math.max(...labDataset.parallel_scaling_m5.map((r) => r.agg_nps)));
const maxTtdSpeedup = computed(() => Math.max(4, ...labDataset.parallel_scaling_m5.map((r) => r.speedup_ttd)));

// ================= RECORDED PGN REPLAY =================
interface RecordedGame {
  id: string;
  label: string;
  white: string;
  black: string;
  opening: string;
  result: string;
  termination: string;
  fens: string[];
  moves: { from: string; to: string; uci: string; san: string }[];
}

function parseRecordedTournamentPgn(raw: string): RecordedGame[] {
  const blocks = raw.split(/\n(?=\[Event )/).map((b) => b.trim()).filter(Boolean);
  const out: RecordedGame[] = [];
  for (let i = 0; i < Math.min(8, blocks.length); i++) {
    const b = blocks[i];
    const tag = (name: string) => b.match(new RegExp(`\\[${name} "([^"]*)"\\]`))?.[1] ?? '';
    const white = tag('White');
    const black = tag('Black');
    const opening = tag('Opening') || `Game ${i + 1}`;
    const result = tag('Result') || '*';
    const termination = tag('Termination') || '';
    const body = b.replace(/^\[[^\]]+\]\s*$/gm, '').trim();
    const tokens = body.split(/\s+/).filter((t) => /^[a-h][1-8][a-h][1-8][qrbnQRBN]?$/.test(t));
    if (!tokens.length) continue;

    const chess = new Chess();
    const fens: string[] = [chess.fen()];
    const moves: RecordedGame['moves'] = [];
    for (const uci of tokens) {
      const m = chess.move({
        from: uci.slice(0, 2),
        to: uci.slice(2, 4),
        ...(uci.length === 5 ? { promotion: uci[4].toLowerCase() } : {}),
      });
      if (!m) break;
      moves.push({ from: m.from, to: m.to, uci, san: m.san });
      fens.push(chess.fen());
    }
    out.push({
      id: String(i),
      label: `R${tag('Round') || i + 1}: ${opening} (${white} vs ${black}, ${result})`,
      white,
      black,
      opening,
      result,
      termination,
      fens,
      moves,
    });
  }
  return out;
}

const recordedGames = parseRecordedTournamentPgn(m7PgnRaw);
const selectedGameId = ref(recordedGames[1]?.id ?? recordedGames[0]?.id ?? '0');
const replayPly = ref(0);

const activeGame = computed(() => recordedGames.find((g) => g.id === selectedGameId.value) ?? recordedGames[0]);
const activeFen = computed(() => activeGame.value?.fens[replayPly.value] ?? 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
const activeLastMove = computed(() => {
  if (!activeGame.value || replayPly.value === 0) return null;
  const m = activeGame.value.moves[replayPly.value - 1];
  return m ? { from: m.from, to: m.to, promotion: null } : null;
});

watch(selectedGameId, () => {
  replayPly.value = 0;
});

const evalMicro = computed(() => labDataset.tournaments.eval_micro_m7 as Record<string, Record<string, number> | number | string>);
</script>

<template>
  <div class="space-y-8">
    <div class="space-y-2">
      <div class="flex flex-wrap items-center gap-2">
        <Badge theme="green" variant="subtle" size="sm">Inside the Engine · Strength &amp; Scaling</Badge>
        <ProvenanceTag kind="recorded" label="Apple M4 · M5/M6/M7/M10 Matches" />
        <a
          href="https://github.com/SohamxP/chess-engine/tree/main/docs/benchmarks/milestone-m7"
          target="_blank"
          rel="noreferrer"
          class="inline-flex items-center gap-1 text-xs text-[var(--accent-primary)] hover:underline"
        >
          Raw PGNs &amp; JSON
          <ExternalLink class="h-3 w-3" />
        </a>
      </div>
      <h1 class="text-2xl font-semibold tracking-tight text-[var(--ink-primary)] sm:text-3xl">
        Playing Strength &amp; Parallel Search Lab
      </h1>
      <p class="max-w-3xl text-sm text-[var(--ink-secondary)]">
        Paired-opening self-play tournaments with reversed colors, evaluation ablation, recorded game replay,
        and bounded Lazy SMP thread scaling measurements.
      </p>
    </div>

    <Alert
      theme="amber"
      variant="subtle"
      title="Important rating &amp; sample-size caveat"
      description="All relative Elo values below come from local PlySense-vs-PlySense paired-opening matches. They are NOT FIDE or Chess.com ratings. Native stockfish, cutechess-cli, and fastchess are not installed locally, and small samples (24–40 games) produce wide asymmetric logistic 95% confidence intervals."
    />

    <!-- M10 Holdout Card -->
    <section class="rounded-xl border border-[var(--accent-primary)]/40 bg-[var(--surface-card)] p-5">
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div class="space-y-1">
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-lg font-semibold text-[var(--ink-primary)]">M10 Unseen Holdout Tournament</h2>
            <Badge theme="green" variant="subtle" size="sm">12 paired openings × 2 colors</Badge>
          </div>
          <p class="text-xs text-[var(--ink-secondary)]">
            <code class="font-mono">FULL+TAPERED</code> vs <code class="font-mono">CONSERVATIVE+BASELINE</code> at {{ holdout.movetime_ms ?? holdout.budget }} ms/move ·
            0 illegal moves · 0 crashes.
          </p>
        </div>
        <div class="flex flex-wrap gap-6 tabular-nums">
          <div>
            <div class="text-3xl font-semibold text-[var(--ink-primary)]">{{ holdout.W }}–{{ holdout.D }}–{{ holdout.L }}</div>
            <div class="text-[11px] text-[var(--ink-muted)]">W / D / L ({{ holdout.score_pct }}%)</div>
          </div>
          <div>
            <div class="text-3xl font-semibold text-[var(--accent-primary)]">+{{ holdout.rel_elo.toFixed(1) }}</div>
            <div class="text-[11px] text-[var(--ink-muted)]">
              Rel. Elo 95% CI [+{{ holdout.elo_ci95_low?.toFixed(1) }}, +{{ holdout.elo_ci95_high?.toFixed(1) }}]
            </div>
          </div>
        </div>
      </div>
      <p class="mt-3 text-[11px] text-[var(--ink-muted)]">
        Paired-cluster standard error: <code class="font-mono">{{ holdout.paired_se }}</code>. Wide upper bound reflects near-ceiling score (22/24 wins) on a small 24-game sample.
      </p>
    </section>

    <!-- All Paired Matches W/D/L -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Fixed-Time vs Fixed-Node Paired Tournaments</h2>
        <span class="text-xs text-[var(--ink-muted)]">Fixed-node matches prove search-tree &amp; eval quality beyond raw NPS</span>
      </div>

      <div class="space-y-3">
        <div
          v-for="m in allMatches"
          :key="m.match"
          class="rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40 p-3.5 space-y-2"
        >
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
            <div class="flex flex-wrap items-center gap-2">
              <strong class="font-mono text-[var(--ink-primary)]">{{ m.match }}</strong>
              <Badge :theme="m.mode === 'nodes' ? 'blue' : 'gray'" variant="subtle" size="sm">
                {{ m.mode === 'nodes' ? `${((m.budget ?? 0) / 1000).toFixed(0)}K nodes/move` : `${m.budget ?? m.movetime_ms} ms/move` }}
              </Badge>
            </div>
            <div class="tabular-nums font-mono text-[var(--ink-primary)]">
              <strong>+{{ m.rel_elo.toFixed(1) }}</strong> rel. Elo
              <span class="text-[var(--ink-muted)]">
                ({{ m.elo_ci95_low !== undefined ? `[+${m.elo_ci95_low.toFixed(0)}, +${m.elo_ci95_high?.toFixed(0)}]` : `±${m.ci95?.toFixed(0)}` }})
              </span>
            </div>
          </div>

          <!-- W / D / L bar -->
          <div class="flex h-3 w-full overflow-hidden rounded-full bg-[var(--surface-muted)]" role="img" :aria-label="`${m.W} wins, ${m.D} draws, ${m.L} losses`">
            <div class="bg-emerald-600" :style="{ width: `${(m.W / m.games) * 100}%` }" />
            <div class="bg-zinc-400" :style="{ width: `${(m.D / m.games) * 100}%` }" />
            <div class="bg-red-500" :style="{ width: `${(m.L / m.games) * 100}%` }" />
          </div>

          <div class="flex flex-wrap justify-between text-[11px] tabular-nums text-[var(--ink-secondary)]">
            <span>
              <span class="text-emerald-700 dark:text-emerald-400">{{ m.W }}W</span> ·
              <span>{{ m.D }}D</span> ·
              <span class="text-red-700 dark:text-red-400">{{ m.L }}L</span>
              ({{ m.score_pct }}% across {{ m.games }} games)
            </span>
            <span class="font-mono text-[var(--ink-muted)]">{{ m.verdict }} · {{ m.illegal }} illegal · {{ m.crashes }} crashes</span>
          </div>
        </div>
      </div>

      <div v-if="evalMicro" class="rounded-lg bg-[var(--surface-elevated)] p-3 text-xs text-[var(--ink-secondary)]">
        <strong class="text-[var(--ink-primary)]">M7 Evaluation Microbenchmark (kiwipete, 100K calls):</strong>
        <code class="ml-1 font-mono">{{ JSON.stringify(evalMicro) }}</code>
      </div>
    </section>

    <!-- Recorded PGN Replay -->
    <section v-if="activeGame" class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Recorded Tournament Game Replay</h2>
            <ProvenanceTag kind="recorded" label="milestone-m7/tapered_vs_baseline_15ms.pgn" />
          </div>
          <p class="mt-1 text-xs text-[var(--ink-secondary)]">
            Replay real games produced by <code class="font-mono">TournamentHarness.java</code> (first 8 games shown).
          </p>
        </div>
        <div class="w-full sm:w-80">
          <Select
            aria-label="Tournament game"
            v-model="selectedGameId"
            :options="recordedGames.map((g) => ({ label: g.label, value: g.id }))"
          />
        </div>
      </div>

      <div class="grid items-start gap-6 lg:grid-cols-12">
        <div class="mx-auto w-full max-w-[400px] space-y-2 lg:col-span-5">
          <ChessBoard
            :fen="activeFen"
            :last-move="activeLastMove"
            :interactive="false"
            aria-label="Recorded tournament game replay board"
          />
          <div class="flex items-center justify-between rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)] px-2 py-1.5">
            <div class="flex gap-1">
              <Button variant="ghost" size="sm" aria-label="First move" :disabled="replayPly === 0" @click="replayPly = 0">
                <template #icon><SkipBack class="h-4 w-4" /></template>
              </Button>
              <Button variant="ghost" size="sm" aria-label="Previous move" :disabled="replayPly === 0" @click="replayPly -= 1">
                <template #icon><ChevronLeft class="h-4 w-4" /></template>
              </Button>
            </div>
            <span class="tabular-nums font-mono text-xs">{{ replayPly }} / {{ activeGame.moves.length }}</span>
            <div class="flex gap-1">
              <Button variant="ghost" size="sm" aria-label="Next move" :disabled="replayPly >= activeGame.moves.length" @click="replayPly += 1">
                <template #icon><ChevronRight class="h-4 w-4" /></template>
              </Button>
              <Button variant="ghost" size="sm" aria-label="Last move" :disabled="replayPly >= activeGame.moves.length" @click="replayPly = activeGame.moves.length">
                <template #icon><SkipForward class="h-4 w-4" /></template>
              </Button>
            </div>
          </div>
        </div>

        <div class="space-y-3 lg:col-span-7">
          <div class="flex flex-wrap gap-2 text-xs">
            <Badge theme="gray" variant="subtle" size="sm">White: {{ activeGame.white }}</Badge>
            <Badge theme="gray" variant="subtle" size="sm">Black: {{ activeGame.black }}</Badge>
            <Badge theme="blue" variant="subtle" size="sm">Result: {{ activeGame.result }}</Badge>
            <Badge v-if="activeGame.termination" theme="gray" variant="outline" size="sm">{{ activeGame.termination }}</Badge>
          </div>
          <div class="max-h-[300px] overflow-y-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--surface-elevated)]/40 p-3">
            <div class="flex flex-wrap gap-1 font-mono text-xs">
              <button
                v-for="(m, idx) in activeGame.moves"
                :key="idx"
                type="button"
                class="rounded px-1.5 py-0.5 transition-colors"
                :class="
                  replayPly === idx + 1
                    ? 'bg-[var(--accent-primary)] font-semibold text-[var(--accent-text)]'
                    : 'text-[var(--ink-primary)] hover:bg-[var(--surface-muted)]'
                "
                @click="replayPly = idx + 1"
              >
                <span v-if="idx % 2 === 0" class="mr-0.5 text-[var(--ink-muted)]">{{ Math.floor(idx / 2) + 1 }}.</span>{{ m.san }}
              </button>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- Parallel Search Scaling -->
    <section class="rounded-xl border border-[var(--border-subtle)] bg-[var(--surface-card)] p-5 space-y-4">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-lg font-semibold text-[var(--ink-primary)]">Parallel Search Scaling (Lazy SMP, Depth 8)</h2>
            <ProvenanceTag kind="recorded" label="milestone-m5/parallel_scaling.csv" />
          </div>
          <p class="mt-1 text-xs text-[var(--ink-secondary)]">
            Apple M4 (4P + 6E cores), median of 3 runs across 4 positions. Aggregate NPS scales far faster than real time-to-depth speedup.
          </p>
        </div>
      </div>

      <div class="space-y-3">
        <div
          v-for="r in labDataset.parallel_scaling_m5"
          :key="r.threads"
          class="rounded-lg border border-[var(--border-subtle)] p-3.5 space-y-2 text-xs"
        >
          <div class="flex flex-wrap items-center justify-between gap-2">
            <strong class="font-mono text-sm text-[var(--ink-primary)]">{{ r.threads }} thread{{ r.threads === 1 ? '' : 's' }}</strong>
            <span class="tabular-nums font-mono text-[var(--ink-secondary)]">
              {{ r.total_ms.toFixed(1) }} ms · TTD <strong>{{ r.speedup_ttd.toFixed(3) }}×</strong> ·
              NPS eff {{ (r.nps_efficiency * 100).toFixed(1) }}% · cancel {{ r.cancel_latency_ms.toFixed(2) }} ms
            </span>
          </div>

          <div class="space-y-1">
            <div class="flex items-center gap-2">
              <span class="w-24 text-[11px] text-[var(--ink-muted)]">Agg. NPS</span>
              <div class="h-2.5 flex-1 overflow-hidden rounded-full bg-[var(--surface-muted)]">
                <div class="h-full rounded-full bg-blue-500" :style="{ width: `${(r.agg_nps / maxAggNps) * 100}%` }" />
              </div>
              <span class="w-20 text-right font-mono">{{ (r.agg_nps / 1e6).toFixed(2) }}M</span>
            </div>
            <div class="flex items-center gap-2">
              <span class="w-24 text-[11px] text-[var(--ink-muted)]">TTD Speedup</span>
              <div class="h-2.5 flex-1 overflow-hidden rounded-full bg-[var(--surface-muted)]">
                <div class="h-full rounded-full bg-[var(--accent-primary)]" :style="{ width: `${(r.speedup_ttd / maxTtdSpeedup) * 100}%` }" />
              </div>
              <span class="w-20 text-right font-mono">{{ r.speedup_ttd.toFixed(2) }}× / 4×</span>
            </div>
          </div>
        </div>
      </div>

      <div class="grid gap-3 md:grid-cols-2 text-xs">
        <div class="rounded-lg bg-[var(--surface-elevated)] p-3.5">
          <strong class="text-[var(--ink-primary)]">Why NPS ≠ Speedup</strong>
          <p class="mt-1 leading-relaxed text-[var(--ink-secondary)]">
            At depth 8 with minimal root diversification, identical Lazy SMP workers traverse heavily overlapping subtrees.
            Going from 1 → 8 threads boosted aggregate NPS <strong>4.9×</strong> (6.16M → 30.34M), but only cut time-to-depth by <strong>1.15×</strong> (320 → 278 ms).
          </p>
        </div>
        <div class="rounded-lg bg-[var(--surface-elevated)] p-3.5">
          <strong class="text-[var(--ink-primary)]">Why REST API stays single-threaded</strong>
          <p class="mt-1 leading-relaxed text-[var(--ink-secondary)]">
            In a web service, concurrent HTTP requests naturally saturate CPU cores with 100% useful work.
            Burning 8 threads for a 1.15× TTD gain wastes capacity; <code class="font-mono">ParallelSearch</code> remains opt-in via UCI <code class="font-mono">Threads</code>.
          </p>
        </div>
      </div>
    </section>
  </div>
</template>
