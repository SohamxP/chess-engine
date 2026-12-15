package com.chessengine.game;

import com.chessengine.board.Move;
import com.chessengine.game.Game.SearchNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SearchNodeTest {
    private static Move generated(SearchNode node, Move coordinates) {
        return node.legalMoves().stream().filter(coordinates::equals).findFirst().orElseThrow();
    }

    @Test void onlyThisNodesGeneratedObjectsCanCreateChildren() {
        Game game = new Game();
        SearchNode root = game.searchRoot();
        String key = root.getSearchKey();
        Move e4 = generated(root, new Move(6, 4, 4, 4));
        Move foreign = generated(game.searchRoot(), e4);
        assertEquals(e4, foreign);
        assertThrows(IllegalArgumentException.class, () -> root.child(foreign));
        assertThrows(IllegalArgumentException.class, () -> root.child(new Move(6, 4, 4, 4)));
        assertThrows(IllegalArgumentException.class, () -> root.child(null));
        assertThrows(IllegalArgumentException.class, () -> root.regenerateMoves().child(e4));
        assertThrows(UnsupportedOperationException.class, () -> root.legalMoves().clear());

        assertTrue(game.playMove(e4));
        SearchNode child = root.child(e4);
        assertEquals(game.getSearchKey(), child.getSearchKey());
        assertThrows(IllegalArgumentException.class, () -> child.child(e4));
        assertFalse(game.makeMove(e4));
        assertFalse(game.playMove(new Move(1, 4, 4, 4)));
        assertEquals(child.getSearchKey(), game.getSearchKey());
        root.getBoard().makeMove(e4);
        assertEquals(key, root.getSearchKey());
        assertEquals(child.getSearchKey(), root.child(e4).getSearchKey());
    }

    @Test void specialMoveChildrenMatchCheckedPlayIncludingHistoryAndClocks() {
        for (String fen : new String[]{
                "r3k2r/8/8/3pP3/8/8/8/R3K2R w KQkq d6 0 12",
                "r3k2r/8/8/8/3Pp3/8/8/R3K2R b KQkq d3 0 42",
                "1r2k3/P7/8/8/8/8/8/4K3 w - - 12 4",
                "4k2r/8/8/8/8/8/8/R3K3 w - - 149 81"}) {
            Game game = new Game(fen);
            SearchNode root = game.searchRoot();
            assertEquals(game.getAllLegalMoves(), root.legalMoves());
            for (Move move : root.legalMoves()) {
                Game checked = game.copy();
                assertTrue(checked.playMove(move));
                SearchNode child = root.child(move);
                assertEquals(checked.getSearchKey(), child.getSearchKey());
                assertEquals(checked.getStatus(), child.status());
                assertEquals(checked.getAllLegalMoves(), child.legalMoves());
            }
            assertEquals(game.getSearchKey(), root.getSearchKey());
        }
    }

    @Test void historySurvivesCyclesAndTerminalNodesCannotAdvance() {
        Game game = new Game();
        SearchNode node = game.searchRoot();
        Move[] cycle = {new Move(7, 6, 5, 5), new Move(0, 6, 2, 5),
                new Move(5, 5, 7, 6), new Move(2, 5, 0, 6)};
        Move stale = generated(node, cycle[0]);
        for (int i = 1; i <= 4; i++) {
            for (Move move : cycle) {
                node = node.child(generated(node, move));
                assertTrue(game.playMove(move));
                assertEquals(game.getSearchKey(), node.getSearchKey());
                assertEquals(game.getStatus(), node.status());
            }
            if (i == 2) {
                SearchNode repeated = node;
                assertThrows(IllegalArgumentException.class, () -> repeated.child(stale));
                Game claimed = game.copy();
                assertTrue(claimed.claimDraw(DrawClaim.THREEFOLD_REPETITION));
                SearchNode stopped = claimed.searchRoot();
                assertEquals(GameStatus.DRAW_THREEFOLD_REPETITION, stopped.status());
                assertThrows(IllegalStateException.class, () -> stopped.child(stale));
            }
        }
        SearchNode terminal = node;
        assertEquals(GameStatus.DRAW_FIVEFOLD_REPETITION, terminal.status());
        assertThrows(IllegalStateException.class, () -> terminal.child(terminal.legalMoves().getFirst()));
    }
}
