package com.chessengine.engine;

/**
 * Tapered middlegame/endgame position evaluator (zero heap allocation).
 * Combines:
 * <ul>
 *   <li>Phase-interpolated material & piece-square tables (MG/EG, max phase 24)</li>
 *   <li>Pawn structure: passed, isolated, and doubled pawns (bitboard masks)</li>
 *   <li>Bishop pair bonus</li>
 *   <li>Rook open / semi-open file bonus</li>
 *   <li>Middlegame king pawn shield</li>
 *   <li>Lightweight knight/bishop/rook mobility</li>
 *   <li>Endgame scaling for opposite-colored bishops</li>
 * </ul>
 *
 * <p>No ML/NNUE claims: deterministic handcrafted evaluation validated through
 * paired-opening tournament matches against {@link BitboardEvaluator#BASELINE}.
 */
public final class TaperedEvaluator implements BitboardEvaluator {
    public static final TaperedEvaluator INSTANCE = new TaperedEvaluator();

    private static final int[] PHASE_WEIGHT = { 0, 1, 1, 2, 4, 0, 0, 1, 1, 2, 4, 0 };
    private static final int MAX_PHASE = 24;

    private static final int[] MG_VAL = { 82, 337, 365, 477, 1025, 0 };
    private static final int[] EG_VAL = { 94, 281, 297, 512, 936, 0 };

