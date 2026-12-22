package com.chessengine.uci;

import com.chessengine.engine.BitMove;
import com.chessengine.engine.BitboardEvaluator;
import com.chessengine.engine.BitboardPosition;
import com.chessengine.engine.BitboardSearch;
import com.chessengine.engine.BitboardSearchResult;
import com.chessengine.engine.ParallelSearch;
import com.chessengine.engine.SearchConfig;
import com.chessengine.engine.SearchLimits;
import com.chessengine.engine.TranspositionTable;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Universal Chess Interface (UCI) front-end for the custom PlySense bitboard engine.
 * Supports {@code uci}, {@code isready}, {@code setoption}, {@code ucinewgame},
 * {@code position}, {@code go}, {@code stop}, and {@code quit}.
 */
public final class UciEngine {
    public static final String ENGINE_NAME = "PlySense Java Engine";
    public static final String ENGINE_AUTHOR = "Soham Panchal";

    private final BufferedReader in;
    private final PrintWriter out;

    private int hashMiB = 16;
    private int threads = 1;
    private boolean useLmr = true;
    private boolean useNmp = true;
    private boolean useCheckExt = true;
    private boolean useQSee = true;
    private BitboardEvaluator evaluator = com.chessengine.engine.TaperedEvaluator.INSTANCE;

    private TranspositionTable tt;
    private ParallelSearch parallelSearch;
    private BitboardPosition position = BitboardPosition.startPosition();

    private volatile Thread searchThread;
    private volatile AtomicBoolean currentStop;

    public UciEngine(BufferedReader in, PrintWriter out) {
        this.in = in;
        this.out = out;
        rebuildEngine();
    }

    public void setEvaluator(BitboardEvaluator evaluator) {
        this.evaluator = evaluator;
        rebuildEngine();
    }

    private void rebuildEngine() {
        stopSearch();
        if (parallelSearch != null) parallelSearch.close();
        SearchConfig cfg = new SearchConfig(
            true, true, true, true, true, false,
            useLmr, useNmp, useCheckExt, useQSee, 8
        );
        tt = new TranspositionTable(hashMiB);
        parallelSearch = new ParallelSearch(threads, cfg, evaluator, tt);
    }

