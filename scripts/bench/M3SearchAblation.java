import com.chessengine.benchmark.Perft;
import com.chessengine.board.Move;
import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearch;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TranspositionTable;
import com.chessengine.game.Game;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Controlled M3 ablation benchmark over the frozen 32-position corpus.
 * Measures nodes, Q-nodes, TT hit/cutoff rates, EBF, time-to-depth, and
 * best-move agreement vs. CONSERVATIVE.
 */
public final class M3SearchAblation {
    record Fixture(String id, String group, int maxDepth, BitboardPosition pos) { }
    record TacticalCase(String id, String fen, String expectedUci) { }

    private static final List<TacticalCase> TACTICAL = List.of(
        new TacticalCase("back-rank-mate", "6k1/5ppp/8/8/8/8/5PPP/4R1K1 w - - 0 24", "e1e8"),
        new TacticalCase("smothered-m2", "6rk/6pp/7N/8/8/8/8/6K1 w - - 0 1", "h6f7"),
        new TacticalCase("hang-queen", "3q2k1/3r4/8/8/8/8/8/3QK3 w - - 0 1", "d1g4"),
        new TacticalCase("promo-win", "1r2k3/P7/8/8/8/8/8/4K3 w - - 0 42", "a7b8q"),
        new TacticalCase("win-rook-fork", "4k3/8/8/3r4/4N3/8/8/4K3 w - - 0 1", "e4f6"),
        new TacticalCase("scholars-threat", "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4", "h5f7"),
        new TacticalCase("capture-free-n", "4k3/8/8/3n4/4P3/8/8/4K3 w - - 0 1", "e4d5"),
        new TacticalCase("mate-in-2-krr", "6k1/8/8/8/8/8/R7/1R4K1 w - - 0 1", "b1b8")
    );