    // PeSTO-style piece-square tables from White's perspective (row 0 = 8th rank .. row 7 = 1st rank).
    private static final int[] MG_PAWN = {
          0,   0,   0,   0,   0,   0,  0,   0,
         98, 134,  61,  95,  68, 126, 34, -11,
         -6,   7,  26,  31,  65,  56, 25, -20,
        -14,  13,   6,  21,  23,  12, 17, -23,
        -27,  -2,  -5,  12,  17,   6, 10, -25,
        -26,  -4,  -4, -10,   3,   3, 33, -12,
        -35,  -1, -20, -23, -15,  24, 38, -22,
          0,   0,   0,   0,   0,   0,  0,   0
    };
    private static final int[] EG_PAWN = {
          0,   0,   0,   0,   0,   0,   0,   0,
        178, 173, 158, 134, 147, 132, 165, 187,
         94, 100,  85,  67,  56,  53,  82,  84,
         32,  24,  13,   5,  -2,   4,  17,  17,
         13,   9,  -3,  -7,  -7,  -8,   3,  -1,
          4,   7,  -6,   1,   0,  -5,  -1,  -8,
         13,   8,   8,  10,  13,   0,   2,  -7,
          0,   0,   0,   0,   0,   0,   0,   0
    };
    private static final int[] MG_KNIGHT = {
        -167, -89, -34, -49,  61, -97, -15, -107,
         -73, -41,  72,  36,  23,  62,   7,  -17,
         -47,  60,  37,  65,  84, 129,  73,   44,
          -9,  17,  19,  53,  37,  69,  18,   22,
         -13,   4,  16,  13,  28,  19,  21,   -8,
         -23,  -9,  12,  10,  19,  17,  25,  -16,
         -29, -53, -12,  -3,  -1,  18, -14,  -19,
        -105, -21, -58, -33, -17, -28, -19,  -23
    };
    private static final int[] EG_KNIGHT = {
        -58, -38, -13, -28, -31, -27, -63, -99,
        -25,  -8, -25,  -2,  -9, -25, -24, -52,
        -24, -20,  10,   9,  -1,  -9, -19, -41,
        -17,   3,  22,  22,  22,  11,   8, -18,
        -18,  -6,  16,  25,  16,  17,   4, -18,
        -23,  -3,  -1,  15,  10,  -3, -20, -22,
        -42, -20, -10,  -5,  -2, -20, -23, -44,
        -29, -51, -23, -15, -22, -18, -50, -64
    };
    private static final int[] MG_BISHOP = {
        -29,   4, -82, -37, -25, -42,   7,  -8,
        -26,  16, -18, -13,  30,  59,  18, -47,
        -16,  37,  43,  40,  35,  50,  37,  -2,
         -4,   5,  19,  50,  37,  37,   7,  -2,
         -6,  13,  13,  26,  34,  12,  10,   4,
          0,  15,  15,  15,  14,  27,  18,  10,
          4,  15,  16,   0,   7,  21,  33,   1,
        -33,  -3, -14, -21, -13, -12, -39, -21
    };
    private static final int[] EG_BISHOP = {
        -14, -21, -11,  -8, -7,  -9, -17, -24,
         -8,  -4,   7, -12, -3, -13,  -4, -14,
          2,  -8,   0,  -1, -2,   6,   0,   4,
         -3,   9,  12,   9, 14,  10,   3,   2,
         -6,   3,  13,  19,  7,  10,  -3,  -9,
        -12,  -3,   8,  10, 13,   3,  -7, -15,
        -14, -18,  -7,  -1,  4,  -9, -15, -27,
        -23,  -9, -23,  -5, -9, -16,  -5, -17
    };
    private static final int[] MG_ROOK = {
         32,  42,  32,  51, 63,  9,  31,  43,
         27,  32,  58,  62, 80, 67,  26,  44,
         -5,  19,  26,  36, 17, 45,  61,  16,
        -24, -11,   7,  26, 24, 35,  -8, -20,
        -36, -26, -12,  -1,  9, -7,   6, -23,
        -45, -25, -16, -17,  3,  0,  -5, -33,
        -44, -16, -20,  -9, -1, 11,  -6, -71,
        -19, -13,   1,  17, 16,  7, -37, -26
    };
    private static final int[] EG_ROOK = {
        13, 10, 18, 15, 12,  12,   8,   5,
        11, 13, 13, 11, -3,   3,   8,   3,
         7,  7,  7,  5,  4,  -3,  -5,  -3,
         4,  3, 13,  1,  2,   1,  -1,   2,
         3,  5,  8,  4, -5,  -6,  -8, -11,
        -4,  0, -5, -1, -7, -12,  -8, -16,
        -6, -6,  0,  2, -9,  -9, -11,  -3,
        -9,  2,  3, -1, -5, -13,   4, -20
    };
    private static final int[] MG_QUEEN = {
        -28,   0,  29,  12,  59,  44,  43,  45,
        -24, -39,  -5,   1, -16,  57,  28,  54,
        -13, -17,   7,   8,  29,  56,  47,  57,
        -27, -27, -16, -16,  -1,  17,  -2,   1,
         -9, -26,  -9, -10,  -2,  -4,   3,  -3,
        -14,   2, -11,  -2,  -5,   2,  14,   5,
        -35,  -8,  11,   2,   8,  15,  -3,   1,
         -1, -18,  -9,  10, -15, -25, -31, -50
    };
    private static final int[] EG_QUEEN = {
         -9,  22,  22,  27,  27,  19,  10,  20,
        -17,  20,  32,  41,  58,  25,  30,   0,
        -20,   6,   9,  49,  47,  35,  19,   9,
          3,  22,  24,  45,  57,  40,  57,  36,
        -18,  28,  19,  47,  31,  34,  39,  23,
        -16, -27,  15,   6,   9,  17,  10,   5,
        -22, -23, -30, -16, -16, -23, -36, -32,
        -33, -28, -22, -43,  -5, -32, -20, -41
    };
    private static final int[] MG_KING = {
        -65,  23,  16, -15, -56, -34,   2,  13,
         29,  -1, -20,  -7,  -8,  -4, -38, -29,
         -9,  24,   2, -16, -20,   6,  22, -22,
        -17, -20, -12, -27, -30, -25, -14, -36,
        -49,  -1, -27, -39, -46, -44, -33, -51,
        -14, -14, -22, -46, -44, -30, -15, -27,
          1,   7,  -8, -64, -43, -16,   9,   8,
        -15,  36,  12, -54,   8, -28,  24,  14
    };
    private static final int[] EG_KING = {
        -74, -35, -18, -18, -11,  15,   4, -17,
        -12,  17,  14,  17,  17,  38,  23,  11,
         10,  17,  23,  15,  20,  45,  44,  13,
         -8,  22,  24,  27,  26,  33,  26,   3,
        -18,  -4,  21,  24,  27,  23,   9, -11,
        -19,  -3,  11,  21,  23,  16,   7,  -9,
        -27, -11,   4,  13,  14,   4,  -5, -17,
        -53, -34, -21, -11, -28, -14, -24, -43
    };

