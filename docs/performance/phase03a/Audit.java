import com.chessengine.ai.*;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.*;
import java.nio.file.Path;

public class Audit {
    public static void main(String[] args) throws Exception {
        var cases = Corpus.load(Path.of(args[0]));
        var ai = new ChessAI();
        System.out.println("id,depth,cp,uci,tt,exact,lower,upper,checked_at_cap,forced_captures,probe_cp,probe_uci");
        for (var f : cases) {
            Game g = f.root();
            String key = g.getSearchKey();
            for (int depth = 2; depth <= f.maxDepth(); depth++) {
                var actual = ai.search(g, depth);
                var trace = new AuditAI();
                if (!actual.equals(trace.search(g, depth))) throw new AssertionError(f.id());
                var probe = new AuditAI();
                probe.oneReply = true;
                var other = trace.checkedLeaves == 0 ? actual : probe.search(g, depth);
                if (!key.equals(g.getSearchKey())) throw new AssertionError("root changed");
                if (!trace.witness.isEmpty()) System.err.println(f.id() + " " + depth + " | " + trace.witness);
                System.out.printf("%s,%d,%d,%s,%d,%d,%d,%d,%d,%d,%d,%s%n", f.id(), depth,
                        actual.scoreCentipawns(), Perft.uci(actual.bestMove()), actual.transpositionHits(),
                        trace.exactHits, trace.lowerHits, trace.upperHits, trace.checkedLeaves, trace.forcedCaptures,
                        other.scoreCentipawns(), Perft.uci(other.bestMove()));
            }
        }
    }
}
