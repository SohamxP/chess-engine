import com.chessengine.ai.ChessAI;
import com.chessengine.benchmark.Perft;
import java.nio.file.Files;
import java.nio.file.Path;

public class Probe {
    public static void main(String[] args) throws Exception {
        var fixtures = Corpus.load(Path.of(args[0]));
        System.out.println("id,depth,nodes,qnodes,cutoffs,tt,cp,uci,matches,tried,killerCuts,quietCuts,exact,lower,upper,checked,expanded,maxQ");
        for (var f : fixtures) {
            var root = f.root();
            String key = root.getSearchKey();
            for (int d = 2; d <= f.maxDepth(); d++) {
                var ai = new ChessAI();
                var r = ai.search(root, d);
                if (!key.equals(root.getSearchKey()) || ai.checked != ai.expanded
                        || ai.tried > ai.matches || ai.killerCuts > ai.tried) throw new AssertionError(f.id());
                System.out.println(String.join(",", f.id(), "" + d, "" + r.nodesVisited(), "" + r.quiescenceNodes(),
                        "" + r.alphaBetaCutoffs(), "" + r.transpositionHits(), "" + r.scoreCentipawns(),
                        Perft.uci(r.bestMove()), "" + ai.matches, "" + ai.tried, "" + ai.killerCuts, "" + ai.quietCuts,
                        "" + ai.exact, "" + ai.lower, "" + ai.upper, "" + ai.checked, "" + ai.expanded, "" + ai.maxQ));
            }
        }
        System.err.println("id,depth,forced_move,expected,pruned,plain");
        for (String row : Files.readAllLines(Path.of(args[1]))) {
            var fields = row.split(" [|] ");
            var label = fields[0].split(" ");
            var g = fixtures.stream().filter(f -> f.id().equals(label[0])).findFirst().orElseThrow().root().copy();
            var line = fields[1].split(" ");
            for (var uci : line) {
                var move = g.getAllLegalMoves().stream().filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
                if (!g.playMove(move)) throw new AssertionError(row);
            }
            int fast = new ChessAI().limit(g, line.length, true);
            int plain = new ChessAI().limit(g, line.length, false);
            if (fast != Integer.parseInt(fields[5]) || plain != fast) throw new AssertionError(row);
            System.err.printf("%s,%s,%s,%s,%d,%d%n", label[0], label[1], fields[4], fields[5], fast, plain);
        }
    }
}
