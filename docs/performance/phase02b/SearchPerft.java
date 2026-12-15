import com.chessengine.game.Game;
import com.chessengine.game.Game.SearchNode;
import com.chessengine.game.GameStatus;

// Cross-check search traversal against the same fixtures as SpecialMovesTest.
// None of these trees needs continuation through an automatic draw.
public class SearchPerft {
    private static long count(SearchNode node, int depth) {
        if (depth == 1) return node.legalMoves().size();
        if (node.status() != GameStatus.IN_PROGRESS) return 0;
        long total = 0;
        for (var move : node.legalMoves()) total += count(node.child(move), depth - 1);
        return total;
    }

    private static void check(String name, Game game, int depth, long expected) {
        String before = game.getSearchKey();
        long actual = count(game.searchRoot(), depth);
        if (actual != expected || !before.equals(game.getSearchKey()))
            throw new AssertionError(name + " depth " + depth + " found " + actual);
        System.out.println(name + "," + depth + "," + expected + "," + actual);
    }

    public static void main(String[] args) {
        System.out.println("position,depth,expected,actual");
        Game kiwipete = new Game("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1");
        check("start", new Game(), 3, 8902);
        check("kiwipete", kiwipete, 3, 97862);
        check("endgame", new Game("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 3, 2812);
        check("castling", new Game("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"), 3, 9467);
        check("promotion", new Game("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"), 3, 62379);
        check("tactical", new Game("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10"), 3, 89890);
        check("start", new Game(), 4, 197281);
        check("kiwipete", kiwipete, 4, 4085603);
    }
}
