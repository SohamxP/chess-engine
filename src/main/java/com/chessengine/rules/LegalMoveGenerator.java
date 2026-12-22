package com.chessengine.rules;

import com.chessengine.board.Board;
import com.chessengine.board.Move;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public class LegalMoveGenerator {
    private static final MoveGenerator moveGenerator = new MoveGenerator();
    private static final AttackDetector attackDetector = new AttackDetector();

    public List<Move> generateLegalMoves(Board board, int row, int col) {
        List<Move> legalMoves = new ArrayList<>();
        if (board == null || !moveGenerator.isInsideBoard(row, col)) return legalMoves;
        char piece = board.getPiece(row, col);
        if (piece == '.') return legalMoves;
        appendLegalMoves(board, row, col, piece, kingSafetyTest(board, Character.isUpperCase(piece)), legalMoves);
        return legalMoves;
    }

    /** One scratch board for the entire side, in the original row-major order. */
    public List<Move> generateAllLegalMoves(Board board) {
        List<Move> result = new ArrayList<>();
        boolean white = board.isWhiteToMove();
        Predicate<Move> safe = kingSafetyTest(board, white);
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                char piece = board.getPiece(row, col);
                if (piece != '.' && Character.isUpperCase(piece) == white) {
                    appendLegalMoves(board, row, col, piece, safe, result);
                }
            }
        }
        return List.copyOf(result);
    }

    private Predicate<Move> kingSafetyTest(Board board, boolean white) {
        return board.candidateTest(candidate -> !attackDetector.isKingInCheck(candidate, white));
    }

    private void appendLegalMoves(Board board, int row, int col, char piece,
                                  Predicate<Move> safe, List<Move> legalMoves) {
        for (Move move : moveGenerator.generateMoves(board, row, col)) {
            if (Character.toLowerCase(piece) == 'k'
                    && Math.abs(move.getToCol() - col) == 2) {
                boolean white = Character.isUpperCase(piece);
                // Castling is illegal out of check or through an attacked transit square.
                if (attackDetector.isKingInCheck(board, white)) continue;
                int transitCol = col + (move.getToCol() > col ? 1 : -1);
                if (attackDetector.isSquareAttacked(board, row, transitCol, !white)) continue;
            }
            if (safe.test(move)) legalMoves.add(move);
        }
    }

    public boolean isLegalMove(Board board, Move move) {
        if (board == null || move == null
                || !moveGenerator.isInsideBoard(move.getFromRow(), move.getFromCol())
                || !moveGenerator.isInsideBoard(move.getToRow(), move.getToCol())) return false;
        char piece = board.getPiece(move.getFromRow(), move.getFromCol());
        if (piece == '.') return false;
        boolean isPromotion = Character.toLowerCase(piece) == 'p'
                && (move.getToRow() == 0 || move.getToRow() == 7);
        char desiredPromotion = move.getPromotion();
        if (isPromotion && desiredPromotion == '\0') desiredPromotion = 'Q';
        if (!isPromotion && desiredPromotion != '\0') return false;
        for (Move candidate : generateLegalMoves(board, move.getFromRow(), move.getFromCol())) {
            if (candidate.getToRow() == move.getToRow()
                    && candidate.getToCol() == move.getToCol()
                    && candidate.getPromotion() == desiredPromotion) return true;
        }
        return false;
    }
}
