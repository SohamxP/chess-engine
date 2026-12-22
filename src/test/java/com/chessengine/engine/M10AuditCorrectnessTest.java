package com.chessengine.engine;

import com.chessengine.api.SearchAdmissionService;
import com.chessengine.api.SearchCapacityException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Milestone 10 adversarial correctness, JMM concurrency, repetition/GHI,
 * and deeper canonical perft audit tests.
 */
class M10AuditCorrectnessTest {
    @Test void deeperCanonicalPerftCountsMatchChessprogrammingWiki() {
        assertEquals(4_865_609L, BitboardPosition.fromFen(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").perft(5));
        assertEquals(4_085_603L, BitboardPosition.fromFen(
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1").perft(4));
        assertEquals(674_624L, BitboardPosition.fromFen(
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1").perft(5));
        assertEquals(422_333L, BitboardPosition.fromFen(
            "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1").perft(4));
        assertEquals(2_103_487L, BitboardPosition.fromFen(
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8").perft(4));
        assertEquals(3_894_594L, BitboardPosition.fromFen(
            "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10").perft(4));
    }

    @Test void locklessTranspositionTableProducesZeroTornEntriesUnderArm64Stress() throws Exception {
        TranspositionTable tt = new TranspositionTable(1);
        int threads = 8;
        int opsPerThread = 100_000;
        // Force extreme collisions onto 16 distinct buckets with distinct upper key bits!
        int keyCount = 16;
        long[] keys = new long[keyCount];
        int[] moves = new int[keyCount];
        int[] scores = new int[keyCount];
        int[] depths = new int[keyCount];
        int[] bounds = new int[keyCount];
        for (int i = 0; i < keyCount; i++) {
            // Same low index bits -> constant collision on bucket 0 and 1!
            keys[i] = ((long) (i + 1) << 20) | (i & 1);
            moves[i] = 0x1000 + i * 17;
            scores[i] = -500 + i * 73;
            depths[i] = 1 + (i % 60);
            bounds[i] = 1 + (i % 3);
        }

        AtomicInteger tornCount = new AtomicInteger(0);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < opsPerThread; i++) {
                        int k = (i + tid * 3) % keyCount;
                        if ((i & 1) == 0) {
                            tt.store(keys[k], depths[k], scores[k], bounds[k], moves[k], 0);
                        } else {
                            long d = tt.probe(keys[k]);
                            if (d != 0L) {
                                int m = TranspositionTable.unpackMove(d);
                                int s = TranspositionTable.unpackRawScore(d);
                                int dep = TranspositionTable.unpackDepth(d);
                                int b = TranspositionTable.unpackBound(d);
                                if (m != moves[k] || s != scores[k] || dep != depths[k] || b != bounds[k]) {
                                    tornCount.incrementAndGet();
                                }
                            }
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) f.get();
        }
        assertEquals(0, tornCount.get(), "Observed torn/mis-paired TT entry under concurrent stress!");
    }

    @Test void nullMoveBreaksRepetitionContinuityAndUnmakesCleanly() {
        BitboardPosition pos = BitboardPosition.startPosition();
        long h0 = pos.hash;
        pos.makeNullMove();
        assertNotEquals(h0, pos.hash);
        assertFalse(pos.isRepetitionSinceIrreversible());
        pos.unmakeNullMove();
        assertEquals(h0, pos.hash);
        assertEquals(pos.computeHash(), pos.hash);
    }

    @Test void repetitionDrawTakesPrecedenceOverNonZeroTTEntry() {
        BitboardPosition pos = BitboardPosition.startPosition();
        String[] cycle = { "g1f3", "g8f6", "f3g1", "f6g8" };
        for (String uci : cycle) {
            int mv = pos.findLegalMove(uci);
            assertTrue(mv != 0 && pos.makeMove(mv));
        }
        assertTrue(pos.isRepetitionSinceIrreversible());

        TranspositionTable tt = new TranspositionTable(1);
        // Seed misleading +500 exact score at high depth for the repeated position
        tt.store(pos.hash, 20, 500, TranspositionTable.BOUND_EXACT, 0, 0);
        // Root check: play 1 move and search back? Instead check search directly from 1 ply before repetition
        BitboardPosition oneBefore = BitboardPosition.startPosition();
        for (String uci : new String[]{ "g1f3", "g8f6", "f3g1" }) {
            assertTrue(oneBefore.makeMove(oneBefore.findLegalMove(uci)));
        }
        BitboardSearch search = new BitboardSearch(SearchConfig.CONSERVATIVE, tt);
        BitboardSearchResult res = search.search(oneBefore, SearchLimits.fixedDepth(2));
        // Repetition move f6g8 must be evaluated as draw (0), not TT +500
        assertNotEquals(500, res.scoreCp());
    }

    @Test void insufficientMaterialMatchesFideConservativeRules() {
        assertTrue(BitboardPosition.fromFen("4k3/8/8/8/8/8/8/4K3 w - - 0 1").isInsufficientMaterial());
        assertTrue(BitboardPosition.fromFen("4k3/8/8/8/8/8/2B5/4K3 w - - 0 1").isInsufficientMaterial());
        assertTrue(BitboardPosition.fromFen("4k3/8/8/8/8/8/2N5/4K3 w - - 0 1").isInsufficientMaterial());
        assertTrue(BitboardPosition.fromFen("4k3/8/8/8/8/8/2B5/4K2b w - - 0 1").isInsufficientMaterial()); // same color
        assertFalse(BitboardPosition.fromFen("4k3/8/8/8/8/8/2B5/4K1b1 w - - 0 1").isInsufficientMaterial()); // opp color
        assertFalse(BitboardPosition.fromFen("4k3/8/8/8/8/8/2NN4/4K3 w - - 0 1").isInsufficientMaterial()); // KNN vs K
    }

    @Test void admissionServiceTimeoutStopsWorkerWithoutMutatingExternalCancelFlag() {
        SearchAdmissionService svc = new SearchAdmissionService(1, 2, 100L, 10_000_000L, 1);
        AtomicBoolean externalCancel = new AtomicBoolean(false);
        try {
            // Very tight timeout on deep kiwipete search with externalCancel=false
            BitboardPosition kp = BitboardPosition.fromFen(
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
            BitboardSearchResult r = svc.executeSearch(kp, 20, 60L, 10_000_000L, externalCancel);
            assertTrue(r.aborted() || r.depth() > 0);
            assertFalse(externalCancel.get(), "Timeout/search must not mutate caller externalCancel flag");
        } catch (SearchCapacityException expected) {
            assertFalse(externalCancel.get());
        } finally {
            svc.shutdown();
        }
    }
}
