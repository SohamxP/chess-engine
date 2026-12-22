package com.chessengine.engine;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;

/**
 * Bounded, power-of-two, flat primitive-array transposition table (16 bytes/entry).
 * Uses the lockless XOR trick with {@link VarHandle} release/acquire publication
 * ordering so concurrent Lazy SMP workers on weakly-ordered CPUs (e.g. ARM64)
 * never observe torn or mis-paired entries without requiring mutexes.
 *
 * <p>Packed {@code data} layout (64 bits):
 * <pre>
 * bits  0..26 : bestMove (27 bits; matches BitMove)
 * bits 27..45 : score (19-bit signed bias: score + 200_000)
 * bits 46..52 : depth (0..127)
 * bits 53..54 : bound (0=NONE, 1=EXACT, 2=LOWER, 3=UPPER)
 * bits 55..62 : age (0..255)
 * </pre>
 */
public final class TranspositionTable {
    public static final int BOUND_NONE  = 0;
    public static final int BOUND_EXACT = 1;
    public static final int BOUND_LOWER = 2;
    public static final int BOUND_UPPER = 3;

    private static final int SCORE_BIAS = 200_000;
    public static final int MATE_SCORE = 100_000;
    public static final int MATE_THRESHOLD = 99_000;

    private static final VarHandle LONG_ARRAY = MethodHandles.arrayElementVarHandle(long[].class);

    private final long[] keys;
    private final long[] data;
    private final int mask;
    private final int size;
    private volatile int age;

    // Telemetry (single-threaded / approximate under parallel Lazy SMP)
    private long lookups;
    private long hits;
    private long cutoffs;
    private long stores;
    private long collisions;
    private long overwrites;

    public TranspositionTable(int sizeMiB) {
        long targetBytes = Math.max(1L, sizeMiB) * 1024L * 1024L;
        long rawEntries = targetBytes / 16L;
        int entries = 1;
        while ((entries << 1) <= rawEntries && entries < (1 << 24)) {
            entries <<= 1;
        }
        this.size = entries;
        this.mask = entries - 1;
        this.keys = new long[entries];
        this.data = new long[entries];
    }

    public int entryCount() { return size; }
    public long memoryBytes() { return (long) size * 16L; }

    public void clear() {
        Arrays.fill(keys, 0L);
        Arrays.fill(data, 0L);
        age = 0;
        resetStats();
    }

    public void newSearch() {
        age = (age + 1) & 0xFF;
    }

    public void resetStats() {
        lookups = hits = cutoffs = stores = collisions = overwrites = 0L;
    }

    public long getLookups() { return lookups; }
    public long getHits() { return hits; }
    public long getCutoffs() { return cutoffs; }
    public long getStores() { return stores; }
    public long getCollisions() { return collisions; }
    public long getOverwrites() { return overwrites; }
    public void recordCutoff() { cutoffs++; }

    public int usedEntries() {
        int used = 0;
        for (int i = 0; i < size; i++) {
            if (data[i] != 0L) used++;
        }
        return used;
    }

    /** Probe entry. Returns packed {@code data} on hit, or {@code 0L} on miss. */
    public long probe(long key) {
        lookups++;
        int idx = (int) (key & mask);
        long d = (long) LONG_ARRAY.getAcquire(data, idx);
        if (d == 0L) return 0L;
        long storedKey = ((long) LONG_ARRAY.getOpaque(keys, idx)) ^ d;
        if (storedKey == key) {
            hits++;
            return d;
        }
        collisions++;
        return 0L;
    }

    public void store(long key, int depth, int score, int bound, int move, int ply) {
        int idx = (int) (key & mask);
        long existing = (long) LONG_ARRAY.getAcquire(data, idx);
        int existingDepth = existing == 0L ? -1 : unpackDepth(existing);
        int existingAge = existing == 0L ? -1 : unpackAge(existing);
        boolean sameKey = existing != 0L && ((((long) LONG_ARRAY.getOpaque(keys, idx)) ^ existing) == key);

        boolean replace = existing == 0L
            || (sameKey && (depth >= existingDepth || bound == BOUND_EXACT))
            || (!sameKey && (existingAge != age || depth >= existingDepth));

        if (!replace) return;

        if (existing != 0L) overwrites++;
        stores++;

        int storedMove = move != 0 ? move : (sameKey ? unpackMove(existing) : 0);
        long packed = pack(storedMove, scoreToTT(score, ply), Math.max(0, Math.min(depth, 127)), bound, age);
        // Publish key before releasing data so acquire readers seeing new data see new key.
        LONG_ARRAY.setOpaque(keys, idx, key ^ packed);
        LONG_ARRAY.setRelease(data, idx, packed);
    }

    public static long pack(int move, int ttScore, int depth, int bound, int age) {
        return (move & 0x7FF_FFFFL)
            | ((long) (ttScore + SCORE_BIAS) << 27)
            | ((long) (depth & 0x7F) << 46)
            | ((long) (bound & 0x3) << 53)
            | ((long) (age & 0xFF) << 55);
    }

    public static int unpackMove(long d) { return (int) (d & 0x7FF_FFFFL); }
    public static int unpackRawScore(long d) { return (int) ((d >>> 27) & 0x7FFFFL) - SCORE_BIAS; }
    public static int unpackDepth(long d) { return (int) ((d >>> 46) & 0x7FL); }
    public static int unpackBound(long d) { return (int) ((d >>> 53) & 0x3L); }
    public static int unpackAge(long d) { return (int) ((d >>> 55) & 0xFFL); }

    public static int scoreToTT(int score, int ply) {
        if (score >= MATE_THRESHOLD) return score + ply;
        if (score <= -MATE_THRESHOLD) return score - ply;
        return score;
    }

    public static int scoreFromTT(int ttScore, int ply) {
        if (ttScore >= MATE_THRESHOLD) return ttScore - ply;
        if (ttScore <= -MATE_THRESHOLD) return ttScore + ply;
        return ttScore;
    }
}
