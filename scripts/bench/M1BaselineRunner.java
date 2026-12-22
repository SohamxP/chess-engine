import com.chessengine.ai.ChessAI;
import com.chessengine.ai.PositionEvaluator;
import com.chessengine.ai.SearchResult;
import com.chessengine.benchmark.Perft;
import com.chessengine.board.Board;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import com.chessengine.game.Game.SearchNode;
import com.chessengine.game.GameStatus;
import com.chessengine.rules.AttackDetector;
import com.chessengine.rules.LegalMoveGenerator;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Milestone 1 reproducible baseline runner.
 * Kept outside src/main so Milestone 1 makes zero production-code changes.
 */
public final class M1BaselineRunner {
    record Fixture(String id, String group, int maxDepth, Game root, String fen) { }
    record PerftCase(String id, String fen, int depth, long expected) { }

    private static final List<PerftCase> PERFT_CASES = List.of(
        new PerftCase("start", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 1, 20L),
        new PerftCase("start", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 2, 400L),
        new PerftCase("start", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 3, 8_902L),
        new PerftCase("start", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 4, 197_281L),
        new PerftCase("kiwipete", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 1, 48L),
        new PerftCase("kiwipete", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 2, 2_039L),
        new PerftCase("kiwipete", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 3, 97_862L),
        new PerftCase("kiwipete", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 4, 4_085_603L),
        new PerftCase("rook-pawn", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 1, 14L),
        new PerftCase("rook-pawn", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 2, 191L),
        new PerftCase("rook-pawn", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 3, 2_812L),
        new PerftCase("rook-pawn", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 4, 43_238L),
        new PerftCase("pos4", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 1, 6L),
        new PerftCase("pos4", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 2, 264L),
        new PerftCase("pos4", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 3, 9_467L),
        new PerftCase("pos5", "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 1, 44L),
        new PerftCase("pos5", "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 2, 1_486L),
        new PerftCase("pos5", "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 3, 62_379L),
        new PerftCase("pos6", "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", 1, 46L),
        new PerftCase("pos6", "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", 2, 2_079L),
        new PerftCase("pos6", "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", 3, 89_890L)
    );

    private static final Set<String> MICRO_IDS = Set.of(
        "start", "italian", "french",
        "kiwipete", "central-tension", "poisoned-rook",
        "closed-center", "minor-pieces",
        "pawns", "rook-pawn", "outside-passer", "castle-ep"
    );

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException(
                "Usage: M1BaselineRunner <perft|micro|search|profile> <corpus.tsv> [outDir] [warmups] [runs]");
        }
        String mode = args[0];
        Path corpusPath = Path.of(args[1]);
        Path outDir = args.length >= 3 ? Path.of(args[2]) : Path.of(".");
        int warmups = args.length >= 4 ? Integer.parseInt(args[3]) : 3;
        int runs = args.length >= 5 ? Integer.parseInt(args[4]) : 7;

        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (bean.isThreadAllocatedMemorySupported() && !bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();

        Files.createDirectories(outDir);
        List<Fixture> fixtures = loadCorpus(corpusPath);

        switch (mode) {
            case "perft" -> runPerft(outDir.resolve("perft.csv"), bean, tid);
            case "micro" -> runMicro(fixtures, outDir.resolve("microbench.csv"), bean, tid);
            case "search" -> runSearch(fixtures, outDir.resolve("search_corpus.csv"), warmups, runs, bean, tid);
            case "profile" -> runProfileWorkload(fixtures);
            default -> throw new IllegalArgumentException("Unknown mode: " + mode);
        }
    }

    private static List<Fixture> loadCorpus(Path path) throws IOException {
        List<Fixture> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> lines = Files.readAllLines(path);
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t");
            Game root = f[3].equals("start") ? new Game() : new Game(f[3]);
            if (!f[4].equals("-")) {
                for (String uci : f[4].split(" ")) {
                    Move move = root.getAllLegalMoves().stream()
                        .filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
                    if (!root.playMove(move)) throw new AssertionError("Illegal replay: " + line);
                }
            }
            if (!seen.add(f[0]) || root.isGameOver()) throw new AssertionError("Invalid fixture: " + line);
            list.add(new Fixture(f[0], f[1], Integer.parseInt(f[2]), root, root.toFen()));
        }
        return list;
    }

    private static long perftSearchNode(SearchNode node, int depth) {
        if (depth == 0) return 1L;
        List<Move> moves = node.legalMoves();
        if (depth == 1) return moves.size();
        if (node.status() != GameStatus.IN_PROGRESS) return 0L;
        long total = 0L;
        for (Move move : moves) {
            total += perftSearchNode(node.child(move), depth - 1);
        }
        return total;
    }

    private static void runPerft(Path out, ThreadMXBean bean, long tid) throws IOException {
        // Warmup JIT
        Game warm = new Game("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
        for (int i = 0; i < 3; i++) {
            Perft.count(warm, 3);
            perftSearchNode(warm.searchRoot(), 3);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("id,depth,mode,expected,actual,match,duration_ms,nps,allocated_bytes\n");
        for (PerftCase tc : PERFT_CASES) {
            Game game = new Game(tc.fen());
            String before = game.getSearchKey();

            // Public Perft.count (Game.copy + makeMove)
            // Skip kiwipete d4 in public Perft only if >10s? No, measure with SearchNode for d4 and public for <=3 + start/rook-pawn d4
            boolean runPublic = !(tc.id().equals("kiwipete") && tc.depth() == 4);
            if (runPublic) {
                long b0 = bean.getThreadAllocatedBytes(tid);
                long t0 = System.nanoTime();
                long actual = Perft.count(game, tc.depth());
                long dt = System.nanoTime() - t0;
                long bytes = bean.getThreadAllocatedBytes(tid) - b0;
                if (actual != tc.expected()) {
                    throw new AssertionError("Perft mismatch " + tc.id() + " d" + tc.depth() + ": " + actual + " != " + tc.expected());
                }
                double ms = dt / 1_000_000.0;
                double nps = dt > 0 ? actual * 1_000_000_000.0 / dt : 0;
                sb.append(String.format(Locale.ROOT, "%s,%d,public_perft,%d,%d,%b,%.3f,%.0f,%d%n",
                    tc.id(), tc.depth(), tc.expected(), actual, actual == tc.expected(), ms, nps, bytes));
            }

            // SearchNode traversal perft (skips redundant revalidation)
            SearchNode root = game.searchRoot();
            long b0 = bean.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            long actualSn = perftSearchNode(root, tc.depth());
            long dt = System.nanoTime() - t0;
            long bytes = bean.getThreadAllocatedBytes(tid) - b0;
            if (actualSn != tc.expected()) {
                throw new AssertionError("SearchNode Perft mismatch " + tc.id() + " d" + tc.depth() + ": " + actualSn + " != " + tc.expected());
            }
            if (!before.equals(game.getSearchKey())) {
                throw new AssertionError("Root mutated during perft: " + tc.id());
            }
            double ms = dt / 1_000_000.0;
            double nps = dt > 0 ? actualSn * 1_000_000_000.0 / dt : 0;
            sb.append(String.format(Locale.ROOT, "%s,%d,search_node,%d,%d,%b,%.3f,%.0f,%d%n",
                tc.id(), tc.depth(), tc.expected(), actualSn, actualSn == tc.expected(), ms, nps, bytes));
        }
        Files.writeString(out, sb.toString());
        System.out.println("Wrote " + out);
    }

    private static void runMicro(List<Fixture> fixtures, Path out, ThreadMXBean bean, long tid) throws IOException {
        LegalMoveGenerator lmg = new LegalMoveGenerator();
        PositionEvaluator eval = new PositionEvaluator();
        AttackDetector ad = new AttackDetector();
        int warmupIters = 2_000;
        int iters = 10_000;

        StringBuilder sb = new StringBuilder();
        sb.append("id,group,operation,legal_moves,iters,ns_per_op,bytes_per_op,checksum\n");
        for (Fixture f : fixtures) {
            if (!MICRO_IDS.contains(f.id())) continue;
            Board board = f.root().getBoard();
            Game game = f.root();
            boolean white = board.isWhiteToMove();
            int legalCount = lmg.generateAllLegalMoves(board).size();

            // 1. generateAllLegalMoves
            long sink = 0;
            for (int i = 0; i < warmupIters; i++) sink += lmg.generateAllLegalMoves(board).size();
            long b0 = bean.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += lmg.generateAllLegalMoves(board).size();
            long dt = System.nanoTime() - t0;
            long bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "%s,%s,generateAllLegalMoves,%d,%d,%.1f,%.1f,%d%n",
                f.id(), f.group(), legalCount, iters, (double) dt / iters, (double) bytes / iters, sink));

            // 2. Board.copy
            sink = 0;
            for (int i = 0; i < warmupIters; i++) sink += lmgDummyBoard(board.copy());
            b0 = bean.getThreadAllocatedBytes(tid);
            t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += lmgDummyBoard(board.copy());
            dt = System.nanoTime() - t0;
            bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "%s,%s,boardCopy,%d,%d,%.1f,%.1f,%d%n",
                f.id(), f.group(), legalCount, iters, (double) dt / iters, (double) bytes / iters, sink));

            // 3. Game.getSearchKey
            sink = 0;
            for (int i = 0; i < warmupIters; i++) sink += game.getSearchKey().length();
            b0 = bean.getThreadAllocatedBytes(tid);
            t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += game.getSearchKey().length();
            dt = System.nanoTime() - t0;
            bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "%s,%s,getSearchKey,%d,%d,%.1f,%.1f,%d%n",
                f.id(), f.group(), legalCount, iters, (double) dt / iters, (double) bytes / iters, sink));

            // 4. PositionEvaluator.evaluate
            sink = 0;
            for (int i = 0; i < warmupIters; i++) sink += eval.evaluate(board);
            b0 = bean.getThreadAllocatedBytes(tid);
            t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += eval.evaluate(board);
            dt = System.nanoTime() - t0;
            bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "%s,%s,evaluate,%d,%d,%.1f,%.1f,%d%n",
                f.id(), f.group(), legalCount, iters, (double) dt / iters, (double) bytes / iters, sink));

            // 5. AttackDetector.isKingInCheck
            sink = 0;
            for (int i = 0; i < warmupIters; i++) sink += ad.isKingInCheck(board, white) ? 1 : 0;
            b0 = bean.getThreadAllocatedBytes(tid);
            t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += ad.isKingInCheck(board, white) ? 1 : 0;
            dt = System.nanoTime() - t0;
            bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "%s,%s,isKingInCheck,%d,%d,%.1f,%.1f,%d%n",
                f.id(), f.group(), legalCount, iters, (double) dt / iters, (double) bytes / iters, sink));
        }
        Files.writeString(out, sb.toString());
        System.out.println("Wrote " + out);
    }

    private static int lmgDummyBoard(Board b) {
        return b.getPiece(0, 0) + b.getPiece(7, 7);
    }

    private static void runSearch(List<Fixture> fixtures, Path out, int warmups, int runs,
                                  ThreadMXBean bean, long tid) throws IOException {
        ChessAI ai = new ChessAI();
        // Preheat JIT across all 32 positions at depth 2
        for (int i = 0; i < 3; i++) {
            for (Fixture f : fixtures) ai.search(f.root(), 2);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("id,group,depth,sample,ns,bytes,nodes,qnodes,cutoffs,tt_hits,cp,uci,key_len\n");
        for (int depth = 2; depth <= 5; depth++) {
            for (Fixture f : fixtures) {
                if (depth > f.maxDepth()) continue;
                Game game = f.root();
                String key = game.getSearchKey();
                int keyLen = key.length();
                List<Move> legal = game.getAllLegalMoves();
                SearchResult expected = null;
                for (int sample = 1 - warmups; sample <= runs; sample++) {
                    long b0 = bean.getThreadAllocatedBytes(tid);
                    long t0 = System.nanoTime();
                    SearchResult r = ai.search(game, depth);
                    long dt = System.nanoTime() - t0;
                    long bytes = bean.getThreadAllocatedBytes(tid) - b0;
                    if (expected == null) expected = r;
                    if (!expected.equals(r) || !key.equals(game.getSearchKey()) || !legal.contains(r.bestMove())) {
                        throw new AssertionError("Determinism/parity failure: " + f.id() + " d" + depth);
                    }
                    if (sample > 0) {
                        sb.append(String.format(Locale.ROOT,
                            "%s,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%s,%d%n",
                            f.id(), f.group(), depth, sample, dt, bytes,
                            r.nodesVisited(), r.quiescenceNodes(),
                            r.alphaBetaCutoffs(), r.transpositionHits(),
                            r.scoreCentipawns(), Perft.uci(r.bestMove()), keyLen));
                    }
                }
            }
        }
        Files.writeString(out, sb.toString());
        System.out.println("Wrote " + out);
    }

    private static void runProfileWorkload(List<Fixture> fixtures) {
        ChessAI ai = new ChessAI();
        // Preheat
        for (int i = 0; i < 2; i++) {
            for (Fixture f : fixtures) ai.search(f.root(), 2);
        }
        // Bounded workload across all 32 positions at depths 2-4 (~5-10 seconds on M4)
        for (int pass = 0; pass < 3; pass++) {
            for (int depth = 2; depth <= 4; depth++) {
                for (Fixture f : fixtures) {
                    if (depth <= f.maxDepth()) ai.search(f.root(), depth);
                }
            }
        }
        System.out.println("Profile workload completed.");
    }
}
