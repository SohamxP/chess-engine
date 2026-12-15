package com.chessengine.ai;

import com.chessengine.board.Board;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KillerMoveTest {
    private final Board start = new Board();
    private final Move a = new Move(6, 0, 5, 0);
    private final Move b = new Move(6, 1, 5, 1);
    private final Move c = new Move(6, 2, 5, 2);

    @Test void twoDistinctMovesByRecencyAndIndependentPlies() {
        var ply = new ChessAI.Killers();
        var other = new ChessAI.Killers();
        ply.record(start, a);
        ply.record(start, b);
        ply.record(start, new Move(6, 1, 5, 1));
        assertTrue(ply.bonus(b) > ply.bonus(a) && ply.bonus(a) > 0);
        ply.record(start, a);
        assertTrue(ply.bonus(a) > ply.bonus(b) && ply.bonus(b) > 0);
        ply.record(start, c);
        assertEquals(0, ply.bonus(b));
        assertTrue(ply.bonus(c) > ply.bonus(a) && ply.bonus(a) > 0);
        assertEquals(0, other.bonus(a));
        assertEquals(0, other.bonus(c));
    }

    @Test void tacticalCutoffsCannotDisplaceQuietHints() {
        var pair = new ChessAI.Killers();
        pair.record(start, a);
        pair.record(start, b);
        var node = new Game("4k3/P7/8/3pP3/8/4r3/4R3/4K3 w - d6 0 1").searchRoot();
        for (Move move : List.of(new Move(6, 4, 5, 4), new Move(3, 4, 2, 3),
                new Move(1, 0, 0, 0, 'N'), new Move(1, 0, 0, 0, 'Q'))) {
            assertTrue(node.legalMoves().contains(move));
            pair.record(node.getBoard(), move);
            assertEquals(0, pair.bonus(move));
        }
        assertTrue(pair.bonus(b) > pair.bonus(a) && pair.bonus(a) > 0);
    }

    @Test void orderingUsesOnlyAuthorizedObjectsEvenWhenHintsAreStale() {
        var old = new Game().searchRoot();
        var stale = old.legalMoves().stream().filter(a::equals).findFirst().orElseThrow();
        var pair = new ChessAI.Killers();
        pair.record(start, b);
        pair.record(start, stale);
        var node = new Game("4k3/P7/8/3pP3/8/4r3/P3R3/4K3 w - d6 0 1").searchRoot();
        var preferred = new Move(7, 4, 7, 3);
        var moves = ChessAI.orderedMoves(node, node.getBoard(), preferred, pair);
        assertEquals(preferred, moves.getFirst());
        assertEquals(7, moves.indexOf(a)); // TT, four promotions, capture, en passant
        assertFalse(moves.contains(b));
        assertEquals(node.legalMoves().size(), moves.size());
        assertThrows(IllegalArgumentException.class, () -> node.child(stale));
        for (Move move : moves) assertDoesNotThrow(() -> node.child(move));
    }

    @Test void concurrentSearchesOnOneEngineHaveIndependentOrdering() throws Exception {
        var engine = new ChessAI();
        var one = new Game();
        var two = new Game("4k3/7r/8/8/8/8/8/R3K3 b - - 0 1");
        String key = one.getSearchKey();
        String other = two.getSearchKey();
        var first = engine.search(one, 3);
        var second = engine.search(two, 4);
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 4; i++) {
                var left = pool.submit(() -> engine.search(one, 3));
                var right = pool.submit(() -> engine.search(two, 4));
                assertEquals(first, left.get());
                assertEquals(second, right.get());
            }
        }
        assertEquals(key, one.getSearchKey());
        assertEquals(other, two.getSearchKey());
    }
}
