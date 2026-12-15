import com.chessengine.ai.*;
import com.chessengine.api.ChessGameService;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.Game;
import java.nio.file.Path;
import java.time.Duration;
import jdk.jfr.Recording;

// Standalone diagnostic, outside the Maven source trees.
public class Profile {
    static final ChessAI ai = new ChessAI();
    static final ChessGameService api = new ChessGameService();
    static final String[] names = {"start", "tactical", "endgame", "rights", "threefold"};
    static final Game[] roots = {
        new Game(),
        new Game("3q2k1/3r4/8/8/8/8/8/3QK3 w - - 0 1"),
        new Game("4k3/4p3/8/8/8/8/4P3/4K3 w - - 0 1"),
        new Game("r3k2r/ppp2ppp/2n1bn2/3pP3/8/2N2N2/PPP2PPP/R3K2R w KQkq d6 0 12"),
        new Game()
    };
    static void require(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    static void session(int depth) {
        var game = api.create(true, depth);
        var id = game.id();
        api.humanMove(id, "e2", "e4", null);
        api.aiMove(id);
        require(api.undo(id).fen().equals(game.fen()));
        api.delete(id);
    }
    public static void main(String[] args) throws Exception {
        Game history = roots[4];
        for (int i = 0; i < 2; i++)
            for (String uci : new String[]{"g1f3","g8f6","f3g1","f6g8"})
                require(history.makeMove(history.getAllLegalMoves().stream()
                    .filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow()));
        require(history.canClaimThreefoldRepetition());
        var moves = roots[3].getAllLegalMoves().stream().map(Perft::uci).toList();
        require(moves.contains("e5d6") && moves.contains("e1g1") && moves.contains("e1c1"));
        String[] keys = new String[roots.length];
        SearchResult[][] expected = new SearchResult[roots.length][4];
        System.out.println("position,depth,move,cp,nodes,cutoffs,hits,qnodes");
        for (int i = 0; i < roots.length; i++) {
            keys[i] = roots[i].getSearchKey();
            for (int d = 1; d <= 3; d++) {
                var r = expected[i][d] = ai.search(roots[i], d);
                require(roots[i].getAllLegalMoves().contains(r.bestMove()));
                System.out.printf("%s,%d,%s,%d,%d,%d,%d,%d%n", names[i], d, Perft.uci(r.bestMove()),
                    r.scoreCentipawns(), r.nodesVisited(), r.alphaBetaCutoffs(),
                    r.transpositionHits(), r.quiescenceNodes());
            }
        }
        for (int d = 1; d <= 3; d++) session(d);
        try (var rec = new Recording()) {
            rec.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(2)).withStackTrace();
            rec.enable("jdk.ObjectAllocationSample").with("throttle","500/s").withStackTrace();
            rec.enable("jdk.GarbageCollection");
            rec.start();
            for (int n = 0; n < Integer.parseInt(args[1]); n++)
                for (int d = 1; d <= 3; d++) {
                    for (int i = 0; i < roots.length; i++)
                        require(expected[i][d].equals(ai.search(roots[i], d)));
                    session(d);
                }
            rec.stop();
            rec.dump(Path.of(args[0]));
        }
        for (int i = 0; i < roots.length; i++) require(keys[i].equals(roots[i].getSearchKey()));
    }
}
