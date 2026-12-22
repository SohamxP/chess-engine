package com.chessengine.engine;

/**
 * Static Exchange Evaluation (SEE) on {@link BitboardPosition}.
 * Computes the net material gain/loss of a capture sequence on the destination
 * square using least-valuable-attacker selection and x-ray discovery.
 */
public final class StaticExchangeEvaluator {
    private static final int[] SEE_VALUE = {
        100, 320, 330, 500, 900, 20_000,
        100, 320, 330, 500, 900, 20_000
    };

    private StaticExchangeEvaluator() { }

    public static int see(BitboardPosition pos, int move) {
        return see(pos, move, new int[32]);
    }

    /** Zero-allocation overload using a caller-provided buffer of length >= 32. */
    public static int see(BitboardPosition pos, int move, int[] gain) {
        int to = BitMove.to(move);
        int from = BitMove.from(move);
        int piece = BitMove.piece(move);
        int captured = BitMove.captured(move);
        int promo = BitMove.promo(move);

        int d = 0;

        int initialGain = captured != BitMove.NO_PIECE ? SEE_VALUE[captured] : 0;
        if (promo != BitMove.PROMO_NONE) {
            initialGain += SEE_VALUE[BitMove.promoPiece(promo, true)] - SEE_VALUE[0];
        }
        gain[0] = initialGain;

        long occ = pos.allOcc ^ (1L << from);
        if (BitMove.isEnPassant(move)) {
            int capSq = piece < 6 ? to + 8 : to - 8;
            occ ^= (1L << capSq);
        }

        int currentAttackerValue = promo != BitMove.PROMO_NONE
            ? SEE_VALUE[BitMove.promoPiece(promo, true)]
            : SEE_VALUE[piece];
        boolean sideWhite = piece >= 6; // opponent recaptures next

        long attackers = allAttackers(pos, to, occ) & occ;
        while (true) {
            int lvaSq = leastValuableAttacker(pos, attackers, sideWhite);
            if (lvaSq < 0) break;

            int lvaPiece = pos.mailbox[lvaSq];
            d++;
            if (d >= gain.length) break;
            gain[d] = currentAttackerValue - gain[d - 1];
            if (Math.max(-gain[d - 1], gain[d]) < 0) break;

            currentAttackerValue = SEE_VALUE[lvaPiece];
            occ ^= (1L << lvaSq);
            // Discover x-ray sliders behind removed attacker
            attackers = allAttackers(pos, to, occ) & occ;
            sideWhite = !sideWhite;
        }

        while (d > 0) {
            gain[d - 1] = -Math.max(-gain[d - 1], gain[d]);
            d--;
        }
        return gain[0];
    }

    private static long allAttackers(BitboardPosition pos, int sq, long occ) {
        return (BitAttacks.BLACK_PAWN[sq] & pos.pieces[BitboardPosition.WP])
             | (BitAttacks.WHITE_PAWN[sq] & pos.pieces[BitboardPosition.BP])
             | (BitAttacks.KNIGHT[sq] & (pos.pieces[BitboardPosition.WN] | pos.pieces[BitboardPosition.BN]))
             | (BitAttacks.KING[sq] & (pos.pieces[BitboardPosition.WK] | pos.pieces[BitboardPosition.BK]))
             | (BitAttacks.rookAttacks(sq, occ) & (pos.pieces[BitboardPosition.WR] | pos.pieces[BitboardPosition.BR]
                 | pos.pieces[BitboardPosition.WQ] | pos.pieces[BitboardPosition.BQ]))
             | (BitAttacks.bishopAttacks(sq, occ) & (pos.pieces[BitboardPosition.WB] | pos.pieces[BitboardPosition.BB]
                 | pos.pieces[BitboardPosition.WQ] | pos.pieces[BitboardPosition.BQ]));
    }

    private static int leastValuableAttacker(BitboardPosition pos, long attackers, boolean white) {
        int base = white ? 0 : 6;
        for (int p = base; p < base + 6; p++) {
            long subset = attackers & pos.pieces[p];
            if (subset != 0L) return Long.numberOfTrailingZeros(subset);
        }
        return -1;
    }
}
