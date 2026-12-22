import rawDataset from '@benchmarks/lab_datasets.json';

export interface PerftRow {
  id: string;
  depth: number;
  nodes: number;
  m1_ms: number | null;
  m1_nps: number | null;
  m1_alloc_bytes: number | null;
  m2b_ms: number;
  m2b_nps: number;
  m2b_alloc_bytes: number;
}

export interface SearchAblationRow {
  config: string;
  total_ms: number;
  total_nodes: number;
  q_share: number;
  tt_hits: number;
  tt_cutoffs: number;
  ebf_ratio: number;
  move_agree_32: number;
  nps: number;
}

export interface TtSweepRow {
  tt_mib: number;
  fill_pct: number;
  total_ms: number;
  hit_rate: number;
  collisions: number;
  nps: number;
}

export interface ParallelScalingRow {
  threads: number;
  total_ms: number;
  speedup_ttd: number;
  agg_nps: number;
  nps_efficiency: number;
  cancel_latency_ms: number;
}

export interface H2hCorpusRow {
  label: string;
  depth: string;
  cases: string;
  median_case_ms: string;
  p95_case_ms: string;
  total_sum_ms: string;
  total_nodes: string;
  total_bytes: string;
  bytes_per_node: string;
  nps: string;
  gc_count: string;
  gc_ms: string;
}

export interface TournamentMatch {
  match: string;
  mode: string;
  budget: number;
  games: number;
  W: number;
  D: number;
  L: number;
  illegal: number;
  crashes: number;
  score_pct: number;
  rel_elo: number;
  ci95?: number;
  elo_ci95_low?: number;
  elo_ci95_high?: number;
  paired_se?: number;
  verdict: string;
  nodes_a?: number;
  nodes_b?: number;
  openings?: number;
  movetime_ms?: number;
  note?: string;
}

export interface PythonChessDiff {
  reference: string;
  seed: string;
  seed_positions: number;
  positions_checked: number;
  en_passant_positions: number;
  promotion_positions: number;
  castling_positions: number;
  checkmate_positions: number;
  stalemate_positions: number;
  mismatches: number;
  status: string;
}

export interface RejectedExperiment {
  experiment: string;
  reason: string;
}

export const labDataset = rawDataset as unknown as {
  schema_version: string;
  provenance: string;
  environment: Record<string, unknown>;
  m1_baseline_summary: Record<string, unknown>;
  perft_comparison: PerftRow[];
  search_ablation_depth4: SearchAblationRow[];
  jvm_memory_m4: {
    before_alloc_bytes_per_node: number;
    after_alloc_bytes_per_node: number;
    before_gc_pauses: number;
    after_gc_pauses: number;
    before_nps: number;
    after_nps: number;
    tt_sweep: TtSweepRow[];
    depth6_forks: { p50_ms: number; mean_ms: number; sd_ms: number; p50_nps: number; gc_count: number }[];
  };
  parallel_scaling_m5: ParallelScalingRow[];
  tournaments: {
    note: string;
    search_ablation_m6: TournamentMatch[];
    evaluation_m7: TournamentMatch[];
    eval_micro_m7: Record<string, unknown>;
  };
  service_reliability: {
    note: string;
    mixed_api_m1: Record<string, unknown>[];
    mixed_api_m8: Record<string, unknown>[];
    saturation_m8: {
      note: string;
      server_config: Record<string, unknown>;
      phases: Record<string, unknown>[];
      final_metrics: Record<string, unknown>;
    };
    open_loop_pure_search_m10: {
      note: string;
      slo_latency_ms: number;
      phases: Record<string, unknown>[];
      final_metrics: Record<string, unknown>;
    };
    open_loop_middlegame_saturation_m10: {
      note: string;
      slo_latency_ms: number;
      server_config: Record<string, unknown>;
      phases: Record<string, unknown>[];
      final_metrics: Record<string, unknown>;
    };
  };
  m10_audit: {
    h2h_c8ee578_vs_final_3forks: {
      orig: H2hCorpusRow[][];
      base: H2hCorpusRow[][];
      tap: H2hCorpusRow[][];
    };
    holdout_tournament_100ms: TournamentMatch;
    python_chess_differential: PythonChessDiff;
    tt_jmm_upgrade_xor_vs_stamped: {
      xor_before: H2hCorpusRow[];
      stamped_after: H2hCorpusRow[];
    };
    aggregation_correction: string;
    median_depth4_speedup: string;
  };
  rejected_or_deferred: RejectedExperiment[];
};

