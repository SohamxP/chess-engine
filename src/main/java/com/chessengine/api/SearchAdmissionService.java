package com.chessengine.api;

import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearch;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TaperedEvaluator;
import com.chessengine.engine.TranspositionTable;
import jakarta.annotation.PreDestroy;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Bounded execution, admission control, cancellation, memory bounding, and
 * metrics wrapper around {@link BitboardSearch} for the Spring Boot REST API.
 */
@Service
public class SearchAdmissionService {
    private static final Logger log = LoggerFactory.getLogger(SearchAdmissionService.class);

    private final int maxConcurrent;
    private final int maxQueue;
    private final long timeoutMs;
    private final long maxNodes;
    private final int ttMiB;

    private final ThreadPoolExecutor executor;
    private final BlockingQueue<TranspositionTable> ttPool;
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    private final LongAdder submitted = new LongAdder();
    private final LongAdder completed = new LongAdder();
    private final LongAdder rejected = new LongAdder();
    private final LongAdder timedOut = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder cancelled = new LongAdder();
    private final LongAdder totalNodes = new LongAdder();
    private final LongAdder totalQueueNanos = new LongAdder();
    private final LongAdder totalExecNanos = new LongAdder();
    private final AtomicInteger activeSearches = new AtomicInteger(0);

    public SearchAdmissionService() {
        this(4, 32, 5_000L, 2_000_000L, 4);
    }

    @Autowired
    public SearchAdmissionService(
            @Value("${plysense.search.max-concurrent:4}") int maxConcurrent,
            @Value("${plysense.search.max-queue:32}") int maxQueue,
            @Value("${plysense.search.timeout-ms:5000}") long timeoutMs,
            @Value("${plysense.search.max-nodes:2000000}") long maxNodes,
            @Value("${plysense.search.tt-mib:4}") int ttMiB) {
        this.maxConcurrent = Math.max(1, maxConcurrent);
        this.maxQueue = Math.max(1, maxQueue);
        this.timeoutMs = Math.max(50L, timeoutMs);
        this.maxNodes = Math.max(100L, maxNodes);
        this.ttMiB = Math.max(1, Math.min(ttMiB, 32));

        AtomicInteger idx = new AtomicInteger(1);
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "plysense-api-search-" + idx.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        this.executor = new ThreadPoolExecutor(
            this.maxConcurrent, this.maxConcurrent,
            0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(this.maxQueue),
            tf,
            new ThreadPoolExecutor.AbortPolicy()
        );
        this.ttPool = new ArrayBlockingQueue<>(this.maxConcurrent);
        for (int i = 0; i < this.maxConcurrent; i++) {
            this.ttPool.add(new TranspositionTable(this.ttMiB));
        }
    }

    public boolean isReady() {
        return !shuttingDown.get() && !executor.isShutdown();
    }

    public BitboardSearchResult executeSearch(BitboardPosition snapshot, int depth) {
        return executeSearch(snapshot, depth, timeoutMs, maxNodes, null);
    }

