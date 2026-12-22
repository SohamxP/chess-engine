import com.chessengine.engine.BitMove;
import com.chessengine.engine.BitboardEvaluator;
import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearch;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TranspositionTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Automated paired-opening tournament harness for ablation and evaluation matches.
 * Plays every opening twice with reversed colors, records W/D/L, illegal moves,
 * crashes, raw PGN, JSON results, and relative Elo with 95% confidence interval.
 *
 * <p>Relative Elo reflects ONLY local matches between PlySense configurations;
 * it is NOT an absolute FIDE or Chess.com rating.
 */
public final class TournamentHarness {
    public record PlayerSpec(String name, SearchConfig config, BitboardEvaluator evaluator, int ttMiB) { }
    public record Opening(String name, String[] moves) { }
    public record MatchResult(String matchName, String mode, long budget, int games,
                              int winsA, int draws, int lossesA, int illegalMoves, int crashes,
                              double scoreA, double eloDiff, double eloCi95, String verdict,
                              long totalNodesA, long totalNodesB) { }

    public static final List<Opening> OPENINGS = List.of(
        new Opening("Ruy Lopez", new String[]{"e2e4", "e7e5", "g1f3", "b8c6", "f1b5"}),
        new Opening("Italian", new String[]{"e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5"}),
        new Opening("Sicilian Najdorf", new String[]{"e2e4", "c7c5", "g1f3", "d7d6", "d2d4", "c5d4", "f3d4", "g8f6", "b1c3", "a7a6"}),
        new Opening("Sicilian Dragon", new String[]{"e2e4", "c7c5", "g1f3", "d7d6", "d2d4", "c5d4", "f3d4", "g8f6", "b1c3", "g7g6"}),
        new Opening("French Advance", new String[]{"e2e4", "e7e6", "d2d4", "d7d5", "e4e5", "c7c5"}),
        new Opening("Caro-Kann", new String[]{"e2e4", "c7c6", "d2d4", "d7d5", "b1c3", "d5e4"}),
        new Opening("QGD", new String[]{"d2d4", "d7d5", "c2c4", "e7e6", "b1c3", "g8f6"}),
        new Opening("Slav", new String[]{"d2d4", "d7d5", "c2c4", "c7c6", "g1f3", "g8f6"}),
        new Opening("Kings Indian", new String[]{"d2d4", "g8f6", "c2c4", "g7g6", "b1c3", "f8g7"}),
        new Opening("Nimzo-Indian", new String[]{"d2d4", "g8f6", "c2c4", "e7e6", "b1c3", "f8b4"}),
        new Opening("English", new String[]{"c2c4", "e7e5", "b1c3", "g8f6", "g2g3"}),
        new Opening("Reti", new String[]{"g1f3", "d7d5", "c2c4", "e7e6", "g2g3"}),
        new Opening("Scandinavian", new String[]{"e2e4", "d7d5", "e4d5", "d8d5", "b1c3", "d5a5"}),
        new Opening("Pirc", new String[]{"e2e4", "d7d6", "d2d4", "g8f6", "b1c3", "g7g6"}),
        new Opening("Scotch", new String[]{"e2e4", "e7e5", "g1f3", "b8c6", "d2d4", "e5d4"}),
        new Opening("Petroff", new String[]{"e2e4", "e7e5", "g1f3", "g8f6", "f3e5", "d7d6"}),
        new Opening("Grunfeld", new String[]{"d2d4", "g8f6", "c2c4", "g7g6", "b1c3", "d7d5"}),
        new Opening("Dutch", new String[]{"d2d4", "f7f5", "g2g3", "g8f6", "f1g2"}),
        new Opening("London", new String[]{"d2d4", "d7d5", "g1f3", "g8f6", "c1f4"}),
        new Opening("Philidor", new String[]{"e2e4", "e7e5", "g1f3", "d7d6", "d2d4"})
    );

