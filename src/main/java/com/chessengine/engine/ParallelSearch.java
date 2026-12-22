package com.chessengine.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded Lazy SMP parallel search over a shared lockless {@link TranspositionTable}.
 *
 * <p>Each worker owns an independent {@link BitboardPosition} copy and a
 * thread-local {@link BitboardSearch} (move buffers, killers, history, PV table).
 * No locks are acquired inside the search loop; the shared TT uses XOR key
 * verification ({@code keys[i] = key ^ data}) to prevent torn reads.
 * Approximate TT telemetry counters are non-atomic to avoid cache-line bouncing.
 */
public final class ParallelSearch implements AutoCloseable {
    public static final int MAX_THREADS = 8;

    private final int threads;
    private final SearchConfig config;
    private final BitboardEvaluator evaluator;
    private final TranspositionTable tt;
    private final ExecutorService executor;

    public ParallelSearch(int threads, SearchConfig config, BitboardEvaluator evaluator, TranspositionTable tt) {
        if (threads < 1 || threads > MAX_THREADS) {
            throw new IllegalArgumentException("Threads must be between 1 and " + MAX_THREADS);
        }
        this.threads = threads;
        this.config = config;
        this.evaluator = evaluator;
        this.tt = tt;
        if (threads > 1) {
            AtomicInteger idx = new AtomicInteger(1);
            ThreadFactory tf = r -> {
                Thread t = new Thread(r, "plysense-smp-" + idx.getAndIncrement());
                t.setDaemon(true);
                return t;
            };
            this.executor = Executors.newFixedThreadPool(threads - 1, tf);
        } else {
            this.executor = null;
        }
    }

    public ParallelSearch(int threads, SearchConfig config, TranspositionTable tt) {
        this(threads, config, BitboardEvaluator.BASELINE, tt);
    }

    public int getThreads() { return threads; }
    public TranspositionTable getTranspositionTable() { return tt; }

    /**
     * Runs a Lazy SMP search. All helpers stop immediately when the main worker
     * finishes, reaches the deadline/node limit, or {@code limits.stopFlag} fires.
     */
    public BitboardSearchResult search(BitboardPosition root, SearchLimits limits) {
        if (threads == 1) {
            BitboardSearch single = new BitboardSearch(config, evaluator, tt);
            return single.search(root.copy(), limits);
        }

        long startNanos = System.nanoTime();
        tt.newSearch();

        AtomicBoolean sharedStop = new AtomicBoolean(false);
        // Propagate external stopFlag into sharedStop
        long remainingMs = limits.deadlineNanos > 0
            ? Math.max(1L, (limits.deadlineNanos - System.nanoTime()) / 1_000_000L)
            : 0L;
        SearchLimits mainLimits = new SearchLimits(limits.maxDepth, limits.maxNodes, remainingMs, sharedStop);
        // Helper threads run until sharedStop is set (same maxDepth + optional +1 diversity)
        List<Future<BitboardSearchResult>> futures = new ArrayList<>(threads - 1);
        AtomicBoolean cancelledByCaller = new AtomicBoolean(false);
        Thread watcher = null;
        if (limits.stopFlag != null) {
            if (limits.stopFlag.get()) {
                sharedStop.set(true);
                cancelledByCaller.set(true);
            } else {
                watcher = new Thread(() -> {
                    while (!sharedStop.get()) {
                        if (limits.stopFlag.get()) {
                            cancelledByCaller.set(true);
                            sharedStop.set(true);
                            return;
                        }
                        try {
                            Thread.sleep(1L);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }, "plysense-smp-cancel");
                watcher.setDaemon(true);
                watcher.start();
            }
        }

        for (int i = 1; i < threads; i++) {
            final int workerId = i;
            BitboardPosition copy = root.copy();
            // Classic Lazy SMP diversity: odd helpers push one extra depth or run with slightly different limits
            SearchLimits helperLimits = new SearchLimits(
                Math.min(64, limits.maxDepth + (workerId % 2 == 1 ? 0 : 1)),
                0L,
                remainingMs,
                sharedStop
            );
            // Helper threads don't need to re-call tt.newSearch()
            Callable<BitboardSearchResult> task = () -> {
                BitboardSearch worker = new BitboardSearch(config, evaluator, tt);
                return worker.search(copy, helperLimits, null, false);
            };
            futures.add(executor.submit(task));
        }

        BitboardSearch mainSearch = new BitboardSearch(config, evaluator, tt);
        BitboardSearchResult mainResult;
        try {
            mainResult = mainSearch.search(root.copy(), mainLimits, null, false);
        } finally {
            sharedStop.set(true);
            if (watcher != null) watcher.interrupt();
        }

        long totalNodes = mainResult.nodes();
        long totalQNodes = mainResult.qNodes();
        long totalCutoffs = mainResult.cutoffs();
        long totalTtHits = mainResult.ttHits();
        long totalTtCutoffs = mainResult.ttCutoffs();
        int maxSelDepth = mainResult.selDepth();
        BitboardSearchResult best = mainResult;

        for (Future<BitboardSearchResult> f : futures) {
            try {
                BitboardSearchResult r = f.get(2, TimeUnit.SECONDS);
                totalNodes += r.nodes();
                totalQNodes += r.qNodes();
                totalCutoffs += r.cutoffs();
                totalTtHits += r.ttHits();
                totalTtCutoffs += r.ttCutoffs();
                if (r.selDepth() > maxSelDepth) maxSelDepth = r.selDepth();
                if (!r.aborted() && r.depth() > best.depth() && r.bestMove() != 0) {
                    best = r;
                }
            } catch (Exception ignored) {
                f.cancel(true);
            }
        }

        long elapsed = System.nanoTime() - startNanos;
        boolean aborted = mainResult.aborted() || cancelledByCaller.get();
        return new BitboardSearchResult(
            best.bestMove(), best.scoreCp(), best.depth(), maxSelDepth,
            totalNodes, totalQNodes, totalCutoffs, totalTtHits, totalTtCutoffs,
            best.pv(), aborted, elapsed
        );
    }

    @Override
    public void close() {
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