    public BitboardSearchResult executeSearch(BitboardPosition snapshot, int depth,
                                              long reqTimeoutMs, long reqMaxNodes,
                                              AtomicBoolean externalCancel) {
        if (shuttingDown.get()) {
            rejected.increment();
            throw new SearchCapacityException("Service is shutting down.");
        }
        submitted.increment();
        long enqueuedAt = System.nanoTime();
        AtomicBoolean stop = new AtomicBoolean(false);
        if (externalCancel != null && externalCancel.get()) {
            cancelled.increment();
            throw new SearchCapacityException("Search cancelled before start.");
        }

        Future<BitboardSearchResult> future;
        try {
            future = executor.submit(() -> {
                long startedAt = System.nanoTime();
                totalQueueNanos.add(startedAt - enqueuedAt);
                activeSearches.incrementAndGet();
                TranspositionTable tt = ttPool.poll();
                boolean borrowed = tt != null;
                if (tt == null) tt = new TranspositionTable(ttMiB);
                try {
                    if (externalCancel != null && externalCancel.get()) {
                        stop.set(true);
                        cancelled.increment();
                        throw new SearchCapacityException("Search cancelled.");
                    }
                    tt.clear();
                    BitboardSearch engine = new BitboardSearch(SearchConfig.FULL, TaperedEvaluator.INSTANCE, tt);
                    SearchLimits limits = new SearchLimits(depth, reqMaxNodes, reqTimeoutMs,
                        externalCancel != null ? externalCancel : stop);
                    BitboardSearchResult res = engine.search(snapshot, limits);
                    totalNodes.add(res.nodes());
                    totalExecNanos.add(System.nanoTime() - startedAt);
                    return res;
                } finally {
                    activeSearches.decrementAndGet();
                    if (borrowed) ttPool.offer(tt);
                }
            });
        } catch (RejectedExecutionException rex) {
            rejected.increment();
            log.warn("event=search_rejected queue_depth={} active={} max_queue={}",
                executor.getQueue().size(), activeSearches.get(), maxQueue);
            throw new SearchCapacityException("Search capacity exceeded; please retry shortly.");
        }

        try {
            BitboardSearchResult result = future.get(reqTimeoutMs + 250L, TimeUnit.MILLISECONDS);
            completed.increment();
            return result;
        } catch (TimeoutException tex) {
            stop.set(true);
            future.cancel(true);
            timedOut.increment();
            log.warn("event=search_timeout depth={} timeout_ms={} max_nodes={}", depth, reqTimeoutMs, reqMaxNodes);
            throw new SearchCapacityException("Search exceeded time budget.");
        } catch (InterruptedException iex) {
            stop.set(true);
            future.cancel(true);
            cancelled.increment();
            Thread.currentThread().interrupt();
            throw new SearchCapacityException("Search interrupted.");
        } catch (Exception ex) {
            if (ex.getCause() instanceof SearchCapacityException sce) throw sce;
            failed.increment();
            log.error("event=search_failed depth={} error={}", depth, ex.getMessage());
            throw new IllegalStateException("Engine search failed.", ex);
        }
    }

    public Map<String, Object> metricsSnapshot(int activeSessions, int maxSessions) {
        long done = completed.sum();
        Runtime rt = Runtime.getRuntime();
        long heapUsedMiB = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long heapMaxMiB = rt.maxMemory() / (1024L * 1024L);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ready", isReady());
        m.put("shuttingDown", shuttingDown.get());
        m.put("maxConcurrent", maxConcurrent);
        m.put("maxQueue", maxQueue);
        m.put("activeSearches", activeSearches.get());
        m.put("queueDepth", executor.getQueue().size());
        m.put("activeSessions", activeSessions);
        m.put("maxSessions", maxSessions);
        m.put("ttPoolBytes", (long) maxConcurrent * ttMiB * 1024L * 1024L);
        m.put("searchesSubmitted", submitted.sum());
        m.put("searchesCompleted", done);
        m.put("searchesRejected", rejected.sum());
        m.put("searchesTimedOut", timedOut.sum());
        m.put("searchesCancelled", cancelled.sum());
        m.put("searchesFailed", failed.sum());
        m.put("totalNodes", totalNodes.sum());
        m.put("avgQueueMs", done > 0 ? Math.round((totalQueueNanos.sum() / 1e6 / done) * 1000.0) / 1000.0 : 0.0);
        m.put("avgExecMs", done > 0 ? Math.round((totalExecNanos.sum() / 1e6 / done) * 1000.0) / 1000.0 : 0.0);
        m.put("heapUsedMiB", heapUsedMiB);
        m.put("heapMaxMiB", heapMaxMiB);
        return m;
    }

    @PreDestroy
    public void shutdown() {
        shuttingDown.set(true);
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
