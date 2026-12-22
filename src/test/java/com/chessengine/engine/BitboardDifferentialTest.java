package com.chessengine.engine;

import com.chessengine.board.Board;
import com.chessengine.board.Move;
import com.chessengine.board.Zobrist;
import com.chessengine.game.Game;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Exhaustive correctness, make/unmake invariant, incremental Zobrist,
 * and differential legal-move tests for the 64-bit bitboard engine.
 */
class BitboardDifferentialTest {
    private static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    private static final String KIWIPETE = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1";
    private static final String ROOK_PAWN = "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1";
    private static final String POS4 = "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1";
    private static final String POS5 = "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8";
    private static final String POS6 = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10";

    @Test void canonicalPerftCountsMatchExactly() {
        assertEquals(197_281L, BitboardPosition.fromFen(START).perft(4));
        assertEquals(4_085_603L, BitboardPosition.fromFen(KIWIPETE).perft(4));
        assertEquals(43_238L, BitboardPosition.fromFen(ROOK_PAWN).perft(4));
        assertEquals(9_467L, BitboardPosition.fromFen(POS4).perft(3));
        assertEquals(62_379L, BitboardPosition.fromFen(POS5).perft(3));
        assertEquals(89_890L, BitboardPosition.fromFen(POS6).perft(3));
        // Deeper verification (start d5 = 4,865,609)
        assertEquals(4_865_609L, BitboardPosition.fromFen(START).perft(5));
    }

    @Test void randomizedDifferentialAgainstReferenceGameAndZobristInvariants() {
        Random rng = new Random(0x2B2026L);
        int[] buf = new int[BitboardPosition.MAX_MOVES];
        String[] seeds = { START, KIWIPETE, ROOK_PAWN, POS4, POS5, POS6 };
        int positionsChecked = 0;

        for (int gameIdx = 0; gameIdx < 60; gameIdx++) {
            String startFen = seeds[gameIdx % seeds.length];
            Game ref = new Game(startFen);
            BitboardPosition bb = BitboardPosition.fromFen(startFen);

            for (int ply = 0; ply < 80; ply++) {
                // 1. Exact FEN equivalence
                assertEquals(ref.toFen(), bb.toFen(), "FEN mismatch game=" + gameIdx + " ply=" + ply);

                // 2. Incremental Zobrist matches full recompute & Board.getZobristHash
                Board refBoard = ref.getBoard();
                long fullBoard = Zobrist.compute(refBoard);
                assertEquals(fullBoard, refBoard.getZobristHash(), "Board incremental hash mismatch");
                assertEquals(fullBoard, bb.computeHash(), "Bitboard full hash mismatch");
                assertEquals(fullBoard, bb.hash, "Bitboard incremental hash mismatch");
                assertEquals(ref.repetitionHash(), bb.repetitionHash(), "Normalized repetition hash mismatch");

                // 3. Check & structural invariants
                assertEquals(ref.isInCheck(), bb.isInCheck(), "isInCheck mismatch");
                assertInvariants(bb);

                // 4. Legal move set exact equality
                List<Move> refMoves = ref.getAllLegalMoves();
                int end = bb.generateLegal(buf, 0);
                Set<String> refUci = new HashSet<>();
                for (Move m : refMoves) refUci.add(toUci(m));
                Set<String> bbUci = new HashSet<>();
                for (int i = 0; i < end; i++) bbUci.add(BitMove.toUci(buf[i]));
                assertEquals(refUci, bbUci, "Legal move mismatch at " + ref.toFen());

                // 5. Verify unmake restores exact state for every legal move at sampled positions
                if (ply % 5 == 0) {
                    String savedFen = bb.toFen();
                    long savedHash = bb.hash;
                    long savedAll = bb.allOcc;
                    int savedCastle = bb.castling;
                    int savedEp = bb.epSquare;
                    int savedHalf = bb.halfmoveClock;
                    int savedFull = bb.fullmoveNumber;
                    long[] savedPieces = bb.pieces.clone();
                    int[] savedMail = bb.mailbox.clone();
                    for (int i = 0; i < end; i++) {
                        int m = buf[i];
                        assertTrue(bb.makeMove(m));
                        assertEquals(bb.computeHash(), bb.hash);
                        assertInvariants(bb);
                        bb.unmakeMove(m);
                        assertEquals(savedHash, bb.hash);
                        assertEquals(savedAll, bb.allOcc);
                        assertEquals(savedCastle, bb.castling);
                        assertEquals(savedEp, bb.epSquare);
                        assertEquals(savedHalf, bb.halfmoveClock);
                        assertEquals(savedFull, bb.fullmoveNumber);
                        assertArrayEquals(savedPieces, bb.pieces);
                        assertArrayEquals(savedMail, bb.mailbox);
                        assertEquals(savedFen, bb.toFen());
                    }
                }

                positionsChecked++;
                if (refMoves.isEmpty()) break;

                int pick = rng.nextInt(end);
                int chosenBb = buf[pick];
                String uci = BitMove.toUci(chosenBb);
                Move chosenRef = refMoves.stream().filter(m -> toUci(m).equals(uci)).findFirst().orElseThrow();
                assertTrue(ref.makeMove(chosenRef));
                assertTrue(bb.makeMove(chosenBb));
            }
        }
        assertTrue(positionsChecked > 2_000, "Expected >2000 positions checked, got " + positionsChecked);
    }