    public static MatchResult playMatch(String matchName, PlayerSpec playerA, PlayerSpec playerB,
                                        String mode, long budget, List<Opening> openings,
                                        Path pgnOut) throws Exception {
        int winsA = 0, draws = 0, lossesA = 0, illegal = 0, crashes = 0;
        long nodesA = 0, nodesB = 0;
        StringBuilder pgn = new StringBuilder();
        int[] buf = new int[BitboardPosition.MAX_MOVES];

        TranspositionTable ttA = new TranspositionTable(playerA.ttMiB());
        TranspositionTable ttB = new TranspositionTable(playerB.ttMiB());
        BitboardSearch engineA = new BitboardSearch(playerA.config(), playerA.evaluator(), ttA);
        BitboardSearch engineB = new BitboardSearch(playerB.config(), playerB.evaluator(), ttB);

        int gameNum = 0;
        for (Opening op : openings) {
            for (int swap = 0; swap < 2; swap++) {
                gameNum++;
                boolean aIsWhite = (swap == 0);
                BitboardPosition pos = BitboardPosition.startPosition();
                ttA.clear();
                ttB.clear();
                List<String> uciMoves = new ArrayList<>();

                for (String m : op.moves()) {
                    int mv = pos.findLegalMove(m);
                    if (mv == 0 || !pos.makeMove(mv)) throw new AssertionError("Bad opening: " + op.name() + " " + m);
                    uciMoves.add(m);
                }

                String result = "1/2-1/2";
                String reason = "max_ply";
                int maxPlies = 180;
                for (int ply = 0; ply < maxPlies; ply++) {
                    int legalCount = pos.generateLegal(buf, 0);
                    if (legalCount == 0) {
                        if (pos.isInCheck()) {
                            result = pos.whiteToMove ? "0-1" : "1-0";
                            reason = "checkmate";
                        } else {
                            result = "1/2-1/2";
                            reason = "stalemate";
                        }
                        break;
                    }
                    if (pos.isInsufficientMaterial()) { reason = "insufficient_material"; break; }
                    if (pos.halfmoveClock >= 100) { reason = "50_move"; break; }
                    if (pos.repetitionCount() >= 3) { reason = "repetition"; break; }

                    boolean aTurn = (pos.whiteToMove == aIsWhite);
                    BitboardSearch eng = aTurn ? engineA : engineB;
                    SearchLimits lim = mode.equals("nodes")
                        ? SearchLimits.fixedNodes(budget)
                        : SearchLimits.timed(budget);
                    try {
                        BitboardSearchResult sr = eng.search(pos.copy(), lim);
                        if (aTurn) nodesA += sr.nodes(); else nodesB += sr.nodes();
                        int mv = pos.findLegalMove(sr.bestMoveUci());
                        if (mv == 0 || !pos.makeMove(mv)) {
                            illegal++;
                            result = pos.whiteToMove ? "0-1" : "1-0";
                            reason = "illegal_move";
                            break;
                        }
                        uciMoves.add(sr.bestMoveUci());
                    } catch (Throwable t) {
                        crashes++;
                        result = pos.whiteToMove ? "0-1" : "1-0";
                        reason = "crash";
                        break;
                    }
                }

                if (result.equals("1-0")) {
                    if (aIsWhite) winsA++; else lossesA++;
                } else if (result.equals("0-1")) {
                    if (aIsWhite) lossesA++; else winsA++;
                } else {
                    draws++;
                }

                pgn.append(String.format(Locale.ROOT,
                    "[Event \"%s\"]%n[Site \"Local PlySense Tournament\"]%n[Date \"%s\"]%n[Round \"%d\"]%n[White \"%s\"]%n[Black \"%s\"]%n[Opening \"%s\"]%n[Termination \"%s\"]%n[Result \"%s\"]%n%n%s %s%n%n",
                    matchName, LocalDate.now(), gameNum,
                    aIsWhite ? playerA.name() : playerB.name(),
                    aIsWhite ? playerB.name() : playerA.name(),
                    op.name(), reason, result, String.join(" ", uciMoves), result));
            }
        }
        Files.writeString(pgnOut, pgn.toString());

        int total = winsA + draws + lossesA;
        double score = (winsA + 0.5 * draws) / total;
        double clamped = Math.max(0.005, Math.min(0.995, score));
        double elo = -400.0 * Math.log10(1.0 / clamped - 1.0);
        double se = Math.sqrt(Math.max(1e-6, clamped * (1.0 - clamped) / total));
        double eloHigh = -400.0 * Math.log10(1.0 / Math.min(0.999, clamped + 1.96 * se) - 1.0);
        double eloLow = -400.0 * Math.log10(1.0 / Math.max(0.001, clamped - 1.96 * se) - 1.0);
        double ci95 = (eloHigh - eloLow) / 2.0;
        String verdict = (eloLow > 0) ? "A_STRONGER_SIG" : (eloHigh < 0) ? "B_STRONGER_SIG" : "INCONCLUSIVE";

        return new MatchResult(matchName, mode, budget, total, winsA, draws, lossesA,
            illegal, crashes, score, elo, ci95, verdict, nodesA, nodesB);
    }

