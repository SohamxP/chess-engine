#!/usr/bin/env python3
"""Generate an instrumented copy of ChessAI.java under target/m1-bench to measure
exact transposition table statistics on the frozen 32-position corpus without
modifying src/main.
"""
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
JAVA_HOME = pathlib.Path("/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home")
JAVAC = str(JAVA_HOME / "bin" / "javac")
JAVA = str(JAVA_HOME / "bin" / "java")
CORPUS = ROOT / "docs" / "performance" / "phase03a" / "corpus.tsv"
WORK = ROOT / "target" / "m1-bench"
OUT = ROOT / "docs" / "benchmarks" / "baseline-m1" / "tt_diagnostics.csv"

def main():
    WORK.mkdir(parents=True, exist_ok=True)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    src = (ROOT / "src/main/java/com/chessengine/ai/ChessAI.java").read_text()

    # Replace SearchStats fields and add TT counters
    src = src.replace(
        """    private static final class SearchStats {
        long nodes;
        long cutoffs;
        long transpositionHits;
        long quiescenceNodes;
    }""",
        """    public static long ttLookups, ttHits, ttAdequateDepth, ttExactReturn, ttLowerTighten, ttUpperTighten, ttBoundCutoff, ttStores, ttOverwrites, ttEntriesPeak, ttKeyCharsTotal, ttKeyCharsMax;
    public static void resetTtProbe() {
        ttLookups = ttHits = ttAdequateDepth = ttExactReturn = ttLowerTighten = ttUpperTighten = ttBoundCutoff = ttStores = ttOverwrites = ttEntriesPeak = ttKeyCharsTotal = ttKeyCharsMax = 0;
    }
    private static final class SearchStats {
        long nodes;
        long cutoffs;
        long transpositionHits;
        long quiescenceNodes;
    }""",
    )

    old_lookup = """            key = position.getSearchKey();
            Transposition stored = table.get(key);
            if (stored != null) {
                stats.transpositionHits++;
                preferred = stored.move;
                if (stored.depth >= remaining) {
                    if (stored.type == Bound.EXACT) return stored.score;
                    if (stored.type == Bound.LOWER) alpha = Math.max(alpha, stored.score);
                    if (stored.type == Bound.UPPER) beta = Math.min(beta, stored.score);
                    if (alpha >= beta) {
                        stats.cutoffs++;
                        return stored.score;
                    }
                }
            }"""
    new_lookup = """            key = position.getSearchKey();
            ttLookups++;
            int kl = key.length();
            ttKeyCharsTotal += kl;
            if (kl > ttKeyCharsMax) ttKeyCharsMax = kl;
            Transposition stored = table.get(key);
            if (stored != null) {
                stats.transpositionHits++;
                ttHits++;
                preferred = stored.move;
                if (stored.depth >= remaining) {
                    ttAdequateDepth++;
                    if (stored.type == Bound.EXACT) { ttExactReturn++; return stored.score; }
                    if (stored.type == Bound.LOWER) { ttLowerTighten++; alpha = Math.max(alpha, stored.score); }
                    if (stored.type == Bound.UPPER) { ttUpperTighten++; beta = Math.min(beta, stored.score); }
                    if (alpha >= beta) {
                        ttBoundCutoff++;
                        stats.cutoffs++;
                        return stored.score;
                    }
                }
            }"""
    assert old_lookup in src, "lookup block not found"
    src = src.replace(old_lookup, new_lookup, 1)

    old_store = """            Transposition old = table.get(key);
            if (old == null || remaining >= old.depth) {
                table.put(key, new Transposition(remaining, best, bound, bestMove));
            }"""
    new_store = """            Transposition old = table.get(key);
            if (old == null || remaining >= old.depth) {
                if (old != null) ttOverwrites++;
                ttStores++;
                table.put(key, new Transposition(remaining, best, bound, bestMove));
                if (table.size() > ttEntriesPeak) ttEntriesPeak = table.size();
            }"""
    assert old_store in src, "store block not found"
    src = src.replace(old_store, new_store, 1)

    ai_dir = WORK / "src" / "com" / "chessengine" / "ai"
    ai_dir.mkdir(parents=True, exist_ok=True)
    (ai_dir / "ChessAI.java").write_text(src)

    driver = """import com.chessengine.ai.ChessAI;
import com.chessengine.ai.SearchResult;
import com.chessengine.benchmark.Perft;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class TtProbeDriver {
    record Fixture(String id, String group, int maxDepth, Game root) {}
    public static void main(String[] args) throws Exception {
        List<Fixture> fixtures = new ArrayList<>();
        List<String> lines = Files.readAllLines(Path.of(args[0]));
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] f = line.split("\\t");
            Game root = f[3].equals("start") ? new Game() : new Game(f[3]);
            if (!f[4].equals("-")) {
                for (String uci : f[4].split(" ")) {
                    Move move = root.getAllLegalMoves().stream()
                        .filter(m -> Perft.uci(m).equals(uci)).findFirst().orElseThrow();
                    root.playMove(move);
                }
            }
            fixtures.add(new Fixture(f[0], f[1], Integer.parseInt(f[2]), root));
        }
        ChessAI ai = new ChessAI();
        StringBuilder sb = new StringBuilder();
        sb.append("id,group,depth,nodes,tt_lookups,tt_hits,hit_rate,tt_adequate_depth,tt_exact_return,tt_lower_tighten,tt_upper_tighten,tt_bound_cutoff,tt_stores,tt_overwrites,tt_entries_peak,avg_key_chars,max_key_chars,est_key_utf16_bytes\\n");
        for (int depth = 2; depth <= 5; depth++) {
            for (Fixture f : fixtures) {
                if (depth > f.maxDepth()) continue;
                ChessAI.resetTtProbe();
                SearchResult r = ai.search(f.root(), depth);
                double hitRate = ChessAI.ttLookups > 0 ? (double) ChessAI.ttHits / ChessAI.ttLookups : 0.0;
                double avgKey = ChessAI.ttLookups > 0 ? (double) ChessAI.ttKeyCharsTotal / ChessAI.ttLookups : 0.0;
                long estKeyBytes = Math.round(ChessAI.ttEntriesPeak * (avgKey + 40)); // compact string bytes + String obj overhead
                sb.append(String.format(Locale.ROOT,
                    "%s,%s,%d,%d,%d,%d,%.4f,%d,%d,%d,%d,%d,%d,%d,%d,%.1f,%d,%d%n",
                    f.id(), f.group(), depth, r.nodesVisited(),
                    ChessAI.ttLookups, ChessAI.ttHits, hitRate,
                    ChessAI.ttAdequateDepth, ChessAI.ttExactReturn,
                    ChessAI.ttLowerTighten, ChessAI.ttUpperTighten,
                    ChessAI.ttBoundCutoff, ChessAI.ttStores, ChessAI.ttOverwrites,
                    ChessAI.ttEntriesPeak, avgKey, ChessAI.ttKeyCharsMax, estKeyBytes));
            }
        }
        Files.writeString(Path.of(args[1]), sb.toString());
        System.out.println("Wrote " + args[1]);
    }
}
"""
    (WORK / "TtProbeDriver.java").write_text(driver)

    classes = WORK / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    cp_compile = f"{ROOT / 'target/classes'}:{ROOT / 'target/test-classes'}"
    subprocess.run(
        [JAVAC, "-cp", cp_compile, "-d", str(classes),
         str(ai_dir / "ChessAI.java"), str(WORK / "TtProbeDriver.java")],
        check=True,
    )
    cp_run = f"{classes}:{ROOT / 'target/classes'}:{ROOT / 'target/test-classes'}"
    subprocess.run([JAVA, "-cp", cp_run, "TtProbeDriver", str(CORPUS), str(OUT)], check=True)

if __name__ == "__main__":
    main()