    @Test void pinnedEnPassantAndUnderpromotionsHandledCorrectly() {
        String pinnedEp = "k3r3/8/8/3pP3/8/8/8/4K3 w - d6 0 21";
        Game ref = new Game(pinnedEp);
        BitboardPosition bb = BitboardPosition.fromFen(pinnedEp);
        assertEquals(ref.repetitionHash(), bb.repetitionHash());

        String promoCapture = "r3k3/1P6/8/8/8/8/8/4K3 w q - 0 1";
        Game refP = new Game(promoCapture);
        BitboardPosition bbP = BitboardPosition.fromFen(promoCapture);
        int[] buf = new int[BitboardPosition.MAX_MOVES];
        int end = bbP.generateLegal(buf, 0);
        Set<String> refSet = new HashSet<>();
        for (Move m : refP.getAllLegalMoves()) refSet.add(toUci(m));
        Set<String> bbSet = new HashSet<>();
        for (int i = 0; i < end; i++) bbSet.add(BitMove.toUci(buf[i]));
        assertEquals(refSet, bbSet);
    }

    @Test void capturesOnlyMatchesAllTacticalMoves() {
        int[] all = new int[BitboardPosition.MAX_MOVES];
        int[] caps = new int[BitboardPosition.MAX_MOVES];
        for (String fen : new String[]{ START, KIWIPETE, ROOK_PAWN, POS4, POS5, POS6 }) {
            BitboardPosition bb = BitboardPosition.fromFen(fen);
            int allEnd = bb.generatePseudoLegal(all, 0, false);
            int capEnd = bb.generatePseudoLegal(caps, 0, true);
            Set<String> expectedTactical = new HashSet<>();
            for (int i = 0; i < allEnd; i++) {
                if (BitMove.isTactical(all[i])) expectedTactical.add(BitMove.toUci(all[i]));
            }
            Set<String> actualTactical = new HashSet<>();
            for (int i = 0; i < capEnd; i++) {
                actualTactical.add(BitMove.toUci(caps[i]));
            }
            assertEquals(expectedTactical, actualTactical, "Tactical mismatch for " + fen);
        }
    }

    private static void assertInvariants(BitboardPosition bb) {
        long w = 0L, b = 0L;
        for (int p = 0; p < 6; p++) {
            assertEquals(0L, w & bb.pieces[p], "Overlapping white bitboards");
            w |= bb.pieces[p];
        }
        for (int p = 6; p < 12; p++) {
            assertEquals(0L, b & bb.pieces[p], "Overlapping black bitboards");
            b |= bb.pieces[p];
        }
        assertEquals(w, bb.whiteOcc);
        assertEquals(b, bb.blackOcc);
        assertEquals(0L, w & b);
        assertEquals(w | b, bb.allOcc);
        assertEquals(1, Long.bitCount(bb.pieces[BitboardPosition.WK]));
        assertEquals(1, Long.bitCount(bb.pieces[BitboardPosition.BK]));
        assertEquals(Long.numberOfTrailingZeros(bb.pieces[BitboardPosition.WK]), bb.whiteKingSq);
        assertEquals(Long.numberOfTrailingZeros(bb.pieces[BitboardPosition.BK]), bb.blackKingSq);
        for (int sq = 0; sq < 64; sq++) {
            int p = bb.mailbox[sq];
            if (p < 0) assertEquals(0L, bb.allOcc & (1L << sq));
            else assertNotEquals(0L, bb.pieces[p] & (1L << sq));
        }
        assertTrue(Arrays.stream(bb.pieces).mapToInt(Long::bitCount).sum() <= 32);
    }

    private static String toUci(Move m) {
        String s = "" + (char) ('a' + m.getFromCol()) + (char) ('8' - m.getFromRow())
            + (char) ('a' + m.getToCol()) + (char) ('8' - m.getToRow());
        return m.getPromotion() == '\0' ? s : s + Character.toLowerCase(m.getPromotion());
    }
}
