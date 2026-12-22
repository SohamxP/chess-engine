package com.chessengine.engine;

import com.chessengine.ai.ChessAI;
import com.chessengine.ai.SearchResult;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.Game;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BitboardSearchTest {
    @Test void conservativeSearchMatchesLegacyScoreOnCorePositions() {
        String[] fens = {
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            "3q2k1/3r4/8/8/8/8/8/3QK3 w - - 0 1",
            "4k3/4p3/8/8/8/8/4P3/4K3 w - - 0 1",
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "6k1/5ppp/8/8/8/8/5PPP/4R1K1 w - - 0 24"
        };
        ChessAI legacy = new ChessAI();
        BitboardSearch fast = new BitboardSearch(SearchConfig.CONSERVATIVE, new TranspositionTable(4));
        for (String fen : fens) {
            Game game = new Game(fen);
            BitboardPosition pos = BitboardPosition.fromFen(fen);
            for (int depth = 1; depth <= 3; depth++) {
                SearchResult ref = legacy.search(game, depth);
                BitboardSearchResult res = fast.search(pos, SearchLimits.fixedDepth(depth));
                assertEquals(ref.scoreCentipawns(), res.scoreCp(),
                    "Score mismatch on " + fen + " d" + depth);
                assertTrue(pos.findLegalMove(res.bestMoveUci()) != 0, "Returned illegal move");
            }
        }
    }

    @Test void findsMateInOneAndNormalizesMateScoresInTT() {
        // Back rank mate: Re8#
        BitboardPosition pos = BitboardPosition.fromFen("6k1/5ppp/8/8/8/8/5PPP/4R1K1 w - - 0 24");
        BitboardSearch search = new BitboardSearch(SearchConfig.FULL, new TranspositionTable(2));
        BitboardSearchResult r = search.search(pos, SearchLimits.fixedDepth(4));
        assertEquals("e1e8", r.bestMoveUci());
        assertEquals(TranspositionTable.MATE_SCORE - 1, r.scoreCp());

        // Mate-score normalization round-trip
        int mateIn5AtPly3 = TranspositionTable.MATE_SCORE - 5;
        int stored = TranspositionTable.scoreToTT(mateIn5AtPly3, 3);
        assertEquals(mateIn5AtPly3, TranspositionTable.scoreFromTT(stored, 3));
        assertEquals(TranspositionTable.MATE_SCORE - 7, TranspositionTable.scoreFromTT(stored, 5));
    }

    @Test void seesWinningEqualAndLosingCaptures() {
        // White Q captures undefended black R on d7 vs defended pawn
        BitboardPosition p = BitboardPosition.fromFen("3q2k1/3r4/8/8/8/8/8/3QK3 w - - 0 1");
        int qxd7 = p.findLegalMove("d1d7");
        assertTrue(qxd7 != 0);
        assertTrue(StaticExchangeEvaluator.see(p, qxd7) < 0, "Qxd7 defended by Qd8 must be negative SEE");

        // Winning capture: PxN undefended
        BitboardPosition win = BitboardPosition.fromFen("4k3/8/8/3n4/4P3/8/8/4K3 w - - 0 1");
        int exd5 = win.findLegalMove("e4d5");
        assertEquals(320, StaticExchangeEvaluator.see(win, exd5));
    }

    @Test void fixedNodeAndCancellationLimitsStopCleanly() {
        BitboardPosition pos = BitboardPosition.fromFen(
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
        BitboardSearch search = new BitboardSearch(SearchConfig.FULL, new TranspositionTable(4));

        BitboardSearchResult bounded = search.search(pos, SearchLimits.fixedNodes(5_000));
        assertTrue(bounded.aborted());
        assertTrue(bounded.nodes() >= 5_000 && bounded.nodes() < 15_000);
        assertTrue(pos.findLegalMove(bounded.bestMoveUci()) != 0);

        AtomicBoolean stop = new AtomicBoolean(true);
        BitboardSearchResult cancelled = search.search(pos, SearchLimits.timed(5_000, stop));
        assertTrue(cancelled.aborted());
        assertTrue(pos.findLegalMove(cancelled.bestMoveUci()) != 0);
    }

    @Test void evaluatorMatchesLegacyPositionEvaluator() {
        String[] fens = {
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
            "3q2k1/3r4/8/8/8/8/8/3QK3 b - - 0 1"
        };
        com.chessengine.ai.PositionEvaluator legacy = new com.chessengine.ai.PositionEvaluator();
        for (String fen : fens) {
            Game g = new Game(fen);
            BitboardPosition pos = BitboardPosition.fromFen(fen);
            int expected = legacy.evaluate(g.getBoard()) * (pos.whiteToMove ? 1 : -1);
            assertEquals(expected, BitboardEvaluator.BASELINE.evaluate(pos), fen);
        }
    }
}
