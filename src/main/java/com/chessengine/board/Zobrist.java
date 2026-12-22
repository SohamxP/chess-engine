package com.chessengine.board;

/**
 * Deterministic 64-bit Zobrist hashing keys (SplitMix64, fixed seed).
 * Shared by both {@link Board} and the bitboard engine so hashes are directly
 * comparable in differential tests.
 */
public final class Zobrist {
    public static final long SEED = 0x506C7953656E7365L; // "PlySense"

    /** Piece indices: 0..5 = P,N,B,R,Q,K; 6..11 = p,n,b,r,q,k. */
    public static final long[][] PIECE = new long[12][64];
    public static final long SIDE_TO_MOVE;
    /** Castling mask bits: WK=1, WQ=2, BK=4, BQ=8. */
    public static final long[] CASTLING = new long[16];
    /** En passant file key (0..7). */
    public static final long[] EP_FILE = new long[8];

    static {
        long state = SEED;
        for (int p = 0; p < 12; p++) {
            for (int sq = 0; sq < 64; sq++) {
                state = splitMix64(state);
                PIECE[p][sq] = state;
            }
        }
        state = splitMix64(state);
        SIDE_TO_MOVE = state;
        for (int m = 0; m < 16; m++) {
            state = splitMix64(state);
            CASTLING[m] = state;
        }
        for (int f = 0; f < 8; f++) {
            state = splitMix64(state);
            EP_FILE[f] = state;
        }
    }

    private Zobrist() { }

    private static long splitMix64(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static int pieceIndex(char piece) {
        return switch (piece) {
            case 'P' -> 0;
            case 'N' -> 1;
            case 'B' -> 2;
            case 'R' -> 3;
            case 'Q' -> 4;
            case 'K' -> 5;
            case 'p' -> 6;
            case 'n' -> 7;
            case 'b' -> 8;
            case 'r' -> 9;
            case 'q' -> 10;
            case 'k' -> 11;
            default -> -1;
        };
    }

    public static long pieceKey(char piece, int row, int col) {
        int idx = pieceIndex(piece);
        return idx >= 0 ? PIECE[idx][(row << 3) | col] : 0L;
    }

    public static int castlingMask(boolean wk, boolean wq, boolean bk, boolean bq) {
        return (wk ? 1 : 0) | (wq ? 2 : 0) | (bk ? 4 : 0) | (bq ? 8 : 0);
    }

    /** Full recomputation from scratch — used for initialization and invariant tests. */
    public static long compute(Board board) {
        long h = 0L;
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                char p = board.getPiece(r, c);
                if (p != '.') h ^= pieceKey(p, r, c);
            }
        }
        if (!board.isWhiteToMove()) h ^= SIDE_TO_MOVE;
        h ^= CASTLING[castlingMask(
            board.canCastleKingSide(true), board.canCastleQueenSide(true),
            board.canCastleKingSide(false), board.canCastleQueenSide(false))];
        int epCol = board.getEnPassantCol();
        if (board.getEnPassantRow() >= 0 && epCol >= 0) h ^= EP_FILE[epCol];
        return h;
    }
}
