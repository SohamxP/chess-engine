package com.chessengine.rules;

import com.chessengine.board.Board;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import java.util.HashSet;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttackDifferentialTest {
    private final ReferenceAttackDetector reference = new ReferenceAttackDetector();
    private final AttackDetector detector = new AttackDetector();

    private Board compare(Game game) {
        Board board = game.getBoard();
        String fen = board.toFen();
        for (boolean white : new boolean[]{false, true}) {
            assertEquals(reference.isKingInCheck(board, white), detector.isKingInCheck(board, white), fen);
            for (int r = 0; r < 8; r++) {
                for (int c = 0; c < 8; c++) {
                    boolean expected = reference.isSquareAttacked(board, r, c, white);
                    if (expected != detector.isSquareAttacked(board, r, c, white)) {
                        fail(fen + " row=" + r + " col=" + c + " byWhite=" + white + " expected=" + expected);
                    }
                }
            }
        }
        assertEquals(fen, board.toFen());
        return board;
    }

    @Test void bothAttackMapsMatchOnOneThousandDistinctReachablePositions() {
        Random random = new Random(0x2D2026L);
        var seen = new HashSet<String>();
        Game game = new Game();
        for (int ply = 0; ply < 2000 && seen.size() < 1000; ply++) {
            if (ply % 100 == 0 || game.isGameOver()) game = new Game();
            String fen = game.toFen();
            if (seen.add(fen.substring(0, fen.indexOf(' ')))) compare(game);
            var moves = game.getAllLegalMoves();
            assertTrue(game.playMove(moves.get(random.nextInt(moves.size()))));
        }
        assertEquals(1000, seen.size());
    }

    @Test void pinnedKnightStillAttacksAndKingsCannotTouch() {
        Game pin = new Game("4k3/4n3/8/8/8/8/8/K3R3 b - - 0 1");
        assertTrue(detector.isSquareAttacked(compare(pin), 3, 5, false));
        assertTrue(pin.getLegalMoves(1, 4).isEmpty());
        Board adjacent = compare(new Game("8/8/8/4k3/4K3/8/8/8 w - - 0 1"));
        assertTrue(detector.isKingInCheck(adjacent, true));
        assertTrue(detector.isKingInCheck(adjacent, false));
    }

    @Test void movingBishopUncoversRookAndCanGiveDoubleCheck() {
        // e2-d3 uncovers the rook. e2-b5 also attacks e8 along the diagonal.
        for (Move move : new Move[]{new Move(6, 4, 5, 3), new Move(6, 4, 3, 1)}) {
            Game game = new Game("4k3/8/8/8/8/8/4B3/K3R3 w - - 0 1");
            assertFalse(detector.isKingInCheck(compare(game), false));
            assertTrue(game.playMove(move));
            assertTrue(detector.isKingInCheck(compare(game), false));
        }
    }

    @Test void transitAttackBlocksCastlingAndSpecialMovesChangeAttacks() {
        Game castle = new Game("4k3/8/8/8/8/4n3/8/4K2R w K - 0 1");
        assertTrue(detector.isSquareAttacked(compare(castle), 7, 5, false));
        assertFalse(castle.playMove(new Move(7, 4, 7, 6)));

        Game promotion = new Game("4k3/6P1/8/8/8/8/8/K7 w - - 0 1");
        assertFalse(detector.isKingInCheck(compare(promotion), false));
        assertTrue(promotion.playMove(new Move(1, 6, 0, 6, 'R')));
        assertTrue(detector.isKingInCheck(compare(promotion), false));

        Game ep = new Game("4k3/8/8/3pP3/8/8/8/K3R3 w - d6 0 12");
        assertFalse(detector.isKingInCheck(compare(ep), false));
        assertTrue(ep.playMove(new Move(3, 4, 2, 3)));
        assertTrue(detector.isKingInCheck(compare(ep), false));
    }
}