export function median(values: number[]): number {
  if (!values.length) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 === 0 ? (sorted[mid - 1] + sorted[mid]) / 2 : sorted[mid];
}

export function getDepth4ForkSummary(key: 'orig' | 'base' | 'tap') {
  const forks = labDataset.m10_audit.h2h_c8ee578_vs_final_3forks[key];
  const d4Rows = forks.map((rows) => rows.find((r) => Number(r.depth) === 4)).filter((r): r is H2hCorpusRow => Boolean(r));
  return {
    medianCaseMs: median(d4Rows.map((r) => Number(r.median_case_ms))),
    p95CaseMs: median(d4Rows.map((r) => Number(r.p95_case_ms))),
    totalSumMs: median(d4Rows.map((r) => Number(r.total_sum_ms))),
    totalNodes: median(d4Rows.map((r) => Number(r.total_nodes))),
    totalBytes: median(d4Rows.map((r) => Number(r.total_bytes))),
    bytesPerNode: median(d4Rows.map((r) => Number(r.bytes_per_node))),
    nps: median(d4Rows.map((r) => Number(r.nps))),
    gcCount: median(d4Rows.map((r) => Number(r.gc_count))),
    gcMs: median(d4Rows.map((r) => Number(r.gc_ms))),
  };
}

/** Derive the exact headline evidence directly from canonical M4 & M10 artifacts. */
export function computeHeadlineEvidence() {
  const orig = getDepth4ForkSummary('orig');
  const base = getDepth4ForkSummary('base');
  const tap = getDepth4ForkSummary('tap');

  const m4Before = labDataset.jvm_memory_m4.before_alloc_bytes_per_node;
  const m4After = labDataset.jvm_memory_m4.after_alloc_bytes_per_node;
  const m4ReductionPct = ((m4Before - m4After) / m4Before) * 100;

  const pyDiff = labDataset.m10_audit.python_chess_differential;
  const holdout = labDataset.m10_audit.holdout_tournament_100ms;

  return {
    orig,
    base,
    tap,
    origP50: orig.medianCaseMs,
    tapP50: tap.medianCaseMs,
    medianSpeedupX: tap.medianCaseMs > 0 ? orig.medianCaseMs / tap.medianCaseMs : 0,
    totalSpeedupX: tap.totalSumMs > 0 ? orig.totalSumMs / tap.totalSumMs : 0,
    p95SpeedupX: tap.p95CaseMs > 0 ? orig.p95CaseMs / tap.p95CaseMs : 0,
    npsSpeedupX: orig.nps > 0 ? tap.nps / orig.nps : 0,
    allocReductionPctD4: orig.bytesPerNode > 0 ? ((orig.bytesPerNode - tap.bytesPerNode) / orig.bytesPerNode) * 100 : 0,
    m4Before,
    m4After,
    m4ReductionPct,
    pyChecked: pyDiff.positions_checked,
    pyMismatches: pyDiff.mismatches,
    pyReference: pyDiff.reference,
    pySeed: pyDiff.seed,
    holdoutGames: holdout.games,
    holdoutWins: holdout.W,
    holdoutDraws: holdout.D,
    holdoutLosses: holdout.L,
    holdoutScorePct: holdout.score_pct,
    holdoutRelElo: holdout.rel_elo,
    holdoutCiLow: holdout.elo_ci95_low ?? null,
    holdoutCiHigh: holdout.elo_ci95_high ?? null,
    holdoutMoveTimeMs: holdout.movetime_ms ?? holdout.budget,
    holdoutPairedSe: holdout.paired_se ?? null,
  };
}
