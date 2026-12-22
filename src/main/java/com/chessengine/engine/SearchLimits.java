package com.chessengine.engine;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bounded search limits: fixed depth, fixed node count, wall-clock deadline,
 * and cooperative cancellation flag.
 */
public final class SearchLimits {
    public final int maxDepth;
    public final long maxNodes;
    public final long deadlineNanos; // 0 = no deadline
    public final AtomicBoolean stopFlag;
    public final AtomicBoolean secondaryStopFlag;

    public SearchLimits(int maxDepth, long maxNodes, long timeLimitMillis, AtomicBoolean stopFlag) {
        this(maxDepth, maxNodes, timeLimitMillis, stopFlag, null);
    }

    public SearchLimits(int maxDepth, long maxNodes, long timeLimitMillis,
                        AtomicBoolean stopFlag, AtomicBoolean secondaryStopFlag) {
        this.maxDepth = Math.max(1, Math.min(maxDepth, 64));
        this.maxNodes = maxNodes;
        this.deadlineNanos = timeLimitMillis > 0 ? System.nanoTime() + timeLimitMillis * 1_000_000L : 0L;
        this.stopFlag = stopFlag;
        this.secondaryStopFlag = secondaryStopFlag;
    }

    public static SearchLimits fixedDepth(int depth) {
        return new SearchLimits(depth, 0L, 0L, null);
    }

    public static SearchLimits fixedNodes(long nodes) {
        return new SearchLimits(64, nodes, 0L, null);
    }

    public static SearchLimits timed(long timeLimitMillis) {
        return new SearchLimits(64, 0L, timeLimitMillis, null);
    }

    public static SearchLimits timed(long timeLimitMillis, AtomicBoolean stopFlag) {
        return new SearchLimits(64, 0L, timeLimitMillis, stopFlag);
    }

    public boolean isStopped(long nodes) {
        if (stopFlag != null && stopFlag.get()) return true;
        if (secondaryStopFlag != null && secondaryStopFlag.get()) return true;
        if (maxNodes > 0 && nodes >= maxNodes) return true;
        return deadlineNanos > 0 && System.nanoTime() >= deadlineNanos;
    }
}
