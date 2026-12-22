package com.chessengine.engine;

/**
 * Fast bitboard position evaluator.
 * Default mode reproduces {@link com.chessengine.ai.PositionEvaluator} identically
 * so M3 isolates search-algorithm gains with zero evaluation confounding.
 * M7 upgrades evaluation via a pluggable evaluator interface.
 */
public interface BitboardEvaluator {
    int[] PIECE_VALUE = { 100, 320, 330, 500, 900, 0, 100, 320, 330, 500, 900, 0 };

    /** Returns score in centipawns from the side to move's perspective. */
    int evaluate(BitboardPosition pos);

    /** Baseline evaluator matching legacy PositionEvaluator exactly. */
    BitboardEvaluator BASELINE = new BaselineEvaluator();

    final class BaselineEvaluator implements BitboardEvaluator {
        private static final int[][] PST = new int[12][64];

        static {
            for (int sq = 0; sq < 64; sq++) {
                int r = sq >>> 3;
                int c = sq & 7;
                int fileDist = Math.min(Math.abs(c - 3), Math.abs(c - 4));
                int rankDist = Math.min(Math.abs(r - 3), Math.abs(r - 4));
                int center = 6 - fileDist - rankDist;

                PST[BitboardPosition.WP][sq] = (6 - r) * 12 + (3 - fileDist) * 4;
                PST[BitboardPosition.BP][sq] = (r - 1) * 12 + (3 - fileDist) * 4;
                PST[BitboardPosition.WN][sq] = PST[BitboardPosition.BN][sq] = center * 6;
                PST[BitboardPosition.WB][sq] = PST[BitboardPosition.BB][sq] = center * 3;
                PST[BitboardPosition.WR][sq] = PST[BitboardPosition.BR][sq] = center;
                PST[BitboardPosition.WQ][sq] = PST[BitboardPosition.BQ][sq] = center;
                PST[BitboardPosition.WK][sq] = PST[BitboardPosition.BK][sq] = 0;
            }
        }

        @Override
        public int evaluate(BitboardPosition pos) {
            int score = 0;
            for (int p = 0; p < 6; p++) {
                long bb = pos.pieces[p];
                int val = PIECE_VALUE[p];
                int[] table = PST[p];
                while (bb != 0L) {
                    int sq = Long.numberOfTrailingZeros(bb);
                    score += val + table[sq];
                    bb &= bb - 1;
                }
            }
            for (int p = 6; p < 12; p++) {
                long bb = pos.pieces[p];
                int val = PIECE_VALUE[p];
                int[] table = PST[p];
                while (bb != 0L) {
                    int sq = Long.numberOfTrailingZeros(bb);
                    score -= val + table[sq];
                    bb &= bb - 1;
                }
            }
            return pos.whiteToMove ? score : -score;
        }
    }
}
