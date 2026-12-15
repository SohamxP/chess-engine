package com.chessengine.ai;

import com.chessengine.board.Move;
import com.chessengine.game.Game;
import com.chessengine.game.GameStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QuiescenceTest {
    // Enter at the tactical boundary without changing the public search API.
    private static int atLimit(Game game, int ply, boolean prune) throws ReflectiveOperationException {
        Class<?> stats = Class.forName("com.chessengine.ai.ChessAI$SearchStats");
        var constructor = stats.getDeclaredConstructor();
        constructor.setAccessible(true);
        var method = ChessAI.class.getDeclaredMethod("quiescence", Game.SearchNode.class,
                int.class, int.class, int.class, int.class, stats, boolean.class, boolean.class);
        method.setAccessible(true);
        return (int) method.invoke(new ChessAI(), game.searchRoot(), -1_000_000, 1_000_000,
                ply, 8, constructor.newInstance(), prune, true);
    }

    // Independent full-width minimax via checked public play. Fail on an
    // insufficient fixture bound instead of evaluating an unresolved check.
    private static int reference(Game game, int ply, int remaining) {
        GameStatus status = game.getStatus();
        if (status == GameStatus.CHECKMATE) return ply - ChessAI.MATE_SCORE;
        if (status.isTerminal()) return 0;
        if (!game.isInCheck()) {
            int score = new PositionEvaluator().evaluate(game.getBoard());
            return game.isWhiteToMove() ? score : -score;
        }
        assertTrue(remaining > 0, game::toFen);
        int best = Integer.MIN_VALUE;
        for (Move move : game.getAllLegalMoves()) {
            Game child = game.copy();
            assertTrue(child.playMove(move));
            best = Math.max(best, -reference(child, ply + 1, remaining - 1));
        }
        return best;
    }

    private static int verify(Game game, int ply, int bound) throws ReflectiveOperationException {
        String key = game.getSearchKey();
        int expected = reference(game, ply, bound);
        assertEquals(expected, atLimit(game, ply, true));
        assertEquals(expected, atLimit(game, ply, false));
        assertEquals(key, game.getSearchKey());
        return expected;
    }

    @Test void forcedQueenCaptureAtKiwipeteHorizon() throws Exception {
        Game game = new Game("r6r/p1ppkpb1/Bn2pn2/3P4/4P3/8/PPP2PQP/R2q1K1R w - - 0 6");
        assertTrue(game.isInCheck());
        assertEquals(1, game.getAllLegalMoves().size());
        assertEquals(475, verify(game, 10, 1));
    }

    @Test void quietInterpositionsAndAutomaticDraw() throws Exception {
        Game game = new Game("7k/8/8/8/8/8/4B1PP/r6K w - - 0 1");
        assertTrue(game.isInCheck());
        assertEquals(2, game.getAllLegalMoves().size());
        verify(game, 12, 1);
        assertEquals(0, verify(new Game("7k/8/8/8/8/8/4B1PP/r6K w - - 149 81"), 12, 1));
    }

    @Test void alternatingRookRecapturesExtendThroughRepeatedCounterchecks() throws Exception {
        Game game = new Game("4k3/8/8/8/RRRRrrrr/8/8/4K3 w - - 0 1");
        Game line = game.copy();
        for (int file : new int[]{3, 5, 2, 6, 1, 7, 0}) {
            assertTrue(line.isInCheck());
            assertTrue(line.playMove(new Move(4, file, 4, 4)));
        }
        assertTrue(line.isInCheck());
        verify(game, 10, 8);
    }

    @Test void countercheckingMateUsesAbsolutePlyAndPrecedesStaticEvaluation() throws Exception {
        Game game = new Game("r6k/1Q4pp/8/8/8/8/8/K7 w - - 0 1");
        assertTrue(game.isInCheck());
        assertEquals(ChessAI.MATE_SCORE - 11, verify(game, 10, 2));
        assertEquals(ChessAI.MATE_SCORE - 16, verify(game, 15, 2));
        assertTrue(game.playMove(new Move(1, 1, 0, 0)));
        assertEquals(GameStatus.CHECKMATE, game.getStatus());
        assertEquals(11 - ChessAI.MATE_SCORE, verify(game, 11, 0));
        assertEquals(0, verify(new Game("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1"), 11, 0));
    }

    @Test void claimableRepetitionDoesNotStopEvasionsButFivefoldDoes() throws Exception {
        Game game = new Game("r6k/8/8/8/8/8/8/K7 w - - 0 1");
        for (int i = 1; i <= 4; i++) {
            assertTrue(game.playMove(new Move(7, 0, 7, 1)));
            assertTrue(game.playMove(new Move(0, 0, 0, 1)));
            assertTrue(game.playMove(new Move(7, 1, 7, 0)));
            assertTrue(game.playMove(new Move(0, 1, 0, 0)));
            if (i == 2) {
                assertTrue(game.canClaimThreefoldRepetition());
                assertTrue(verify(game, 10, 1) < 0);
            }
        }
        assertTrue(game.isInCheck());
        assertEquals(GameStatus.DRAW_FIVEFOLD_REPETITION, game.getStatus());
        assertEquals(0, verify(game, 10, 0));
    }

    @Test void uncheckedLimitStopsEvenWithWinningCaptureAvailable() throws Exception {
        Game game = new Game("4k3/8/8/8/8/4q3/4R3/K7 w - - 0 1");
        assertFalse(game.isInCheck());
        assertTrue(verify(game, 10, 0) < 0);
    }
}
