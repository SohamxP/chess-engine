import com.chessengine.ai.ChessAI;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import com.chessengine.game.GameStatus;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;

public class Stress {
    public static void main(String[] args) throws Exception {
        String name = args[0];
        Game g = switch (name) {
            case "chain" -> new Game("4k3/8/8/8/RRRRrrrr/8/8/4K3 w - - 0 1");
            case "blocks" -> new Game("7k/8/8/8/8/8/4B1PP/r6K w - - 149 81");
            case "evasions" -> new Game("k7/8/8/8/8/8/1RRRRRR1/r6K w - - 0 1");
            case "fivefold", "claimable" -> new Game("r6k/8/8/8/8/8/8/K7 w - - 0 1");
            default -> Corpus.load(Path.of(args[1])).stream().filter(f -> name.startsWith(f.id()))
                    .findFirst().orElseThrow().root();
        };
        if (name.equals("fivefold") || name.equals("claimable")) {
            for (int i=0; i<(name.equals("fivefold") ? 4 : 2); i++) {
                for (Move m : new Move[]{new Move(7,0,7,1), new Move(0,0,0,1),
                        new Move(7,1,7,0), new Move(0,1,0,0)}) if (!g.playMove(m)) throw new AssertionError();
            }
            if (name.equals("fivefold") ? g.getStatus()!=GameStatus.DRAW_FIVEFOLD_REPETITION
                    : !g.canClaimThreefoldRepetition()) throw new AssertionError();
        }
        boolean rootSearch = name.startsWith("kiwipete") || name.startsWith("countercheck");
        if (!rootSearch && !g.isInCheck()) throw new AssertionError();
        String key = g.getSearchKey();
        var ai = new ChessAI();
        var bean = (ThreadMXBean)ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        long b = bean.getThreadAllocatedBytes(tid);
        long t = System.nanoTime();
        int score = rootSearch ? (name.endsWith("plain") ? ai.searchWithoutPruning(g,1) : ai.search(g,4)).scoreCentipawns()
                : ai.limit(g,10,false);
        long ns = System.nanoTime()-t;
        long bytes = bean.getThreadAllocatedBytes(tid)-b;
        if (!key.equals(g.getSearchKey()) || ai.checked!=ai.expanded) throw new AssertionError();
        if (name.equals("chain") && (ai.maxQ < 16 || score != 506)) throw new AssertionError();
        if ((name.equals("fivefold") || name.equals("blocks")) && score!=0) throw new AssertionError();
        System.out.printf("%s,%s,%d,%d,%d,%d,%d,%d,%d,%d%n", name, g.getStatus(),g.getAllLegalMoves().size(),
                score,ai.maxQ,ai.maxPly,ai.checked,ai.expanded,ns,bytes);
    }
}
