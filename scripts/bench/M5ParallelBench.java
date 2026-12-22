import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.ParallelSearch;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TranspositionTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Benchmarks Lazy SMP scaling across 1, 2, 4, and 8 threads (Apple M4: 4P+6E). */
public final class M5ParallelBench {
    private static final List<String> POSITIONS = List.of(
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
        "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
        "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10",
        "r2q1rk1/pp3ppp/2p1bn2/3p4/3P4/2P1BN2/PP3PPP/R2Q1RK1 w - - 3 15"
    );

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.createDirectories(out.getParent());
        int[] threadCounts = { 1, 2, 4, 8 };
        int targetDepth = 8;

        // Warmup
        try (ParallelSearch warm = new ParallelSearch(2, SearchConfig.FULL, new TranspositionTable(16))) {
            for (String fen : POSITIONS) {
                warm.search(BitboardPosition.fromFen(fen), SearchLimits.fixedDepth(6));
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("threads,depth,total_ms,speedup_ttd,total_nodes,agg_nps,nps_efficiency,pos_best_moves,cancel_latency_ms\n");

        double baseMs = 0;
        double baseNps = 0;
        for (int t : threadCounts) {
            TranspositionTable tt = new TranspositionTable(16);
            try (ParallelSearch ps = new ParallelSearch(t, SearchConfig.FULL, tt)) {
                // Median of 3 runs
                double[] msRuns = new double[3];
                double[] npsRuns = new double[3];
                long lastNodes = 0;
                String moves = "";
                for (int r = 0; r < 3; r++) {
                    tt.clear();
                    long totalNs = 0;
                    long totalNodes = 0;
                    StringBuilder mv = new StringBuilder();
                    for (String fen : POSITIONS) {
                        BitboardPosition pos = BitboardPosition.fromFen(fen);
                        BitboardSearchResult res = ps.search(pos, SearchLimits.fixedDepth(targetDepth));
                        if (pos.findLegalMove(res.bestMoveUci()) == 0) {
                            throw new AssertionError("Illegal move at t=" + t);
                        }
                        totalNs += res.elapsedNanos();
                        totalNodes += res.nodes();
                        if (mv.length() > 0) mv.append(';');
                        mv.append(res.bestMoveUci());
                    }
                    msRuns[r] = totalNs / 1e6;
                    npsRuns[r] = totalNodes * 1e9 / totalNs;
                    lastNodes = totalNodes;
                    moves = mv.toString();
                }
                java.util.Arrays.sort(msRuns);
                java.util.Arrays.sort(npsRuns);
                double medMs = msRuns[1];
                double medNps = npsRuns[1];
                if (t == 1) { baseMs = medMs; baseNps = medNps; }

                // Measure cancellation latency on kiwipete
                AtomicBoolean stop = new AtomicBoolean(false);
                long[] cancelNs = new long[1];
                Thread stopper = new Thread(() -> {
                    try { Thread.sleep(20); } catch (InterruptedException ignored) { }
                    cancelNs[0] = System.nanoTime();
                    stop.set(true);
                });
                stopper.start();
                ps.search(BitboardPosition.fromFen(POSITIONS.get(1)), SearchLimits.timed(5_000, stop));
                long cancelEnd = System.nanoTime();
                stopper.join();
                double cancelMs = cancelNs[0] > 0 ? (cancelEnd - cancelNs[0]) / 1e6 : 0.0;

                sb.append(String.format(Locale.ROOT,
                    "%d,%d,%.3f,%.3f,%d,%.0f,%.3f,%s,%.3f%n",
                    t, targetDepth, medMs, baseMs / medMs, lastNodes, medNps,
                    medNps / (baseNps * t), moves, cancelMs));
            }
        }
        Files.writeString(out, sb.toString());
        System.out.print(sb);
    }
}
