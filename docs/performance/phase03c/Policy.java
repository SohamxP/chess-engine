import com.chessengine.ai.*;
import com.chessengine.benchmark.Perft;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

public class Policy {
    static final ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    static final ChessAI ai = new ChessAI();
    static final Set<String> names = Set.of("start","sicilian","queens-gambit","italian","french","english",
            "poisoned-rook","closed-center","minor-pieces","pawns","rook-pawn","knight-repeat");

    public static void main(String[] args) throws Exception {
        var fixtures = Corpus.load(Path.of(args[0])).stream().filter(f -> names.contains(f.id())).toList();
        if (fixtures.size() != names.size()) throw new AssertionError();
        System.out.println("workers,depth,batch_ns,id,ns,bytes,nodes,cp,uci");
        for (int workers : new int[]{1,4}) {
            try (var pool = Executors.newFixedThreadPool(workers)) {
                for (int depth : new int[]{2,1,3}) {
                    int d = depth;
                    int passes = depth == 2 ? 32 : 16;
                    var ready = new CountDownLatch(workers);
                    var go = new CountDownLatch(1);
                    var futures = new ArrayList<Future<List<String>>>();
                    for (int w = 0; w < workers; w++) {
                        int worker = w;
                        futures.add(pool.submit(() -> {
                            var games = fixtures.stream().map(f -> f.root().copy()).toList();
                            var keys = games.stream().map(g -> g.getSearchKey()).toList();
                            var expected = games.stream().map(g -> ai.search(g,d)).toList();
                            long tid = Thread.currentThread().threadId();
                            var result = new ArrayList<String>();
                            for (int pass = -4; pass < passes/workers; pass++) {
                                if (pass == 0) { ready.countDown(); go.await(); }
                                for (int n = 0; n < games.size(); n++) {
                                    int i = (n + worker * 3) % games.size();
                                    var g = games.get(i);
                                    long b = bean.getThreadAllocatedBytes(tid);
                                    long t = System.nanoTime();
                                    var r = ai.search(g,d);
                                    long ns = System.nanoTime()-t;
                                    long bytes = bean.getThreadAllocatedBytes(tid)-b;
                                    if (!expected.get(i).equals(r) || !keys.get(i).equals(g.getSearchKey())
                                            || !g.getAllLegalMoves().contains(r.bestMove())) throw new AssertionError();
                                    if (pass >= 0) result.add(fixtures.get(i).id()+","+ns+","+bytes+","+r.nodesVisited()
                                            +","+r.scoreCentipawns()+","+Perft.uci(r.bestMove()));
                                }
                            }
                            return result;
                        }));
                    }
                    if (!ready.await(60, TimeUnit.SECONDS)) throw new AssertionError("warmup");
                    long t = System.nanoTime();
                    go.countDown();
                    var rows = new ArrayList<String>();
                    for (var f : futures) rows.addAll(f.get());
                    long batch = System.nanoTime()-t;
                    for (String r : rows) System.out.println(workers+","+d+","+batch+","+r);
                }
            }
        }
    }
}