    public static void main(String[] args) throws Exception {
        Path corpus = Path.of(args[0]);
        Path out = Path.of(args[1]);
        Files.createDirectories(out.getParent());

        List<Fixture> fixtures = loadCorpus(corpus);
        Map<String, SearchConfig> configs = new LinkedHashMap<>();
        configs.put("plain_ab", SearchConfig.PLAIN_AB);
        configs.put("tt", SearchConfig.PLAIN_AB.withTT(true));
        configs.put("conservative_tt_k", SearchConfig.CONSERVATIVE);
        configs.put("plus_pvs", SearchConfig.CONSERVATIVE.withPVS(true));
        configs.put("plus_asp", SearchConfig.CONSERVATIVE.withPVS(true).withAspiration(true));
        configs.put("plus_hist", SearchConfig.CONSERVATIVE.withPVS(true).withAspiration(true).withHistory(true));
        configs.put("plus_see", SearchConfig.CONSERVATIVE.withPVS(true).withAspiration(true).withHistory(true).withSEE(true));
        configs.put("plus_lmr", SearchConfig.CONSERVATIVE.withPVS(true).withAspiration(true).withHistory(true).withSEE(true).withLMR(true));
        configs.put("plus_nmp", SearchConfig.CONSERVATIVE.withPVS(true).withAspiration(true).withHistory(true).withSEE(true).withLMR(true).withNMP(true));
        configs.put("plus_chk_ext", SearchConfig.CONSERVATIVE.withPVS(true).withAspiration(true).withHistory(true).withSEE(true).withLMR(true).withNMP(true).withCheckExtension(true));
        configs.put("eager_see_qsee", SearchConfig.FULL.withSEE(true));
        configs.put("full_lazy_qsee", SearchConfig.FULL);

        // Record CONSERVATIVE best moves & scores for agreement check
        Map<String, String> consMoves = new LinkedHashMap<>();
        Map<String, Integer> consScores = new LinkedHashMap<>();

        StringBuilder sb = new StringBuilder();
        sb.append("config,depth,cases,total_ms,total_nodes,total_qnodes,q_share,tt_hits,tt_cutoffs,tt_lookups,ebf_ratio,move_agree,exact_score_agree,nps\n");

        // Warmup JIT
        BitboardSearch warm = new BitboardSearch(SearchConfig.FULL, new TranspositionTable(4));
        for (Fixture f : fixtures) warm.search(f.pos().copy(), SearchLimits.fixedDepth(3));

        for (var entry : configs.entrySet()) {
            String name = entry.getKey();
            SearchConfig cfg = entry.getValue();
            TranspositionTable tt = cfg.useTT() ? new TranspositionTable(16) : null;
            BitboardSearch engine = new BitboardSearch(cfg, tt);

            long prevNodes = -1;
            for (int depth = 2; depth <= 5; depth++) {
                long totalNs = 0, totalNodes = 0, totalQ = 0, totalHits = 0, totalTtCuts = 0, totalLookups = 0;
                int cases = 0, moveAgree = 0, scoreAgree = 0;
                for (Fixture f : fixtures) {
                    if (depth > f.maxDepth()) continue;
                    // Skip plain_ab d5? No, d5 subset is only 6 tiny positions!
                    if (tt != null) { tt.clear(); }
                    BitboardSearchResult r = engine.search(f.pos().copy(), SearchLimits.fixedDepth(depth));
                    totalNs += r.elapsedNanos();
                    totalNodes += r.nodes();
                    totalQ += r.qNodes();
                    totalHits += r.ttHits();
                    totalTtCuts += r.ttCutoffs();
                    if (tt != null) totalLookups += tt.getLookups();
                    cases++;

                    String key = f.id() + "@" + depth;
                    if (name.equals("conservative_tt_k")) {
                        consMoves.put(key, r.bestMoveUci());
                        consScores.put(key, r.scoreCp());
                    }
                    if (consMoves.containsKey(key)) {
                        if (consMoves.get(key).equals(r.bestMoveUci())) moveAgree++;
                        if (consScores.get(key) == r.scoreCp()) scoreAgree++;
                    }
                }
                double ms = totalNs / 1e6;
                double qShare = totalNodes > 0 ? (double) totalQ / totalNodes : 0;
                double ebf = (prevNodes > 0 && depth <= 4) ? (double) totalNodes / prevNodes : 0;
                double nps = totalNs > 0 ? totalNodes * 1e9 / totalNs : 0;
                if (depth == 4) prevNodes = totalNodes; else prevNodes = totalNodes;
                sb.append(String.format(Locale.ROOT,
                    "%s,%d,%d,%.3f,%d,%d,%.4f,%d,%d,%d,%.2f,%d,%d,%.0f%n",
                    name, depth, cases, ms, totalNodes, totalQ, qShare,
                    totalHits, totalTtCuts, totalLookups, ebf,
                    moveAgree, scoreAgree, nps));
            }
        }

        // Fixed-time (30 ms/pos) depth & tactical check: CONSERVATIVE vs FULL
        sb.append("\n# fixed_time_30ms_tactical: config,id,expected,found,solved,depth,selDepth,nodes,score_cp\n");
        for (String name : new String[]{"conservative_tt_k", "full_lazy_qsee"}) {
            SearchConfig cfg = configs.get(name);
            BitboardSearch eng = new BitboardSearch(cfg, new TranspositionTable(16));
            int solved = 0;
            double avgDepth = 0;
            for (TacticalCase tc : TACTICAL) {
                BitboardPosition p = BitboardPosition.fromFen(tc.fen());
                BitboardSearchResult r = eng.search(p, SearchLimits.timed(30));
                boolean ok = r.bestMoveUci().equals(tc.expectedUci());
                if (ok) solved++;
                avgDepth += r.depth();
                sb.append(String.format(Locale.ROOT, "# %s,%s,%s,%s,%b,%d,%d,%d,%d%n",
                    name, tc.id(), tc.expectedUci(), r.bestMoveUci(), ok,
                    r.depth(), r.selDepth(), r.nodes(), r.scoreCp()));
            }
            sb.append(String.format(Locale.ROOT, "# SUMMARY_%s solved=%d/%d avg_depth=%.2f%n",
                name, solved, TACTICAL.size(), avgDepth / TACTICAL.size()));
        }

        Files.writeString(out, sb.toString());
        System.out.print(sb);
    }

    private static List<Fixture> loadCorpus(Path path) throws Exception {
        List<Fixture> list = new ArrayList<>();
        List<String> lines = Files.readAllLines(path);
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
            list.add(new Fixture(f[0], f[1], Integer.parseInt(f[2]), BitboardPosition.fromBoard(root.getBoard())));
        }
        return list;
    }
}
