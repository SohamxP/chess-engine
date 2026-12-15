package com.chessengine.board;

import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CandidateSimulationTest {
    private static void assertRestored(Board expected, Board actual) {
        assertNotSame(expected, actual);
        assertEquals(expected.toFen(), actual.toFen());
        assertEquals(expected.getEnPassantRow(), actual.getEnPassantRow());
        assertEquals(expected.getEnPassantCol(), actual.getEnPassantCol());
    }

    private static void roundTrip(String fen, Move... siblings) {
        Board source = FenParser.parse(fen);
        // Retain the test probe only to inspect the scratch board after finally.
        Board[] probe = new Board[1];
        String[] simulated = new String[1];
        Predicate<Move> test = source.candidateTest(candidate -> {
            simulated[0] = candidate.toFen();
            if (probe[0] != null) assertSame(probe[0], candidate);
            probe[0] = candidate;
            assertEquals(fen, source.toFen());
            return true;
        });
        for (Move move : siblings) {
            Board expected = source.copy();
            expected.makeMove(move);
            assertTrue(test.test(move));
            assertEquals(fen, source.toFen());
            assertRestored(source, probe[0]);
            assertEquals(expected.toFen(), simulated[0]);
        }
    }

    @Test void quietCaptureEnPassantAndBothCastlesRestoreAllFields() {
        roundTrip("r3k2r/8/8/8/3Pp3/8/8/R3K2R b KQkq d3 0 42",
                new Move(4, 4, 5, 3), new Move(0, 4, 0, 2), new Move(0, 4, 0, 6),
                new Move(0, 7, 7, 7), new Move(0, 0, 1, 0));
        roundTrip("r3k2r/8/8/8/8/8/4P3/R3K2R w Kq - 99 67",
                new Move(6, 4, 4, 4), new Move(7, 0, 0, 0), new Move(7, 4, 7, 6));
    }

    @Test void promotionsAndUnderpromotionCapturesRestorePawnAndRook() {
        roundTrip("r3k3/1P6/8/8/8/8/8/4K3 w q - 14 27",
                new Move(1, 1, 0, 0, 'N'), new Move(1, 1, 0, 1, 'Q'));
    }

    @Test void exceptionAndFalseResultRestoreBeforeNextCandidate() {
        Board source = FenParser.parse("r3k2r/8/8/8/3Pp3/8/8/R3K2R b KQkq d3 0 42");
        Board[] probe = new Board[1];
        Predicate<Move> test = source.candidateTest(candidate -> {
            probe[0] = candidate;
            if (candidate.getPiece(5, 3) == 'p') throw new IllegalStateException("king check failed");
            assertEquals("2kr3r/8/8/8/3Pp3/8/8/R3K2R w KQ - 1 43", candidate.toFen());
            return false;
        });
        assertThrows(IllegalStateException.class, () -> test.test(new Move(4, 4, 5, 3)));
        assertRestored(source, probe[0]);
        assertFalse(test.test(new Move(0, 4, 0, 2)));
        assertRestored(source, probe[0]);
    }
}
