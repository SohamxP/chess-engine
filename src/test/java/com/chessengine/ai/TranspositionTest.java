package com.chessengine.ai;

import com.chessengine.board.Move;
import com.chessengine.game.Game;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

// Inject synthetic table entries without adding a production test interface.
class TranspositionTest {
    private final Map<String, Object> table = new HashMap<>();
    private record Visit(int score, String bound, long nodes, long hits, long cuts) {}

    private static Class<?> nested(String name) throws Exception {
        return Class.forName(ChessAI.class.getName() + "$" + name);
    }

    private void seed(Game game, int depth, int score, String type, Move hint) throws Exception {
        var bound = nested("Bound");
        var ctor = nested("Transposition").getDeclaredConstructor(int.class, int.class, bound, Move.class);
        ctor.setAccessible(true);
        var field = bound.getDeclaredField(type);
        field.setAccessible(true);
        table.put(game.getSearchKey(), ctor.newInstance(depth, score, field.get(null), hint));
    }

    private long count(Object stats, String name) throws Exception {
        var field = stats.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getLong(stats);
    }

    private Visit visit(Game g, int ply, int alpha, int beta) throws Exception {
        var ctor = nested("SearchStats").getDeclaredConstructor();
        ctor.setAccessible(true);
        var stats = ctor.newInstance();
        var pairs = new ChessAI.Killers[ply + 1];
        pairs[ply] = new ChessAI.Killers();
        var method = ChessAI.class.getDeclaredMethod("negamax", Game.SearchNode.class, int.class,
                int.class, int.class, int.class, stats.getClass(), Map.class, pairs.getClass(),
                boolean.class, boolean.class);
        method.setAccessible(true);
        int score = (int) method.invoke(new ChessAI(), g.searchRoot(), 1, alpha, beta, ply,
                stats, table, pairs, true, true);
        var field = nested("Transposition").getDeclaredField("type");
        field.setAccessible(true);
        return new Visit(score, field.get(table.get(g.getSearchKey())).toString(),
                count(stats, "nodes"), count(stats, "transpositionHits"), count(stats, "cutoffs"));
    }

    // From start every one-ply leaf is quiet. Use public play and static evaluation only.
    private int independentScore(Game game) {
        return game.getAllLegalMoves().stream().mapToInt(move -> {
            var child = game.copy();
            assertTrue(child.playMove(move));
            return new PositionEvaluator().evaluate(child.getBoard());
        }).max().orElseThrow();
    }

    @Test void exactAndInsufficientDepth() throws Exception {
        var game = new Game();
        int value = independentScore(game);
        seed(game, 0, -1234, "EXACT", game.getAllLegalMoves().getFirst());
        var searched = visit(game, 2, -100, 100);
        assertEquals(value, searched.score());
        assertEquals("EXACT", searched.bound());
        assertEquals(1, searched.hits());
        assertTrue(searched.nodes() > 1);
        assertEquals(new Visit(value, "EXACT", 1, 1, 0), visit(game, 2, -100, 100));
    }

    @Test void classifyAgainstOriginalWindowAndCutAtEquality() throws Exception {
        var game = new Game();
        int value = independentScore(game);
        for (String type : new String[]{"LOWER", "UPPER"}) {
            table.clear();
            boolean lower = type.equals("LOWER");
            int alpha = lower ? -100 : value;
            int beta = lower ? value : 100;
            var first = visit(game, 2, alpha, beta);
            assertEquals(value, first.score());
            assertEquals(type, first.bound());
            assertEquals(new Visit(value, type, 1, 1, 1), visit(game, 2, alpha, beta));
            var widened = visit(game, 2, -100, 100);
            assertEquals(value, widened.score());
            assertEquals("EXACT", widened.bound());
            assertEquals(1, widened.hits());
            // Raising alpha cuts at every quiet leaf. Lowering beta cuts on the preferred best move.
            if (lower) assertEquals(game.getAllLegalMoves().size(), widened.cuts());
            else assertEquals(2, widened.nodes());
        }
    }

    @Test void sameFenWithDifferentRepetitionsMisses() throws Exception {
        var game = new Game();
        for (var move : new Move[]{new Move(7,6,5,5), new Move(0,6,2,5),
                new Move(5,5,7,6), new Move(2,5,0,6)}) assertTrue(game.playMove(move));
        var fresh = new Game(game.toFen());
        assertNotEquals(game.getSearchKey(), fresh.getSearchKey());
        seed(game, 1, 444, "EXACT", null);
        var result = visit(fresh, 4, -100, 100);
        assertEquals(0, result.hits());
        assertEquals(independentScore(fresh), result.score());
    }

    @Test void clocksSeparateMateDistancesWithinOneRootSearch() throws Exception {
        String fen = "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq g3 0 ";
        var early = new Game(fen + "2");
        var late = new Game(fen + "4");
        assertNotEquals(early.getSearchKey(), late.getSearchKey());
        for (int ply : new int[]{3, 7}) {
            Game g = ply == 3 ? early : late;
            var result = visit(g, ply, -100001, 100001);
            assertEquals(0, result.hits());
            assertEquals(ChessAI.MATE_SCORE - ply - 1, result.score());
            assertEquals(new Visit(result.score(), "EXACT", 1, 1, 0), visit(g, ply, -100001, 100001));
        }
    }
}
