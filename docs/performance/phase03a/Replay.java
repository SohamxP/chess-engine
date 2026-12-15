import com.chessengine.ai.PositionEvaluator;
import com.chessengine.benchmark.Perft;
import com.chessengine.game.Game;
import java.nio.file.Files;
import java.nio.file.Path;

// Replay recorded lines using only the original public, checked Game methods.
public class Replay {
    private static void play(Game g, String uci) {
        var move = g.getAllLegalMoves().stream().filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
        if (!g.playMove(move)) throw new AssertionError(uci);
    }

    public static void main(String[] args) throws Exception {
        var fixtures = Corpus.load(Path.of(args[0]));
        var evaluator = new PositionEvaluator();
        int count = 0;
        for (String witness : Files.readAllLines(Path.of(args[1]))) {
            String[] fields = witness.split(" [|] ");
            String[] label = fields[0].split(" ");
            Game g = fixtures.stream().filter(f -> f.id().equals(label[0])).findFirst().orElseThrow().root().copy();
            String[] line = fields[1].split(" ");
            int normal = line.length - 8;
            if (normal < 1 || normal > Integer.parseInt(label[1])) throw new AssertionError(witness);
            for (String move : line) play(g, move);
            int sign = g.isWhiteToMove() ? 1 : -1;
            if (!g.toFen().equals(fields[2]) || !g.isInCheck() || g.getAllLegalMoves().size() != 1
                    || evaluator.evaluate(g.getBoard()) * sign != Integer.parseInt(fields[3]))
                throw new AssertionError(witness);
            play(g, fields[4]);
            if (g.isInCheck() || g.isGameOver() || evaluator.evaluate(g.getBoard()) * sign != Integer.parseInt(fields[5]))
                throw new AssertionError(witness);
            count++;
        }
        System.out.println("Verified forced replies via checked play: " + count);
    }
}
