package com.chessengine.api;

import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearchResult;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SearchAdmissionServiceTest {
    @Test void rejectsExcessLoadWithCapacityException() throws Exception {
        SearchAdmissionService service = new SearchAdmissionService(1, 1, 5_000L, 500_000L, 1);
        BitboardPosition kiwipete = BitboardPosition.fromFen(
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
        AtomicInteger rejected = new AtomicInteger();
        AtomicInteger succeeded = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(12)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                        BitboardSearchResult r = service.executeSearch(kiwipete.copy(), 6);
                        if (r.bestMove() != 0) succeeded.incrementAndGet();
                    } catch (SearchCapacityException e) {
                        rejected.incrementAndGet();
                    } catch (InterruptedException ignored) { }
                }));
            }
            start.countDown();
            for (Future<?> f : futures) f.get();
        } finally {
            service.shutdown();
        }
        assertTrue(succeeded.get() >= 1);
        assertTrue(rejected.get() >= 1, "Expected admission control to reject excess bursts");
        var metrics = service.metricsSnapshot(0, 100);
        assertEquals((long) rejected.get(), metrics.get("searchesRejected"));
        assertFalse(service.isReady());
    }

    @Test void cancelsSearchCleanlyWhenStopFlagSet() {
        SearchAdmissionService service = new SearchAdmissionService(1, 4, 5_000L, 2_000_000L, 1);
        try {
            AtomicBoolean cancel = new AtomicBoolean(true);
            assertThrows(SearchCapacityException.class,
                () -> service.executeSearch(BitboardPosition.startPosition(), 3, 5_000L, 10_000L, cancel));
            assertEquals(1L, service.metricsSnapshot(0, 100).get("searchesCancelled"));
        } finally {
            service.shutdown();
        }
    }
}
