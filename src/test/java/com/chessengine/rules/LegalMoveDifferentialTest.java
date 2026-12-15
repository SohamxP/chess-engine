package com.chessengine.rules;

import com.chessengine.ai.ChessAI;
import com.chessengine.ai.SearchResult;
import com.chessengine.board.Board;
import com.chessengine.board.Move;
import com.chessengine.game.Game;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegalMoveDifferentialTest {
    private final MoveGenerator pseudo = new MoveGenerator();
    private final ReferenceAttackDetector attacks = new ReferenceAttackDetector();

    // af6c15b reference: each candidate gets a fresh board, including rejected moves.
    private List<Move> reference(Board board, int row, int col) {
        List<Move> result = new ArrayList<>();
        char piece = board.getPiece(row, col);
        boolean white = Character.isUpperCase(piece);
        for (Move move : pseudo.generateMoves(board, row, col)) {
            if (Character.toLowerCase(piece) == 'k' && Math.abs(move.getToCol() - col) == 2) {
                if (attacks.isKingInCheck(board, white)) continue;
                int transit = col + (move.getToCol() > col ? 1 : -1);
                if (attacks.isSquareAttacked(board, row, transit, !white)) continue;
            }
            Board copy = board.copy();
            copy.makeMove(move);
            if (!attacks.isKingInCheck(copy, white)) result.add(move);
        }
        return result;
    }

    @Test void orderedMovesMatchOriginalOnSeededReachablePositions() {
        Random random = new Random(0x02C2026L);
        Game game = new Game();
        for (int i = 0; i < 1000; i++) {
            if (i % 100 == 0 || game.isGameOver()) game = new Game();
            Board board = game.getBoard();
            String key = game.getSearchKey();
            List<Move> expected = new ArrayList<>();
            for (int row = 0; row < 8; row++) {
                for (int col = 0; col < 8; col++) {
                    char piece = board.getPiece(row, col);
                    if (piece == '.' || Character.isUpperCase(piece) != board.isWhiteToMove()) continue;
                    List<Move> moves = reference(board, row, col);
                    assertEquals(moves, game.getLegalMoves(row, col), key);
                    expected.addAll(moves);
                }
            }
            assertEquals(expected, game.getAllLegalMoves(), key);
            assertEquals(key, game.getSearchKey());
            if (!expected.isEmpty()) assertTrue(game.playMove(expected.get(random.nextInt(expected.size()))));
        }
    }

    @Test void simultaneousSearchesAndScansOfSharedRootsMatchSerialResults() throws Exception {
        ChessAI ai = new ChessAI();
        Game[] roots = {new Game(), new Game("r3k2r/8/8/3pP3/8/8/8/R3K2R w KQkq d6 0 12")};
        var start = new CyclicBarrier(4);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 4; i++) {
                Game root = roots[i % 2];
                String key = root.getSearchKey();
                List<Move> moves = root.getAllLegalMoves();
                SearchResult result = ai.search(root, 2);
                tasks.add(pool.submit(() -> {
                    start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    for (int j = 0; j < 5; j++) {
                        assertEquals(moves, root.getAllLegalMoves());
                        assertEquals(result, ai.search(root, 2));
                        assertEquals(key, root.getSearchKey());
                    }
                    return null;
                }));
            }
            for (var task : tasks) task.get();
        }
    }
}
