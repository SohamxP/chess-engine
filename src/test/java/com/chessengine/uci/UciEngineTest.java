package com.chessengine.uci;

import java.io.BufferedReader;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UciEngineTest {
    private static List<String> runSession(String... commands) throws Exception {
        String input = String.join("\n", commands) + "\n";
        StringWriter sw = new StringWriter();
        UciEngine engine = new UciEngine(
            new BufferedReader(new StringReader(input)),
            new PrintWriter(sw, true)
        );
        engine.run();
        List<String> lines = new ArrayList<>();
        for (String line : sw.toString().split("\\R")) {
            if (!line.isBlank()) lines.add(line);
        }
        return lines;
    }

    @Test void handshakeAndOptionsRespondCorrectly() throws Exception {
        List<String> out = runSession(
            "uci",
            "setoption name Hash value 8",
            "setoption name Threads value 2",
            "isready",
            "ucinewgame",
            "quit"
        );
        assertTrue(out.contains("uciok"));
        assertTrue(out.contains("readyok"));
        assertTrue(out.stream().anyMatch(l -> l.startsWith("id name PlySense")));
        assertTrue(out.stream().anyMatch(l -> l.contains("option name Hash")));
    }

    @Test void searchesStartposAndMateInOneViaUci() throws Exception {
        List<String> out = runSession(
            "uci",
            "position fen 6k1/5ppp/8/8/8/8/5PPP/4R1K1 w - - 0 24",
            "go depth 3",
            "position startpos moves e2e4 e7e5 g1f3 b8c6",
            "go nodes 5000",
            "quit"
        );
        assertTrue(out.stream().anyMatch(l -> l.contains("score mate 1")), "Expected mate in 1 score");
        assertTrue(out.stream().anyMatch(l -> l.equals("bestmove e1e8")), "Expected Re8#");
        long bestmoves = out.stream().filter(l -> l.startsWith("bestmove ")).count();
        assertEquals(2, bestmoves);
    }
}
