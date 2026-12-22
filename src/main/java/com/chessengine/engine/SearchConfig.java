package com.chessengine.engine;

/**
 * Configurable search policy flags enabling controlled ablation experiments.
 */
public record SearchConfig(
    boolean useTT,
    boolean usePVS,
    boolean useAspiration,
    boolean useKillers,
    boolean useHistory,
    boolean useSEE,
    boolean useLMR,
    boolean useNMP,
    boolean useCheckExtension,
    boolean useQSeePruning,
    int maxQuiescencePly
) {
    /** Exact reference mode: alpha-beta + Zobrist TT + killers, no speculative pruning. */
    public static final SearchConfig CONSERVATIVE = new SearchConfig(
        true, false, false, true, false, false, false, false, false, false, 8
    );

    /** Baseline without TT or ordering heuristics beyond MVV-LVA. */
    public static final SearchConfig PLAIN_AB = new SearchConfig(
        false, false, false, false, false, false, false, false, false, false, 8
    );

    /** Full search stack: eager SEE disabled after M3 ablation showed 19.5% faster d4 time with lazy Q-SEE only. */
    public static final SearchConfig FULL = new SearchConfig(
        true, true, true, true, true, false, true, true, true, true, 8
    );

    public SearchConfig withTT(boolean v) { return new SearchConfig(v, usePVS, useAspiration, useKillers, useHistory, useSEE, useLMR, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withPVS(boolean v) { return new SearchConfig(useTT, v, useAspiration, useKillers, useHistory, useSEE, useLMR, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withAspiration(boolean v) { return new SearchConfig(useTT, usePVS, v, useKillers, useHistory, useSEE, useLMR, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withKillers(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, v, useHistory, useSEE, useLMR, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withHistory(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, useKillers, v, useSEE, useLMR, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withSEE(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, useKillers, useHistory, v, useLMR, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withLMR(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, useKillers, useHistory, useSEE, v, useNMP, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withNMP(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, useKillers, useHistory, useSEE, useLMR, v, useCheckExtension, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withCheckExtension(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, useKillers, useHistory, useSEE, useLMR, useNMP, v, useQSeePruning, maxQuiescencePly); }
    public SearchConfig withQSeePruning(boolean v) { return new SearchConfig(useTT, usePVS, useAspiration, useKillers, useHistory, useSEE, useLMR, useNMP, useCheckExtension, v, maxQuiescencePly); }
}
