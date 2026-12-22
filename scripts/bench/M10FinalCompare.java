import com.chessengine.benchmark.Perft;
import com.chessengine.board.Move;
import com.chessengine.engine.BitboardEvaluator;
import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearch;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TaperedEvaluator;
import com.chessengine.engine.TranspositionTable;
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
 * Final HEAD bitboard runner matching M10HeadToHead exactly AND running a
 * paired-opening unseen-suite 100 ms/move tournament with paired-cluster SE
 * and asymmetric logistic 95% confidence intervals.
 */
public final class M10FinalCompare {
    record Fixture(String id, int maxDepth, BitboardPosition pos) { }
    record Opening(String name, String[] moves) { }

    // 12 holdout openings NEVER used in M6 or M7
    private static final List<Opening> HOLDOUT_OPENINGS = List.of(
        new Opening("Alekhine", new String[]{"e2e4", "g8f6", "e4e5", "f6d5", "d2d4", "d7d6"}),
        new Opening("Benoni", new String[]{"d2d4", "g8f6", "c2c4", "c7c5", "d4d5", "e7e6"}),
        new Opening("Catalan", new String[]{"d2d4", "d7d5", "c2c4", "e7e6", "g2g3", "g8f6"}),
        new Opening("Four Knights", new String[]{"e2e4", "e7e5", "g1f3", "b8c6", "b1c3", "g8f6"}),
        new Opening("Vienna", new String[]{"e2e4", "e7e5", "b1c3", "g8f6", "f2f4", "d7d5"}),
        new Opening("Kings Gambit", new String[]{"e2e4", "e7e5", "f2f4", "e5f4", "g1f3"}),
        new Opening("Trompowsky", new String[]{"d2d4", "g8f6", "c1g5", "d7d5", "e2e3"}),
        new Opening("Nimzowitsch-Larsen", new String[]{"b2b3", "e7e5", "c1b2", "b8c6", "e2e3"}),
        new Opening("Bird", new String[]{"f2f4", "d7d5", "g1f3", "g8f6", "e2e3"}),
        new Opening("Modern", new String[]{"e2e4", "g7g6", "d2d4", "f8g7", "b1c3", "d7d6"}),
        new Opening("Budapest", new String[]{"d2d4", "g8f6", "c2c4", "e7e5", "d4e5", "f6g4"}),
        new Opening("Albin Countergambit", new String[]{"d2d4", "d7d5", "c2c4", "e7e5", "d4e5", "d5d4"})
    );

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        if (mode.equals("corpus")) {
            runCorpus(args[1], Path.of(args[2]), Path.of(args[3]), args[4].equals("tapered"));
        } else if (mode.equals("tournament")) {
            runHoldoutTournament(Path.of(args[1]));
        }
    }

    private static void runCorpus(String label, Path corpus, Path out, boolean tapered) throws Exception {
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
            fixtures.add(new Fixture(f[0], Integer.parseInt(f[2]), BitboardPosition.fromBoard(root.getBoard())));
        }

        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (bean.isThreadAllocatedMemorySupported() && !bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();

        TranspositionTable tt = new TranspositionTable(8);
        BitboardEvaluator eval = tapered ? TaperedEvaluator.INSTANCE : BitboardEvaluator.BASELINE;
        BitboardSearch ai = new BitboardSearch(SearchConfig.FULL, eval, tt);
        for (int i = 0; i < 3; i++) {
            for (Fixture f : fixtures) { tt.clear(); ai.search(f.pos().copy(), SearchLimits.fixedDepth(2)); }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("label,depth,cases,median_case_ms,p95_case_ms,total_sum_ms,total_nodes,total_bytes,bytes_per_node,nps,gc_count,gc_ms\n");
        for (int d = 2; d <= 4; d++) {
            List<Double> caseMs = new ArrayList<>();
            long totalNodes = 0, totalBytes = 0, totalNs = 0;
            long gc0 = gcCount(), gcm0 = gcMs();
            for (Fixture f : fixtures) {
                if (d > f.maxDepth()) continue;
                for (int w = 0; w < 2; w++) { tt.clear(); ai.search(f.pos().copy(), SearchLimits.fixedDepth(d)); }
                long[] ns = new long[3];
                long[] bs = new long[3];
                BitboardSearchResult r = null;
                for (int k = 0; k < 3; k++) {
                    tt.clear();
                    BitboardPosition p = f.pos().copy();
                    long b0 = bean.getThreadAllocatedBytes(tid);
                    long t0 = System.nanoTime();
                    r = ai.search(p, SearchLimits.fixedDepth(d));
                    ns[k] = System.nanoTime() - t0;
                    bs[k] = bean.getThreadAllocatedBytes(tid) - b0;
                }
                Arrays.sort(ns);
                Arrays.sort(bs);
                caseMs.add(ns[1] / 1e6);
                totalNs += ns[1];
                totalBytes += bs[1];
                totalNodes += r.nodes();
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

    private static void runHoldoutTournament(Path out) throws Exception {
        Files.createDirectories(out.getParent());
        long movetimeMs = 100;
        TranspositionTable ttA = new TranspositionTable(8);
        TranspositionTable ttB = new TranspositionTable(8);
        BitboardSearch engA = new BitboardSearch(SearchConfig.FULL, TaperedEvaluator.INSTANCE, ttA);
        BitboardSearch engB = new BitboardSearch(SearchConfig.CONSERVATIVE, BitboardEvaluator.BASELINE, ttB);

        // Warmup JVM
        for (int i = 0; i < 4; i++) {
            engA.search(BitboardPosition.startPosition(), SearchLimits.fixedDepth(5));
            engB.search(BitboardPosition.startPosition(), SearchLimits.fixedDepth(5));
        }

        int nPairs = HOLDOUT_OPENINGS.size();
        double[] pairScores = new double[nPairs];
        int winsA = 0, draws = 0, lossesA = 0, illegal = 0, crashes = 0;
        int[] buf = new int[BitboardPosition.MAX_MOVES];

        for (int pIdx = 0; pIdx < nPairs; pIdx++) {
            Opening op = HOLDOUT_OPENINGS.get(pIdx);
            double pairPts = 0.0;
            for (int swap = 0; swap < 2; swap++) {
                boolean aWhite = (swap == 0);
                BitboardPosition pos = BitboardPosition.startPosition();
                ttA.clear();
                ttB.clear();
                for (String uci : op.moves()) pos.makeMove(pos.findLegalMove(uci));

                String result = "1/2-1/2";
                for (int ply = 0; ply < 160; ply++) {
                    if (pos.generateLegal(buf, 0) == 0) {
                        result = pos.isInCheck() ? (pos.whiteToMove ? "0-1" : "1-0") : "1/2-1/2";
                        break;
                    }
                    if (pos.isInsufficientMaterial() || pos.halfmoveClock >= 100 || pos.repetitionCount() >= 3) {
                        result = "1/2-1/2";
                        break;
                    }
                    boolean aTurn = (pos.whiteToMove == aWhite);
                    try {
                        BitboardSearchResult r = (aTurn ? engA : engB).search(pos.copy(), SearchLimits.timed(movetimeMs));
                        int mv = pos.findLegalMove(r.bestMoveUci());
                        if (mv == 0 || !pos.makeMove(mv)) {
                            illegal++;
                            result = pos.whiteToMove ? "0-1" : "1-0";
                            break;
                        }
                    } catch (Throwable t) {
                        crashes++;
                        result = pos.whiteToMove ? "0-1" : "1-0";
                        break;
                    }
                }
                double gamePts = result.equals("1/2-1/2") ? 0.5
                    : ((result.equals("1-0") && aWhite) || (result.equals("0-1") && !aWhite)) ? 1.0 : 0.0;
                if (gamePts == 1.0) winsA++;
                else if (gamePts == 0.5) draws++;
                else lossesA++;
                pairPts += gamePts;
            }
            pairScores[pIdx] = pairPts / 2.0; // score per opening pair in [0, 1]
        }

        double mean = Arrays.stream(pairScores).average().orElse(0.5);
        double var = 0.0;
        for (double s : pairScores) var += (s - mean) * (s - mean);
        var /= Math.max(1, nPairs - 1);
        double pairedSe = Math.sqrt(var / nPairs);
        double lo = Math.max(0.005, mean - 1.96 * pairedSe);
        double hi = Math.min(0.995, mean + 1.96 * pairedSe);
        double clamped = Math.max(0.005, Math.min(0.995, mean));
        double elo = toElo(clamped);
        double eloLo = toElo(lo);
        double eloHi = toElo(hi);
        String verdict = eloLo > 0 ? "A_STRONGER_SIG_PAIRED" : eloHi < 0 ? "B_STRONGER_SIG_PAIRED" : "INCONCLUSIVE";

        String json = String.format(Locale.ROOT,
            "{\n  \"match\": \"FULL_TAPERED_vs_CONSERVATIVE_BASELINE_holdout_100ms\",\n"
            + "  \"openings\": %d, \"games\": %d, \"movetime_ms\": %d,\n"
            + "  \"W\": %d, \"D\": %d, \"L\": %d, \"illegal\": %d, \"crashes\": %d,\n"
            + "  \"score_pct\": %.1f, \"paired_se\": %.4f,\n"
            + "  \"rel_elo\": %.1f, \"elo_ci95_low\": %.1f, \"elo_ci95_high\": %.1f,\n"
            + "  \"verdict\": \"%s\",\n"
            + "  \"note\": \"12 holdout openings x 2 colors at 100 ms/move; paired-opening cluster SE with asymmetric logistic 95%% CI. NOT FIDE/Chess.com Elo.\"\n}\n",
            nPairs, nPairs * 2, movetimeMs, winsA, draws, lossesA, illegal, crashes,
            mean * 100.0, pairedSe, elo, eloLo, eloHi, verdict);
        Files.writeString(out, json);
        System.out.print(json);
    }

    private static double toElo(double p) {
        return -400.0 * Math.log10(1.0 / p - 1.0);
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