    public void run() throws IOException {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (!handleCommand(line.trim())) break;
            }
        } finally {
            stopSearch();
            if (parallelSearch != null) parallelSearch.close();
        }
    }

    /** Exposed for deterministic unit testing. Returns false on {@code quit}. */
    public boolean handleCommand(String line) {
        if (line.isEmpty()) return true;
        String[] tokens = line.split("\\s+");
        String cmd = tokens[0];
        switch (cmd) {
            case "uci" -> {
                send("id name " + ENGINE_NAME);
                send("id author " + ENGINE_AUTHOR);
                send("option name Hash type spin default 16 min 1 max 256");
                send("option name Threads type spin default 1 min 1 max " + ParallelSearch.MAX_THREADS);
                send("option name UseLMR type check default true");
                send("option name UseNMP type check default true");
                send("option name UseCheckExtension type check default true");
                send("option name UseQSeePruning type check default true");
                send("option name EvalMode type combo default tapered var tapered var baseline");
                send("uciok");
            }
            case "isready" -> send("readyok");
            case "ucinewgame" -> {
                stopSearch();
                tt.clear();
                position = BitboardPosition.startPosition();
            }
            case "setoption" -> handleSetOption(tokens);
            case "position" -> handlePosition(tokens);
            case "go" -> handleGo(tokens);
            case "stop" -> stopSearch();
            case "quit" -> {
                stopSearch();
                return false;
            }
            default -> {
                // Ignore unknown commands per UCI specification
            }
        }
        return true;
    }

    private void handleSetOption(String[] tokens) {
        String name = null;
        String value = null;
        for (int i = 1; i < tokens.length; i++) {
            if (tokens[i].equals("name") && i + 1 < tokens.length) {
                StringBuilder sb = new StringBuilder();
                i++;
                while (i < tokens.length && !tokens[i].equals("value")) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(tokens[i++]);
                }
                name = sb.toString();
                if (i < tokens.length && tokens[i].equals("value") && i + 1 < tokens.length) {
                    value = tokens[i + 1];
                }
                break;
            }
        }
        if (name == null || value == null) return;
        switch (name.toLowerCase()) {
            case "hash" -> hashMiB = clamp(Integer.parseInt(value), 1, 256);
            case "threads" -> threads = clamp(Integer.parseInt(value), 1, ParallelSearch.MAX_THREADS);
            case "uselmr" -> useLmr = Boolean.parseBoolean(value);
            case "usenmp" -> useNmp = Boolean.parseBoolean(value);
            case "usecheckextension" -> useCheckExt = Boolean.parseBoolean(value);
            case "useqseepruning" -> useQSee = Boolean.parseBoolean(value);
            case "evalmode" -> evaluator = value.equalsIgnoreCase("baseline")
                ? BitboardEvaluator.BASELINE : com.chessengine.engine.TaperedEvaluator.INSTANCE;
            default -> { return; }
        }
        rebuildEngine();
    }

    private void handlePosition(String[] tokens) {
        if (tokens.length < 2) return;
        int idx = 1;
        BitboardPosition pos;
        if (tokens[idx].equals("startpos")) {
            pos = BitboardPosition.startPosition();
            idx++;
        } else if (tokens[idx].equals("fen")) {
            StringBuilder fen = new StringBuilder();
            idx++;
            int fields = 0;
            while (idx < tokens.length && !tokens[idx].equals("moves") && fields < 6) {
                if (fen.length() > 0) fen.append(' ');
                fen.append(tokens[idx++]);
                fields++;
            }
            pos = BitboardPosition.fromFen(fen.toString());
        } else {
            return;
        }
        if (idx < tokens.length && tokens[idx].equals("moves")) {
            idx++;
            while (idx < tokens.length) {
                int move = pos.findLegalMove(tokens[idx++]);
                if (move == 0 || !pos.makeMove(move)) break;
            }
        }
        this.position = pos;
    }

    private void handleGo(String[] tokens) {
        stopSearch();
        int depth = 64;
        long nodes = 0L;
        long movetime = 0L;
        long wtime = 0L, btime = 0L, winc = 0L, binc = 0L;
        int movestogo = 0;
        boolean infinite = false;

        for (int i = 1; i < tokens.length; i++) {
            switch (tokens[i]) {
                case "depth" -> depth = Integer.parseInt(tokens[++i]);
                case "nodes" -> nodes = Long.parseLong(tokens[++i]);
                case "movetime" -> movetime = Long.parseLong(tokens[++i]);
                case "wtime" -> wtime = Long.parseLong(tokens[++i]);
                case "btime" -> btime = Long.parseLong(tokens[++i]);
                case "winc" -> winc = Long.parseLong(tokens[++i]);
                case "binc" -> binc = Long.parseLong(tokens[++i]);
                case "movestogo" -> movestogo = Integer.parseInt(tokens[++i]);
                case "infinite" -> infinite = true;
                default -> { }
            }
        }

        if (!infinite && movetime == 0L && nodes == 0L) {
            long myTime = position.whiteToMove ? wtime : btime;
            long myInc = position.whiteToMove ? winc : binc;
            if (myTime > 0L) {
                int div = movestogo > 0 ? Math.max(1, movestogo) : 25;
                movetime = Math.max(5L, myTime / div + myInc / 2 - 10L);
            } else if (depth == 64) {
                depth = 4; // sensible fallback if bare `go` is sent
            }
        }

        AtomicBoolean stop = new AtomicBoolean(false);
        this.currentStop = stop;
        SearchLimits limits = new SearchLimits(depth, nodes, movetime, stop);
        BitboardPosition snapshot = position.copy();

        Thread t = new Thread(() -> {
            BitboardSearchResult res;
            if (threads == 1) {
                SearchConfig cfg = new SearchConfig(
                    true, true, true, true, true, false,
                    useLmr, useNmp, useCheckExt, useQSee, 8
                );
                BitboardSearch single = new BitboardSearch(cfg, evaluator, tt);
                res = single.search(snapshot, limits, this::emitInfo);
            } else {
                res = parallelSearch.search(snapshot, limits);
                emitInfo(res);
            }
            send("bestmove " + res.bestMoveUci());
        }, "plysense-uci-search");
        t.setDaemon(true);
        this.searchThread = t;
        t.start();
    }

    private void emitInfo(BitboardSearchResult r) {
        String scoreStr;
        if (Math.abs(r.scoreCp()) >= TranspositionTable.MATE_THRESHOLD) {
            int plies = TranspositionTable.MATE_SCORE - Math.abs(r.scoreCp());
            int mateMoves = (plies + 1) / 2;
            scoreStr = "mate " + (r.scoreCp() > 0 ? mateMoves : -mateMoves);
        } else {
            scoreStr = "cp " + r.scoreCp();
        }
        long ms = Math.max(1L, r.elapsedNanos() / 1_000_000L);
        send("info depth " + r.depth()
            + " seldepth " + r.selDepth()
            + " score " + scoreStr
            + " nodes " + r.nodes()
            + " nps " + (long) r.nps()
            + " time " + ms
            + " pv " + r.pvUci());
    }

    private void stopSearch() {
        AtomicBoolean stop = currentStop;
        if (stop != null) stop.set(true);
        Thread t = searchThread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(5_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            searchThread = null;
        }
    }

    private synchronized void send(String msg) {
        out.println(msg);
        out.flush();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public static void main(String[] args) throws IOException {
        new UciEngine(
            new BufferedReader(new InputStreamReader(System.in)),
            new PrintWriter(System.out, true)
        ).run();
    }
}
