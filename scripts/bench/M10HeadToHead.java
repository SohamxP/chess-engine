import com.chessengine.ai.ChessAI;
import com.chessengine.ai.SearchResult;
import com.chessengine.benchmark.Perft;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import com.sun.management.ThreadMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Legacy c8ee578 corpus runner for exact apples-to-apples M10 comparison.
 * Emits BOTH per-case median AND total sum across all 32 positions at each depth.
 */
public final class M10HeadToHead {
    record Fixture(String id, int maxDepth, Game root) { }

    public static void main(String[] args) throws Exception {
        String label = args[0];
        Path corpus = Path.of(args[1]);
        Path out = Path.of(args[2]);
        Files.createDirectories(out.getParent());

        List<Fixture> fixtures = new ArrayList<>();
        List<String> lines = Files.readAllLines(corpus);
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t");
            Game root = f[3].equals("start") ? new Game() : new Game(f[3]);
            if (!f[4].equals("-")) {
                for (String uci : f[4].split(" ")) {
                    Move move = root.getAllLegalMoves().stream()
                        .filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
                    root.playMove(move);
                }
            }
            fixtures.add(new Fixture(f[0], Integer.parseInt(f[2]), root));
        }

        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (bean.isThreadAllocatedMemorySupported() && !bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();

        ChessAI ai = new ChessAI();
        // Preheat
        for (int i = 0; i < 3; i++) {
            for (Fixture f : fixtures) ai.search(f.root(), 2);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("label,depth,cases,median_case_ms,p95_case_ms,total_sum_ms,total_nodes,total_bytes,bytes_per_node,nps,gc_count,gc_ms\n");
        for (int d = 2; d <= 4; d++) {
            List<Double> caseMs = new ArrayList<>();
            long totalNodes = 0, totalBytes = 0, totalNs = 0;
            long gc0 = gcCount(), gcm0 = gcMs();
            for (Fixture f : fixtures) {
                if (d > f.maxDepth()) continue;
                // 2 warmup + 3 measured (take median)
                for (int w = 0; w < 2; w++) ai.search(f.root(), d);
                long[] ns = new long[3];
                long[] bs = new long[3];
                SearchResult r = null;
                for (int k = 0; k < 3; k++) {
                    long b0 = bean.getThreadAllocatedBytes(tid);
                    long t0 = System.nanoTime();
                    r = ai.search(f.root(), d);
                    ns[k] = System.nanoTime() - t0;
                    bs[k] = bean.getThreadAllocatedBytes(tid) - b0;
                }
                Arrays.sort(ns);
                Arrays.sort(bs);
                caseMs.add(ns[1] / 1e6);
                totalNs += ns[1];
                totalBytes += bs[1];
                totalNodes += r.nodesVisited();
            }
            double[] arr = caseMs.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            double med = arr[arr.length / 2];
            double p95 = arr[Math.max(0, (int) Math.ceil(0.95 * arr.length) - 1)];
            double sumMs = totalNs / 1e6;
            sb.append(String.format(Locale.ROOT,
                "%s,%d,%d,%.3f,%.3f,%.3f,%d,%d,%.2f,%.0f,%d,%d%n",
                label, d, arr.length, med, p95, sumMs, totalNodes, totalBytes,
                (double) totalBytes / totalNodes, totalNodes * 1e9 / totalNs,
                gcCount() - gc0, gcMs() - gcm0));
        }
        Files.writeString(out, sb.toString());
        System.out.print(sb);
    }

    private static long gcCount() {
        long s = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = gc.getCollectionCount();
            if (c >= 0) s += c;
        }
        return s;
    }

    private static long gcMs() {
        long s = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = gc.getCollectionTime();
            if (t >= 0) s += t;
        }
        return s;
    }
}
