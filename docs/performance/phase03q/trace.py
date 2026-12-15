"""Generate isolated audit classes for the two versions. No edits to production sources."""
from pathlib import Path
import subprocess

path = Path("src/main/java/com/chessengine/ai/ChessAI.java")
before = subprocess.check_output(["git", "show", f"97689d6:{path}"], text=True)
for name, source in [("BeforeQ", before), ("AfterQ", path.read_text())]:
    def inject(anchor, replacement):
        global source
        assert source.count(anchor) == 1, anchor
        source = source.replace(anchor, replacement)

    inject("public final class ChessAI {", "public final class " + name + """ {
    public final Map<Integer, long[]> histogram = new java.util.TreeMap<>();
    public int limitScore(Game g, int ply, boolean prune) {
        return quiescence(g.searchRoot(), -INFINITY, INFINITY, ply, MAX_QUIESCENCE_PLY,
                new SearchStats(), prune, true);
    }
""")
    inject("stats.quiescenceNodes++;", """stats.quiescenceNodes++;
        long[] bucket = histogram.computeIfAbsent(qPly, ignored -> new long[7]);
        bucket[0]++;
        bucket[1] = Math.max(bucket[1], ply);
        boolean liveCheck = position.status() == GameStatus.IN_PROGRESS && position.isInCheck();
        if (position.status().isTerminal()) bucket[2]++;
        if (liveCheck) bucket[3]++;
        boolean searchedReply = false;""")
    inject("int whiteScore = evaluator.evaluate(board);", """if (liveCheck) bucket[4]++;
            int whiteScore = evaluator.evaluate(board);""")
    value = "standPat" if name == "BeforeQ" else "best"
    inject(f"if (qPly >= MAX_QUIESCENCE_PLY) return {value};",
           "if (qPly >= MAX_QUIESCENCE_PLY) { if (liveCheck) bucket[5]++; return " + value + "; }")
    inject("int score = -quiescence(position.child(move),", """if (liveCheck && !searchedReply) bucket[6]++;
            searchedReply = true;
            int score = -quiescence(position.child(move),""")
    Path(f"target/{name}.java").write_text(source)