    public static void main(String[] args) throws Exception {
        Path outDir = Path.of(args[0]);
        Files.createDirectories(outDir);

        PlayerSpec full = new PlayerSpec("FULL", SearchConfig.FULL, BitboardEvaluator.BASELINE, 8);
        PlayerSpec cons = new PlayerSpec("CONSERVATIVE", SearchConfig.CONSERVATIVE, BitboardEvaluator.BASELINE, 8);
        PlayerSpec noLmrNmp = new PlayerSpec("NO_LMR_NMP", SearchConfig.FULL.withLMR(false).withNMP(false), BitboardEvaluator.BASELINE, 8);
        PlayerSpec plainAb = new PlayerSpec("PLAIN_AB", SearchConfig.PLAIN_AB, BitboardEvaluator.BASELINE, 1);

        List<MatchResult> results = List.of(
            playMatch("FULL_vs_CONSERVATIVE_time15ms", full, cons, "time", 15, OPENINGS, outDir.resolve("full_vs_conservative_15ms.pgn")),
            playMatch("FULL_vs_NO_LMR_NMP_time15ms", full, noLmrNmp, "time", 15, OPENINGS, outDir.resolve("full_vs_no_lmr_nmp_15ms.pgn")),
            playMatch("FULL_vs_CONSERVATIVE_nodes20k", full, cons, "nodes", 20_000, OPENINGS, outDir.resolve("full_vs_conservative_20k.pgn")),
            playMatch("FULL_vs_PLAIN_AB_time10ms", full, plainAb, "time", 10, OPENINGS, outDir.resolve("full_vs_plain_ab_10ms.pgn"))
        );

        StringBuilder json = new StringBuilder();
        json.append("{\n  \"note\": \"Relative Elo between local PlySense configs only (20 paired openings = 40 games/match). NOT FIDE/Chess.com ratings.\",\n  \"matches\": [\n");
        for (int i = 0; i < results.size(); i++) {
            MatchResult r = results.get(i);
            String line = String.format(Locale.ROOT,
                "    {\"match\":\"%s\",\"mode\":\"%s\",\"budget\":%d,\"games\":%d,\"W\":%d,\"D\":%d,\"L\":%d,\"illegal\":%d,\"crashes\":%d,\"score_pct\":%.1f,\"rel_elo\":%.1f,\"ci95\":%.1f,\"verdict\":\"%s\",\"nodes_a\":%d,\"nodes_b\":%d}%s%n",
                r.matchName(), r.mode(), r.budget(), r.games(), r.winsA(), r.draws(), r.lossesA(),
                r.illegalMoves(), r.crashes(), r.scoreA() * 100.0, r.eloDiff(), r.eloCi95(),
                r.verdict(), r.totalNodesA(), r.totalNodesB(), i + 1 < results.size() ? "," : "");
            json.append(line);
            System.out.printf(Locale.ROOT, "%s: W/D/L=%d/%d/%d (%.1f%%) Elo=%.1f +/- %.1f [%s] illegal=%d crash=%d%n",
                r.matchName(), r.winsA(), r.draws(), r.lossesA(), r.scoreA() * 100.0,
                r.eloDiff(), r.eloCi95(), r.verdict(), r.illegalMoves(), r.crashes());
        }
        json.append("  ]\n}\n");
        Files.writeString(outDir.resolve("matches.json"), json.toString());
    }
}
