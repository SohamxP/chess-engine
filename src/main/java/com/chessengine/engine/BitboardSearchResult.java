package com.chessengine.engine;

/** Result of a {@link BitboardSearch}, including PV and diagnostic counters. */
public record BitboardSearchResult(
    int bestMove,
    int scoreCp,
    int depth,
    int selDepth,
    long nodes,
    long qNodes,
    long cutoffs,
    long ttHits,
    long ttCutoffs,
    int[] pv,
    boolean aborted,
    long elapsedNanos
) {
    public String bestMoveUci() {
        return bestMove == 0 ? "0000" : BitMove.toUci(bestMove);
    }

    public String pvUci() {
        if (pv == null || pv.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pv.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(BitMove.toUci(pv[i]));
        }
        return sb.toString();
    }

    public double nps() {
        return elapsedNanos > 0 ? nodes * 1_000_000_000.0 / elapsedNanos : 0.0;
    }
}
