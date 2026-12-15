package com.chessengine.board;

import com.chessengine.game.Game;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoardCopyTest {
    @Test void preservesEverySquareAndStateField() {
        for (String fen : new String[]{
                "r3k2r/8/8/8/3Pp3/8/8/R3K2R b Kq d3 0 42",
                "r3k2r/8/8/3pP3/8/8/8/R3K2R w Qk d6 0 17",
                "r3k2r/8/8/8/8/8/8/R3K2R b KQ - 99 81"}) {
            Board source = FenParser.parse(fen);
            Board copy = source.copy();
            assertNotSame(source, copy);
            assertEquals(fen, copy.toFen());
            for (int r = 0; r < 8; r++)
                for (int c = 0; c < 8; c++)
                    assertEquals(source.getPiece(r, c), copy.getPiece(r, c));
            assertEquals(source.getEnPassantRow(), copy.getEnPassantRow());
            assertEquals(source.getEnPassantCol(), copy.getEnPassantCol());
        }
    }

    @Test void enPassantAndCastlingOnSeparateBranchesStayIndependent() {
        String fen = "r3k2r/8/8/8/3Pp3/8/8/R3K2R b Kq d3 0 42";
        Board source = FenParser.parse(fen);
        Board copy = source.copy();
        Board sibling = source.copy();

        copy.makeMove(new Move(4, 4, 5, 3));
        assertEquals(fen, source.toFen());
        source.makeMove(new Move(0, 4, 0, 2));
        assertEquals("2kr3r/8/8/8/3Pp3/8/8/R3K2R w K - 1 43", source.toFen());
        assertEquals("r3k2r/8/8/8/8/3p4/8/R3K2R w Kq - 0 43", copy.toFen());
        assertEquals(fen, sibling.toFen());
    }

    @Test void defensiveSnapshotCannotChangeGameOrRepetitionIdentity() {
        Game game = new Game();
        String key = game.getSearchKey();
        Board snapshot = game.getBoard();
        snapshot.makeMove(new Move(6, 4, 4, 4));
        assertEquals(key, game.getSearchKey());
        assertTrue(game.makeMove(new Move(6, 3, 4, 3)));
        assertEquals('P', snapshot.getPiece(6, 3));
        assertEquals('.', game.getBoard().getPiece(4, 4));
    }
}
