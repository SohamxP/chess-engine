"""Generate two untimed diagnostics. Run from the repo root with the candidate applied."""
from pathlib import Path
import subprocess

path = Path("src/main/java/com/chessengine/ai/ChessAI.java")
for version in ("base", "cand"):
    source = (subprocess.check_output(["git", "show", f"511ba02:{path}"], text=True)
              if version == "base" else path.read_text())

    def add(anchor, code):
        global source
        assert source.count(anchor) == 1, anchor
        source = source.replace(anchor, anchor + "\n" + code)

    add("public final class ChessAI {", """
    public long matches, tried, killerCuts, quietCuts, exact, lower, upper, checked, expanded;
    public int maxQ;
    public int limit(Game g, int ply, boolean prune) {
        return quiescence(g.searchRoot(), -INFINITY, INFINITY, ply, MAX_QUIESCENCE_PLY,
                new SearchStats(), prune, true);
    }""")
    add("if (stored.depth >= remaining) {", """
                    switch (stored.type) {
                        case EXACT -> exact++;
                        case LOWER -> lower++;
                        case UPPER -> upper++;
                    }""")
    add("stats.quiescenceNodes++;", "        maxQ = Math.max(maxQ, qPly);")
    add("boolean inCheck = position.isInCheck();", """
        if (inCheck) checked++;
        boolean firstReply = true;""")
    assert source.count("int whiteScore = evaluator.evaluate(board);") == 1
    source = source.replace("int whiteScore = evaluator.evaluate(board);", """
            if (inCheck) throw new AssertionError("static evaluation while checked");
            int whiteScore = evaluator.evaluate(board);""")
    add("if (!inCheck && !isTactical(board, move)) continue;", """
            if (inCheck && firstReply) expanded++;
            firstReply = false;""")
    if version == "cand":
        add("Killers pair = enhanced ? killers[ply] : null;", """
        for (Move hint : position.legalMoves()) {
            if (!hint.equals(preferred) && !isTactical(board, hint) && pair.bonus(hint) > 0) matches++;
        }""")
        add("for (Move move : orderedMoves(position, board, preferred, pair)) {", """
            boolean killer = !move.equals(preferred) && !isTactical(board, move) && pair.bonus(move) > 0;
            if (killer) tried++;""")
        add("pair.record(board, move);", """
                    if (killer) killerCuts++;
                    if (!isTactical(board, move)) quietCuts++;""")
    directory = Path("target") / version
    directory.mkdir(exist_ok=True)
    (directory / "ChessAI.java").write_text(source)
