import com.chessengine.ai.*;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.Game;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public class Trace {
    static void dump(String version, String id, int depth, Map<Integer, long[]> histogram, SearchResult result) {
        long total = 0;
        for (var entry : histogram.entrySet()) {
            long[] b = entry.getValue();
            if (b[3] != b[5] + b[6]) throw new AssertionError("Unaccounted checked node");
            if (version.equals("after") && (b[4] != 0 || b[5] != 0)) throw new AssertionError("Static check");
            total += b[0];
            System.out.printf("%s,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d%n", version, id, depth, entry.getKey(),
                    b[0], b[1], b[2], b[3], b[4], b[5], b[6]);
        }
        if (total != result.quiescenceNodes()) throw new AssertionError(id);
    }

    public static void main(String[] args) throws Exception {
        var cases = Corpus.load(Path.of(args[0]));
        var ai = new ChessAI();
        System.out.println("version,id,depth,qply,visits,max_absolute_ply,terminal,live_check,checked_eval,checked_stand_pat,checked_expanded");
        for (var f : cases) {
            Game g = f.root();
            String key = g.getSearchKey();
            for (int depth = 2; depth <= f.maxDepth(); depth++) {
                var old = new BeforeQ();
                var fixed = new AfterQ();
                var before = old.search(g, depth);
                var after = fixed.search(g, depth);
                if (!after.equals(ai.search(g, depth)) || !g.getSearchKey().equals(key)) throw new AssertionError(f.id());
                dump("before", f.id(), depth, old.histogram, before);
                dump("after", f.id(), depth, fixed.histogram, after);
            }
        }
        System.err.println("id,requested_depth,iteration,forced_move,old_cp,expected_cp,new_cp,unpruned_cp");
        for (String row : Files.readAllLines(Path.of(args[1]))) {
            String[] fields = row.split(" [|] ");
            String[] label = fields[0].split(" ");
            Game game = cases.stream().filter(f -> f.id().equals(label[0])).findFirst().orElseThrow().root().copy();
            String[] line = fields[1].split(" ");
            for (String uci : line) {
                var move = game.getAllLegalMoves().stream().filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
                if (!game.playMove(move)) throw new AssertionError(row);
            }
            String key = game.getSearchKey();
            int old = new BeforeQ().limitScore(game, line.length, true);
            int fast = new AfterQ().limitScore(game, line.length, true);
            int plain = new AfterQ().limitScore(game, line.length, false);
            if (old != Integer.parseInt(fields[3]) || fast != Integer.parseInt(fields[5]) || fast != plain
                    || !game.getSearchKey().equals(key)) throw new AssertionError(row);
            System.err.printf("%s,%s,%d,%s,%d,%s,%d,%d%n", label[0], label[1], line.length - 8,
                    fields[4], old, fields[5], fast, plain);
        }
    }
}
