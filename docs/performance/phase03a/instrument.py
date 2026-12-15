"""Build a diagnostic copy in target only. Never write into the Maven source tree."""
from pathlib import Path

s = Path("src/main/java/com/chessengine/ai/ChessAI.java").read_text()


def replace(old, new):
    global s
    assert s.count(old) == 1, old
    s = s.replace(old, new)


replace("public final class ChessAI {", """public final class AuditAI {
    public int checkedLeaves, forcedCaptures, usableHits, exactHits, lowerHits, upperHits;
    public boolean oneReply;
    public String witness = "";
    private final Move[] line = new Move[32];
    private int largest;
    private SearchNode next(SearchNode node, Move move, int ply) {
        line[ply] = move;
        return node.child(move);
    }

    private void probe(SearchNode node, int ply, int standPat) {
        checkedLeaves++;
        if (node.legalMoves().size() != 1) return;
        Move forced = node.legalMoves().getFirst();
        Board board = node.getBoard();
        if (board.getPiece(forced.getToRow(), forced.getToCol()) == '.') return;
        forcedCaptures++;
        SearchNode reply = node.child(forced);
        if (reply.isInCheck() || reply.status() != GameStatus.IN_PROGRESS) return;
        int after = evaluator.evaluate(reply.getBoard()) * (board.isWhiteToMove() ? 1 : -1);
        if (Math.abs(after - standPat) <= largest) return;
        largest = Math.abs(after - standPat);
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < ply; i++)
            path.append(com.chessengine.benchmark.Perft.uci(line[i])).append(' ');
        witness = path + "| " + board.toFen() + " | " + standPat + " | "
            + com.chessengine.benchmark.Perft.uci(forced) + " | " + after;
    }
""")
replace("root.child(move)", "next(root, move, 0)")
replace("negamax(position.child(move)", "negamax(next(position, move, ply)")
replace("quiescence(position.child(move)", "quiescence(next(position, move, ply)")
replace("if (qPly >= MAX_QUIESCENCE_PLY) return standPat;", """if (qPly >= MAX_QUIESCENCE_PLY) {
            if (qPly > MAX_QUIESCENCE_PLY || !position.isInCheck()) return standPat;
            probe(position, ply, standPat);
            if (!oneReply) return standPat;
        }""")
replace("if (stored.depth >= remaining) {", """if (stored.ply != ply) throw new AssertionError("cross-ply hit");
                if (stored.depth >= remaining) {
                    usableHits++;
                    switch (stored.type) {
                        case EXACT -> exactHits++;
                        case LOWER -> lowerHits++;
                        case UPPER -> upperHits++;
                    }""")
replace("new Transposition(remaining, best, bound, bestMove)", "new Transposition(remaining, best, bound, bestMove, ply)")
replace("Bound type, Move move) {}", "Bound type, Move move, int ply) {}")
Path("target/AuditAI.java").write_text(s)