    private static final int[][] MG_TABLES = { MG_PAWN, MG_KNIGHT, MG_BISHOP, MG_ROOK, MG_QUEEN, MG_KING };
    private static final int[][] EG_TABLES = { EG_PAWN, EG_KNIGHT, EG_BISHOP, EG_ROOK, EG_QUEEN, EG_KING };

    private static final long[] FILE_MASKS = new long[8];
    private static final long[] ADJ_FILE_MASKS = new long[8];
    private static final long[] WHITE_PASSED_MASK = new long[64];
    private static final long[] BLACK_PASSED_MASK = new long[64];

    private static final int[] PASSED_MG = { 0, 5, 10, 18, 30, 50, 80, 0 };
    private static final int[] PASSED_EG = { 0, 10, 20, 35, 60, 100, 160, 0 };

    static {
        for (int f = 0; f < 8; f++) {
            long mask = 0L;
            for (int r = 0; r < 8; r++) mask |= 1L << ((r << 3) | f);
            FILE_MASKS[f] = mask;
        }
        for (int f = 0; f < 8; f++) {
            long adj = 0L;
            if (f > 0) adj |= FILE_MASKS[f - 1];
            if (f < 7) adj |= FILE_MASKS[f + 1];
            ADJ_FILE_MASKS[f] = adj;
        }
        for (int sq = 0; sq < 64; sq++) {
            int r = sq >>> 3;
            int f = sq & 7;
            long files = FILE_MASKS[f] | ADJ_FILE_MASKS[f];
            long wp = 0L;
            for (int rr = r - 1; rr >= 0; rr--) wp |= files & (0xFFL << (rr << 3));
            WHITE_PASSED_MASK[sq] = wp;
            long bp = 0L;
            for (int rr = r + 1; rr < 8; rr++) bp |= files & (0xFFL << (rr << 3));
            BLACK_PASSED_MASK[sq] = bp;
        }
    }

    private TaperedEvaluator() { }

