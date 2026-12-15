import com.chessengine.ai.ChessAI;
import com.chessengine.ai.SearchResult;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.Game;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

// Standalone runner. Setup, identity checks and CSV formatting are outside timing.
public class Corpus {
    record Fixture(String id, String group, int maxDepth, Game root) {}
    static List<Fixture> load(Path path) throws Exception {
        var fixtures = new ArrayList<Fixture>();
        var ids = new HashSet<String>();
        var lines = Files.readAllLines(path);
        for (String line : lines.subList(1, lines.size())) {
            String[] f = line.split("\t");
            Game root = f[3].equals("start") ? new Game() : new Game(f[3]);
            if (!f[4].equals("-")) {
                for (String uci : f[4].split(" ")) {
                    var move = root.getAllLegalMoves().stream()
                            .filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
                    if (!root.playMove(move)) throw new AssertionError(line);
                }
            }
            if (!ids.add(f[0]) || root.isGameOver()) throw new AssertionError(line);
            fixtures.add(new Fixture(f[0], f[1], Integer.parseInt(f[2]), root));
        }
        return fixtures;
    }

    public static void main(String[] args) throws Exception {
        var fixtures = load(Path.of(args[0]));
        int warmups = Integer.parseInt(args[1]), runs = Integer.parseInt(args[2]);
        ChessAI ai = new ChessAI();
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().threadId();
        // Give the JIT representative opening and tactical work before the first timed row.
        if (warmups > 0) {
            for (int i = 0; i < 3; i++)
                for (Fixture f : fixtures) ai.search(f.root(), 2);
        }
        System.out.println("id,group,depth,sample,ns,bytes,nodes,qnodes,cutoffs,tt,cp,uci");
        for (int depth = 2; depth <= 5; depth++) {
            for (Fixture f : fixtures) {
                if (depth > f.maxDepth()) continue;
                Game game = f.root();
                String key = game.getSearchKey();
                var legal = game.getAllLegalMoves();
                SearchResult expected = null;
                for (int sample = 1 - warmups; sample <= runs; sample++) {
                    long before = bean.getThreadAllocatedBytes(thread);
                    long start = System.nanoTime();
                    SearchResult r = ai.search(game, depth);
                    long elapsed = System.nanoTime() - start;
                    long bytes = bean.getThreadAllocatedBytes(thread) - before;
                    if (expected == null) expected = r;
                    if (!expected.equals(r) || !key.equals(game.getSearchKey()) || !legal.contains(r.bestMove()))
                        throw new AssertionError(f.id() + " depth " + depth);
                    if (sample > 0) System.out.println(String.join(",", f.id(), f.group(), "" + depth,
                            "" + sample, "" + elapsed, "" + bytes, "" + r.nodesVisited(),
                            "" + r.quiescenceNodes(), "" + r.alphaBetaCutoffs(), "" + r.transpositionHits(),
                            "" + r.scoreCentipawns(), Perft.uci(r.bestMove())));
                }
            }
        }
    }
}
