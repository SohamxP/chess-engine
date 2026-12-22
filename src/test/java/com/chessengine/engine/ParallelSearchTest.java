package com.chessengine.engine;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParallelSearchTest {
    private static final String KIWIPETE =
        "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1";

    @Test void parallelSearchPreservesRootIntegrityAndReturnsLegalMove() {
        BitboardPosition pos = BitboardPosition.fromFen(KIWIPETE);
        String originalFen = pos.toFen();
        long originalHash = pos.hash;
        TranspositionTable tt = new TranspositionTable(8);

        for (int threads : new int[]{1, 2, 4}) {
            try (ParallelSearch ps = new ParallelSearch(threads, SearchConfig.FULL, tt)) {
                BitboardSearchResult r = ps.search(pos, SearchLimits.fixedDepth(5));
                assertEquals(originalFen, pos.toFen(), "Root FEN mutated at threads=" + threads);
                assertEquals(originalHash, pos.hash, "Root hash mutated at threads=" + threads);
                assertTrue(pos.findLegalMove(r.bestMoveUci()) != 0,
                    "Illegal move returned at threads=" + threads + ": " + r.bestMoveUci());
                assertTrue(r.depth() >= 5, "Incomplete depth at threads=" + threads);
                assertFalse(r.aborted());
            }
        }
    }

    @Test void cancellationStopsAllWorkersPromptly() throws Exception {
        BitboardPosition pos = BitboardPosition.fromFen(KIWIPETE);
        TranspositionTable tt = new TranspositionTable(8);
        AtomicBoolean stop = new AtomicBoolean(false);

        try (ParallelSearch ps = new ParallelSearch(4, SearchConfig.FULL, tt)) {
            Thread stopper = new Thread(() -> {
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ignored) { }
                stop.set(true);
            });
            stopper.start();
            long t0 = System.nanoTime();
            BitboardSearchResult r = ps.search(pos, SearchLimits.timed(5_000, stop));
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            stopper.join();

            assertTrue(r.aborted(), "Expected aborted=true after cancellation");
            assertTrue(pos.findLegalMove(r.bestMoveUci()) != 0, "Expected legal move on cancel");
            assertTrue(elapsedMs < 1_000, "Cancel took too long: " + elapsedMs + " ms");
        }
    }

    @Test void rejectsInvalidThreadCounts() {
        TranspositionTable tt = new TranspositionTable(1);
        assertThrows(IllegalArgumentException.class, () -> new ParallelSearch(0, SearchConfig.FULL, tt));
        assertThrows(IllegalArgumentException.class, () -> new ParallelSearch(9, SearchConfig.FULL, tt));
    }
}
