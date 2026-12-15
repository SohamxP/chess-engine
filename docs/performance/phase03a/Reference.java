import com.chessengine.ai.ChessAI;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.*;
import java.nio.file.Path;

public class Reference {
    public static void main(String[] args) throws Exception {
        var cases = Corpus.load(Path.of(args[0]));
        var ai = new ChessAI();
        if (args.length > 1) {
            var f = cases.stream().filter(x -> x.id().equals(args[1])).findFirst().orElseThrow();
            Game g = f.root();
            int depth = Integer.parseInt(args[2]);
            String key = g.getSearchKey();
            var fast = ai.search(g, depth);
            var plain = ai.searchWithoutPruning(g, depth);
            if (!key.equals(g.getSearchKey()) || !g.getAllLegalMoves().contains(plain.bestMove())
                    || !g.getAllLegalMoves().contains(fast.bestMove())) throw new AssertionError(f.id());
            System.out.printf("%s,%d,%d,%s,%d,%d,%s,%d%n", f.id(), depth,
                    fast.scoreCentipawns(), Perft.uci(fast.bestMove()), fast.nodesVisited(),
                    plain.scoreCentipawns(), Perft.uci(plain.bestMove()), plain.nodesVisited());
            return;
        }
        for (var f : cases) {
            Game g = f.root();
            if (f.id().equals("rook-cycle") || f.id().equals("rook-fresh")) {
                Game copy = g.copy();
                var move = g.getAllLegalMoves().stream().filter(m -> Perft.uci(m).equals("h7h8"))
                        .findFirst().orElseThrow();
                if (!copy.playMove(move)) throw new AssertionError();
                System.out.println(f.id() + " " + g.toFen() + " count=" + g.getCurrentPositionCount()
                        + " after h7h8=" + copy.getStatus());
                if ((copy.getStatus() == GameStatus.DRAW_FIVEFOLD_REPETITION) != f.id().equals("rook-cycle"))
                    throw new AssertionError();
            }
            if (g.canClaimThreefoldRepetition() || g.canClaimFiftyMoveRule()) {
                var claim = g.canClaimThreefoldRepetition() ? DrawClaim.THREEFOLD_REPETITION : DrawClaim.FIFTY_MOVE_RULE;
                Game copy = g.copy();
                if (!copy.claimDraw(claim)) throw new AssertionError();
                var result = ai.search(copy, 2);
                if (result.bestMove() != null || result.scoreCentipawns() != 0) throw new AssertionError();
                System.out.println(f.id() + " " + claim + " claimed=" + result);
            }
        }
    }
}
