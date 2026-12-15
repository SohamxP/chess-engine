package com.chessengine.api;

import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SessionIsolationTest {
    @Test void concurrentSearchesAndUndoKeepSeparateSnapshots() throws Exception {
        var service = new ChessGameService();
        var first = service.create(true, 2);
        var second = service.create(true, 2);
        service.humanMove(first.id(), "e2", "e4", null);
        service.humanMove(second.id(), "d2", "d4", null);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> service.aiMove(first.id()));
            var b = pool.submit(() -> service.aiMove(second.id()));
            assertEquals("e2e4", a.get().moveHistory().getFirst().uci());
            var reply = b.get();
            assertEquals("d2d4", reply.moveHistory().getFirst().uci());
            assertEquals(first.fen(), service.undo(first.id()).fen());
            assertEquals(reply, service.get(second.id()));
            assertEquals(second.fen(), service.undo(second.id()).fen());
        }
    }
}
