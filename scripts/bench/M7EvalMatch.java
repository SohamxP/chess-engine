import com.chessengine.engine.BitboardEvaluator;
import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.TaperedEvaluator;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * M7 Evaluation benchmark:
 * 1) Microbenchmark evaluate() ns/op & bytes/op (BASELINE vs TAPERED)
 * 2) Paired-opening head-to-head matches (fixed-time 15ms & fixed-node 20k)
 */
public final class M7EvalMatch {
    public static void main(String[] args) throws Exception {
        Path outDir = Path.of(args[0]);
        Files.createDirectories(outDir);

        // Microbenchmark eval speed
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (bean.isThreadAllocatedMemorySupported() && !bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();
        BitboardPosition kiwipete = BitboardPosition.fromFen(
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
        int iters = 100_000;
        long sink = 0;
        for (int i = 0; i < 20_000; i++) {
            sink += BitboardEvaluator.BASELINE.evaluate(kiwipete);
            sink += TaperedEvaluator.INSTANCE.evaluate(kiwipete);
        }
        long b0 = bean.getThreadAllocatedBytes(tid);
        long t0 = System.nanoTime();
        for (int i = 0; i < iters; i++) sink += BitboardEvaluator.BASELINE.evaluate(kiwipete);
        double baseNs = (System.nanoTime() - t0) / (double) iters;
        long baseBytes = bean.getThreadAllocatedBytes(tid) - b0;

        b0 = bean.getThreadAllocatedBytes(tid);
        t0 = System.nanoTime();
        for (int i = 0; i < iters; i++) sink += TaperedEvaluator.INSTANCE.evaluate(kiwipete);
        double tapNs = (System.nanoTime() - t0) / (double) iters;
        long tapBytes = bean.getThreadAllocatedBytes(tid) - b0;
        if (sink == 123456789) System.out.println("never");

        System.out.printf(Locale.ROOT, "eval_micro: BASELINE=%.1f ns (%.1f B/op), TAPERED=%.1f ns (%.1f B/op)%n",
            baseNs, (double) baseBytes / iters, tapNs, (double) tapBytes / iters);

        var tapered = new TournamentHarness.PlayerSpec("TAPERED", SearchConfig.FULL, TaperedEvaluator.INSTANCE, 8);
        var baseline = new TournamentHarness.PlayerSpec("BASELINE", SearchConfig.FULL, BitboardEvaluator.BASELINE, 8);

        List<TournamentHarness.MatchResult> results = List.of(
            TournamentHarness.playMatch("TAPERED_vs_BASELINE_time15ms", tapered, baseline, "time", 15,
                TournamentHarness.OPENINGS, outDir.resolve("tapered_vs_baseline_15ms.pgn")),
            TournamentHarness.playMatch("TAPERED_vs_BASELINE_nodes20k", tapered, baseline, "nodes", 20_000,
                TournamentHarness.OPENINGS, outDir.resolve("tapered_vs_baseline_20k.pgn"))
        );

        StringBuilder json = new StringBuilder();
        json.append("{\n  \"note\": \"Relative Elo from local paired-opening matches (20 openings x 2 colors = 40 games/match). NOT FIDE/Chess.com ratings.\",\n");
        json.append(String.format(Locale.ROOT,
            "  \"eval_micro\": {\"baseline_ns\": %.1f, \"baseline_bytes\": %.1f, \"tapered_ns\": %.1f, \"tapered_bytes\": %.1f},\n",
            baseNs, (double) baseBytes / iters, tapNs, (double) tapBytes / iters));
        json.append("  \"matches\": [\n");
        for (int i = 0; i < results.size(); i++) {
            var r = results.get(i);
            json.append(String.format(Locale.ROOT,
                "    {\"match\":\"%s\",\"mode\":\"%s\",\"budget\":%d,\"games\":%d,\"W\":%d,\"D\":%d,\"L\":%d,\"illegal\":%d,\"crashes\":%d,\"score_pct\":%.1f,\"rel_elo\":%.1f,\"ci95\":%.1f,\"verdict\":\"%s\",\"nodes_a\":%d,\"nodes_b\":%d}%s%n",
                r.matchName(), r.mode(), r.budget(), r.games(), r.winsA(), r.draws(), r.lossesA(),
                r.illegalMoves(), r.crashes(), r.scoreA() * 100.0, r.eloDiff(), r.eloCi95(),
                r.verdict(), r.totalNodesA(), r.totalNodesB(), i + 1 < results.size() ? "," : ""));
            System.out.printf(Locale.ROOT, "%s: W/D/L=%d/%d/%d (%.1f%%) Elo=%.1f +/- %.1f [%s] illegal=%d crash=%d%n",
                r.matchName(), r.winsA(), r.draws(), r.lossesA(), r.scoreA() * 100.0,
                r.eloDiff(), r.eloCi95(), r.verdict(), r.illegalMoves(), r.crashes());
        }
        json.append("  ]\n}\n");
        Files.writeString(outDir.resolve("matches.json"), json.toString());
    }
}
