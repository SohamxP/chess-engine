package com.chessengine.engine;

import com.chessengine.board.Move;

/**
 * Compact 32-bit move encoding (zero heap allocation).
 * Coordinate convention matches {@link com.chessengine.board.Board}:
 * {@code sq = (row << 3) | col}, where {@code 0 = a8}, {@code 7 = h8},
 * {@code 56 = a1}, {@code 63 = h1}.
 *
 * <pre>
 * bits  0..5  : from square (0..63)
 * bits  6..11 : to square (0..63)
 * bits 12..15 : moving piece index (0..11)
 * bits 16..19 : captured piece index (0..11, or 15 = none)
 * bits 20..22 : promotion code (0=none, 1=N, 2=B, 3=R, 4=Q)
 * bits 23..26 : flags (EP=1, CASTLE=2, DOUBLE_PUSH=4, CAPTURE=8)
 * </pre>
 */
public final class BitMove {
    public static final int NO_PIECE = 15;

    public static final int PROMO_NONE = 0;
    public static final int PROMO_N = 1;
    public static final int PROMO_B = 2;
    public static final int PROMO_R = 3;
    public static final int PROMO_Q = 4;

    public static final int FLAG_EP = 1;
    public static final int FLAG_CASTLE = 2;
    public static final int FLAG_DOUBLE_PUSH = 4;
    public static final int FLAG_CAPTURE = 8;

    private BitMove() { }

    public static int encode(int from, int to, int piece, int captured, int promo, int flags) {
        return from
            | (to << 6)
            | (piece << 12)
            | (captured << 16)
            | (promo << 20)
            | (flags << 23);
    }

    public static int from(int move) { return move & 0x3F; }
    public static int to(int move) { return (move >>> 6) & 0x3F; }
    public static int piece(int move) { return (move >>> 12) & 0xF; }
    public static int captured(int move) { return (move >>> 16) & 0xF; }
    public static int promo(int move) { return (move >>> 20) & 0x7; }
    public static int flags(int move) { return (move >>> 23) & 0xF; }

    public static boolean isEnPassant(int move) { return (flags(move) & FLAG_EP) != 0; }
    public static boolean isCastle(int move) { return (flags(move) & FLAG_CASTLE) != 0; }
    public static boolean isDoublePush(int move) { return (flags(move) & FLAG_DOUBLE_PUSH) != 0; }
    public static boolean isCapture(int move) { return (flags(move) & FLAG_CAPTURE) != 0; }
    public static boolean isPromotion(int move) { return promo(move) != PROMO_NONE; }
    public static boolean isTactical(int move) {
        return (flags(move) & (FLAG_CAPTURE | FLAG_EP)) != 0 || promo(move) != PROMO_NONE;
    }

    public static int promoCode(char c) {
        return switch (Character.toUpperCase(c)) {
            case 'N' -> PROMO_N;
            case 'B' -> PROMO_B;
            case 'R' -> PROMO_R;
            case 'Q' -> PROMO_Q;
            default -> PROMO_NONE;
        };
    }

    public static char promoChar(int code) {
        return switch (code) {
            case PROMO_N -> 'N';
            case PROMO_B -> 'B';
            case PROMO_R -> 'R';
            case PROMO_Q -> 'Q';
            default -> '\0';
        };
    }

    public static int promoPiece(int code, boolean white) {
        return switch (code) {
            case PROMO_N -> white ? 1 : 7;
            case PROMO_B -> white ? 2 : 8;
            case PROMO_R -> white ? 3 : 9;
            case PROMO_Q -> white ? 4 : 10;
            default -> -1;
        };
    }

    public static Move toMove(int move) {
        if (move == 0) return null;
        int f = from(move);
        int t = to(move);
        return new Move(f >>> 3, f & 7, t >>> 3, t & 7, promoChar(promo(move)));
    }

    public static String toUci(int move) {
        int f = from(move);
        int t = to(move);
        char p = promoChar(promo(move));
        String base = "" + (char) ('a' + (f & 7)) + (char) ('8' - (f >>> 3))
            + (char) ('a' + (t & 7)) + (char) ('8' - (t >>> 3));
        return p == '\0' ? base : base + Character.toLowerCase(p);
    }
}
