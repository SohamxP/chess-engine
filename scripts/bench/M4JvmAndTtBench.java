import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearch;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TranspositionTable;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * M4 JVM profiling, allocation, GC, and bounded TT memory-budget benchmark.
 */
public final class M4JvmAndTtBench {
    private static final List<String> POSITIONS = List.of(
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
        "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
        "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10",
        "r2q1rk1/pp3ppp/2p1bn2/3p4/3P4/2P1BN2/PP3PPP/R2Q1RK1 w - - 3 15",
        "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
        "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"
    );

    public static void main(String[] args) throws IOException {
        String mode = args[0];
        Path out = Path.of(args[1]);
        Files.createDirectories(out.getParent());

        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (bean.isThreadAllocatedMemorySupported() && !bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();

        switch (mode) {
            case "tt_sizes" -> runTtSizes(out, bean, tid);
            case "profile" -> runProfile(bean, tid);
            case "trial" -> runTrial(out, bean, tid);
            default -> throw new IllegalArgumentException("Unknown mode: " + mode);
        }
    }

    private static void runTtSizes(Path out, ThreadMXBean bean, long tid) throws IOException {
        int[] sizesMiB = { 1, 2, 4, 8, 16, 32, 64 };
        long nodeBudget = 150_000L; // bounded per position -> ~900K nodes per size

        StringBuilder sb = new StringBuilder();
        sb.append("tt_mib,entries,memory_bytes,used_entries,fill_pct,total_ms,total_nodes,nps,lookups,hits,hit_rate,cutoffs,collisions,overwrites,alloc_bytes\n");

        // Warmup
        BitboardSearch warm = new BitboardSearch(SearchConfig.FULL, new TranspositionTable(4));
        for (String fen : POSITIONS) warm.search(BitboardPosition.fromFen(fen), SearchLimits.fixedNodes(50_000L));

        for (int mib : sizesMiB) {
            TranspositionTable tt = new TranspositionTable(mib);
            BitboardSearch engine = new BitboardSearch(SearchConfig.FULL, tt);
            long b0 = bean.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            long nodes = 0;
            for (String fen : POSITIONS) {
                BitboardSearchResult r = engine.search(BitboardPosition.fromFen(fen), SearchLimits.fixedNodes(nodeBudget));
                nodes += r.nodes();
            }
            long dt = System.nanoTime() - t0;
            long alloc = bean.getThreadAllocatedBytes(tid) - b0;
            int used = tt.usedEntries();
            double fill = 100.0 * used / tt.entryCount();
            double hitRate = tt.getLookups() > 0 ? (double) tt.getHits() / tt.getLookups() : 0.0;
            sb.append(String.format(Locale.ROOT,
                "%d,%d,%d,%d,%.2f,%.3f,%d,%.0f,%d,%d,%.4f,%d,%d,%d,%d%n",
                mib, tt.entryCount(), tt.memoryBytes(), used, fill,
                dt / 1e6, nodes, nodes * 1e9 / dt,
                tt.getLookups(), tt.getHits(), hitRate,
                tt.getCutoffs(), tt.getCollisions(), tt.getOverwrites(), alloc));
        }
        Files.writeString(out, sb.toString());
        System.out.print(sb);
    }

    private static void runProfile(ThreadMXBean bean, long tid) {
        TranspositionTable tt = new TranspositionTable(16);
        BitboardSearch engine = new BitboardSearch(SearchConfig.FULL, tt);
        for (String fen : POSITIONS) engine.search(BitboardPosition.fromFen(fen), SearchLimits.fixedNodes(50_000L));

        long gcBefore = totalGcCount(), gcMsBefore = totalGcTimeMs();
        long b0 = bean.getThreadAllocatedBytes(tid);
        long t0 = System.nanoTime();
        long nodes = 0;
        for (int pass = 0; pass < 8; pass++) {
            for (String fen : POSITIONS) {
                nodes += engine.search(BitboardPosition.fromFen(fen), SearchLimits.fixedNodes(150_000L)).nodes();
            }
        }
        long dt = System.nanoTime() - t0;
        long alloc = bean.getThreadAllocatedBytes(tid) - b0;
        System.out.printf(Locale.ROOT,
            "Profiled %d nodes in %.1f ms (%.0f NPS), alloc=%d bytes (%.2f B/node), gc=%d/%d ms%n",
            nodes, dt / 1e6, nodes * 1e9 / dt, alloc, (double) alloc / nodes,
            totalGcCount() - gcBefore, totalGcTimeMs() - gcMsBefore);
    }

    private static void runTrial(Path out, ThreadMXBean bean, long tid) throws IOException {
        TranspositionTable tt = new TranspositionTable(16);
        BitboardSearch engine = new BitboardSearch(SearchConfig.FULL, tt);
        // 5 warmups
        for (int i = 0; i < 5; i++) {
            for (String fen : POSITIONS) engine.search(BitboardPosition.fromFen(fen), SearchLimits.fixedDepth(6));
        }
        // 10 measured trials
        long[] trialNs = new long[10];
        long[] trialAlloc = new long[10];
        long nodes = 0;
        long gcBefore = totalGcCount(), gcMsBefore = totalGcTimeMs();
        for (int i = 0; i < 10; i++) {
            tt.clear();
            long b0 = bean.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            long n = 0;
            for (String fen : POSITIONS) {
                n += engine.search(BitboardPosition.fromFen(fen), SearchLimits.fixedDepth(6)).nodes();
            }
            trialNs[i] = System.nanoTime() - t0;
            trialAlloc[i] = bean.getThreadAllocatedBytes(tid) - b0;
            nodes = n;
        }
        Arrays.sort(trialNs);
        Arrays.sort(trialAlloc);
        double meanMs = Arrays.stream(trialNs).average().orElse(0) / 1e6;
        double sdMs = Math.sqrt(Arrays.stream(trialNs)
            .mapToDouble(x -> Math.pow(x / 1e6 - meanMs, 2)).average().orElse(0));
        String line = String.format(Locale.ROOT,
            "d6_6pos,%.3f,%.3f,%.3f,%.3f,%.3f,%d,%d,%.0f,%d,%d%n",
            trialNs[0] / 1e6, trialNs[4] / 1e6, trialNs[9] / 1e6,
            meanMs, sdMs, nodes, trialAlloc[4], nodes * 1e9 / trialNs[4],
            totalGcCount() - gcBefore, totalGcTimeMs() - gcMsBefore);
        Files.writeString(out, "workload,min_ms,p50_ms,max_ms,mean_ms,sd_ms,nodes,p50_alloc_bytes,p50_nps,gc_count,gc_ms\n" + line);
        System.out.print(line);
    }

    private static long totalGcCount() {
        long s = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = gc.getCollectionCount();
            if (c >= 0) s += c;
        }
        return s;
    }

    private static long totalGcTimeMs() {
        long s = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = gc.getCollectionTime();
            if (t >= 0) s += t;
        }
        return s;
    }
}
