package com.chessengine.engine;

/**
 * Precomputed 64-bit attack tables and classical ray-based sliding attack lookups.
 * Square index: {@code sq = (row << 3) | col}, {@code 0 = a8}, {@code 63 = h1}.
 * Total table footprint is ~5 KB (comfortably L1-resident).
 */
public final class BitAttacks {
    public static final long[] KNIGHT = new long[64];
    public static final long[] KING = new long[64];
    /** Squares attacked BY a white pawn on sq (moves toward row 0). */
    public static final long[] WHITE_PAWN = new long[64];
    /** Squares attacked BY a black pawn on sq (moves toward row 7). */
    public static final long[] BLACK_PAWN = new long[64];

    // Direction indices: positive square-index delta (use tzcnt) vs negative (use lzcnt).
    private static final int DIR_S  = 0; // +8
    private static final int DIR_E  = 1; // +1
    private static final int DIR_SE = 2; // +9
    private static final int DIR_SW = 3; // +7
    private static final int DIR_N  = 4; // -8
    private static final int DIR_W  = 5; // -1
    private static final int DIR_NE = 6; // -7
    private static final int DIR_NW = 7; // -9

    private static final int[] DR = { 1, 0, 1, 1, -1, 0, -1, -1 };
    private static final int[] DC = { 0, 1, 1, -1, 0, -1, 1, -1 };

    public static final long[][] RAYS = new long[8][64];

    static {
        int[][] knightDeltas = {
            {-2, -1}, {-2, 1}, {-1, -2}, {-1, 2},
            {1, -2}, {1, 2}, {2, -1}, {2, 1}
        };
        for (int sq = 0; sq < 64; sq++) {
            int r = sq >>> 3;
            int c = sq & 7;

            long kn = 0L;
            for (int[] d : knightDeltas) {
                int nr = r + d[0], nc = c + d[1];
                if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) kn |= 1L << ((nr << 3) | nc);
            }
            KNIGHT[sq] = kn;

            long kg = 0L;
            for (int dr = -1; dr <= 1; dr++) {
                for (int dc = -1; dc <= 1; dc++) {
                    if (dr == 0 && dc == 0) continue;
                    int nr = r + dr, nc = c + dc;
                    if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) kg |= 1L << ((nr << 3) | nc);
                }
            }
            KING[sq] = kg;

            long wp = 0L;
            if (r > 0) {
                if (c > 0) wp |= 1L << (((r - 1) << 3) | (c - 1));
                if (c < 7) wp |= 1L << (((r - 1) << 3) | (c + 1));
            }
            WHITE_PAWN[sq] = wp;

            long bp = 0L;
            if (r < 7) {
                if (c > 0) bp |= 1L << (((r + 1) << 3) | (c - 1));
                if (c < 7) bp |= 1L << (((r + 1) << 3) | (c + 1));
            }
            BLACK_PAWN[sq] = bp;

            for (int dir = 0; dir < 8; dir++) {
                long ray = 0L;
                int nr = r + DR[dir];
                int nc = c + DC[dir];
                while (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) {
                    ray |= 1L << ((nr << 3) | nc);
                    nr += DR[dir];
                    nc += DC[dir];
                }
                RAYS[dir][sq] = ray;
            }
        }
    }

    private BitAttacks() { }

    public static long rookAttacks(int sq, long occ) {
        return posRay(DIR_S, sq, occ)
             | posRay(DIR_E, sq, occ)
             | negRay(DIR_N, sq, occ)
             | negRay(DIR_W, sq, occ);
    }

    public static long bishopAttacks(int sq, long occ) {
        return posRay(DIR_SE, sq, occ)
             | posRay(DIR_SW, sq, occ)
             | negRay(DIR_NE, sq, occ)
             | negRay(DIR_NW, sq, occ);
    }

    public static long queenAttacks(int sq, long occ) {
        return rookAttacks(sq, occ) | bishopAttacks(sq, occ);
    }

    private static long posRay(int dir, int sq, long occ) {
        long attacks = RAYS[dir][sq];
        long blockers = attacks & occ;
        if (blockers != 0L) {
            int first = Long.numberOfTrailingZeros(blockers);
            attacks ^= RAYS[dir][first];
        }
        return attacks;
    }

    private static long negRay(int dir, int sq, long occ) {
        long attacks = RAYS[dir][sq];
        long blockers = attacks & occ;
        if (blockers != 0L) {
            int first = 63 - Long.numberOfLeadingZeros(blockers);
            attacks ^= RAYS[dir][first];
        }
        return attacks;
    }
}