    @Override
    public int evaluate(BitboardPosition pos) {
        int mg = 0, eg = 0, phase = 0;
        long wPawns = pos.pieces[BitboardPosition.WP];
        long bPawns = pos.pieces[BitboardPosition.BP];
        long occ = pos.allOcc;

        // Material + PST + mobility
        for (int p = 0; p < 6; p++) {
            long bb = pos.pieces[p];
            int mgV = MG_VAL[p], egV = EG_VAL[p], pw = PHASE_WEIGHT[p];
            int[] mgt = MG_TABLES[p], egt = EG_TABLES[p];
            while (bb != 0L) {
                int sq = Long.numberOfTrailingZeros(bb);
                mg += mgV + mgt[sq];
                eg += egV + egt[sq];
                phase += pw;
                if (p == BitboardPosition.WP) {
                    int rankFromHome = 7 - (sq >>> 3);
                    if ((WHITE_PASSED_MASK[sq] & bPawns) == 0L) {
                        mg += PASSED_MG[rankFromHome];
                        eg += PASSED_EG[rankFromHome];
                    }
                    if ((ADJ_FILE_MASKS[sq & 7] & wPawns) == 0L) {
                        mg -= 12;
                        eg -= 16;
                    }
                } else if (p == BitboardPosition.WN) {
                    int mob = Long.bitCount(BitAttacks.KNIGHT[sq] & ~pos.whiteOcc);
                    mg += (mob - 4) * 3;
                    eg += (mob - 4) * 2;
                } else if (p == BitboardPosition.WB) {
                    int mob = Long.bitCount(BitAttacks.bishopAttacks(sq, occ) & ~pos.whiteOcc);
                    mg += (mob - 6) * 3;
                    eg += (mob - 6) * 2;
                } else if (p == BitboardPosition.WR) {
                    int f = sq & 7;
                    if ((FILE_MASKS[f] & wPawns) == 0L) {
                        if ((FILE_MASKS[f] & bPawns) == 0L) { mg += 20; eg += 10; }
                        else { mg += 10; eg += 5; }
                    }
                    int mob = Long.bitCount(BitAttacks.rookAttacks(sq, occ) & ~pos.whiteOcc);
                    mg += (mob - 7) * 2;
                    eg += (mob - 7) * 2;
                }
                bb &= bb - 1;
            }
        }

        for (int p = 6; p < 12; p++) {
            int type = p - 6;
            long bb = pos.pieces[p];
            int mgV = MG_VAL[type], egV = EG_VAL[type], pw = PHASE_WEIGHT[type];
            int[] mgt = MG_TABLES[type], egt = EG_TABLES[type];
            while (bb != 0L) {
                int sq = Long.numberOfTrailingZeros(bb);
                int flipped = sq ^ 56;
                mg -= mgV + mgt[flipped];
                eg -= egV + egt[flipped];
                phase += pw;
                if (p == BitboardPosition.BP) {
                    int rankFromHome = sq >>> 3;
                    if ((BLACK_PASSED_MASK[sq] & wPawns) == 0L) {
                        mg -= PASSED_MG[rankFromHome];
                        eg -= PASSED_EG[rankFromHome];
                    }
                    if ((ADJ_FILE_MASKS[sq & 7] & bPawns) == 0L) {
                        mg += 12;
                        eg += 16;
                    }
                } else if (p == BitboardPosition.BN) {
                    int mob = Long.bitCount(BitAttacks.KNIGHT[sq] & ~pos.blackOcc);
                    mg -= (mob - 4) * 3;
                    eg -= (mob - 4) * 2;
                } else if (p == BitboardPosition.BB) {
                    int mob = Long.bitCount(BitAttacks.bishopAttacks(sq, occ) & ~pos.blackOcc);
                    mg -= (mob - 6) * 3;
                    eg -= (mob - 6) * 2;
                } else if (p == BitboardPosition.BR) {
                    int f = sq & 7;
                    if ((FILE_MASKS[f] & bPawns) == 0L) {
                        if ((FILE_MASKS[f] & wPawns) == 0L) { mg -= 20; eg -= 10; }
                        else { mg -= 10; eg -= 5; }
                    }
                    int mob = Long.bitCount(BitAttacks.rookAttacks(sq, occ) & ~pos.blackOcc);
                    mg -= (mob - 7) * 2;
                    eg -= (mob - 7) * 2;
                }
                bb &= bb - 1;
            }
        }

        // Doubled pawns
        for (int f = 0; f < 8; f++) {
            int wc = Long.bitCount(FILE_MASKS[f] & wPawns);
            if (wc > 1) { mg -= 10 * (wc - 1); eg -= 18 * (wc - 1); }
            int bc = Long.bitCount(FILE_MASKS[f] & bPawns);
            if (bc > 1) { mg += 10 * (bc - 1); eg += 18 * (bc - 1); }
        }

        // Bishop pair
        if (Long.bitCount(pos.pieces[BitboardPosition.WB]) >= 2) { mg += 30; eg += 50; }
        if (Long.bitCount(pos.pieces[BitboardPosition.BB]) >= 2) { mg -= 30; eg -= 50; }

        // MG king pawn shield
        mg += kingShield(pos.whiteKingSq, wPawns, true) - kingShield(pos.blackKingSq, bPawns, false);

        if (phase > MAX_PHASE) phase = MAX_PHASE;
        int score = (mg * phase + eg * (MAX_PHASE - phase)) / MAX_PHASE;

        // Endgame scaling: dampen opposite-colored bishop endings with no other major/minor pieces
        if (phase == 2 && Long.bitCount(pos.pieces[BitboardPosition.WB]) == 1
                && Long.bitCount(pos.pieces[BitboardPosition.BB]) == 1) {
            int wb = Long.numberOfTrailingZeros(pos.pieces[BitboardPosition.WB]);
            int bb = Long.numberOfTrailingZeros(pos.pieces[BitboardPosition.BB]);
            if ((((wb >>> 3) + (wb & 7)) & 1) != (((bb >>> 3) + (bb & 7)) & 1)) {
                score /= 2;
            }
        }

        return pos.whiteToMove ? score : -score;
    }

    private static int kingShield(int kingSq, long friendlyPawns, boolean white) {
        int r = kingSq >>> 3;
        int f = kingSq & 7;
        // Only reward shield near back rank (castled positions)
        if (white && r < 6) return 0;
        if (!white && r > 1) return 0;
        int shieldRow = white ? r - 1 : r + 1;
        if (shieldRow < 0 || shieldRow > 7) return 0;
        int bonus = 0;
        for (int df = -1; df <= 1; df++) {
            int nf = f + df;
            if (nf < 0 || nf > 7) continue;
            if ((friendlyPawns & (1L << ((shieldRow << 3) | nf))) != 0L) bonus += 12;
        }
        return bonus;
    }
}
