
package com.chessengine.rules;

import com.chessengine.board.Board;

public class AttackDetector {

    private static final int[][] KNIGHT_OFFSETS = {
        {-2, -1}, {-2, 1}, {-1, -2}, {-1, 2},
        {1, -2}, {1, 2}, {2, -1}, {2, 1}
    };

    private static final int[][] STRAIGHT = {
        {-1, 0}, {1, 0}, {0, -1}, {0, 1}
    };

    private static final int[][] DIAGONAL = {
        {-1, -1}, {-1, 1}, {1, -1}, {1, 1}
    };

    private boolean inside(int row, int col) {
        return row >= 0 && row < 8 &&
               col >= 0 && col < 8;
    }

    public boolean isSquareAttacked(
            Board board, int row, int col, boolean byWhite) {

        // Pawn attacks: white pawns attack upward.
        char pawn = byWhite ? 'P' : 'p';
        int pawnRow = row + (byWhite ? 1 : -1);
        if (pawnRow >= 0 && pawnRow < 8) {
            int left = col - 1;
            if (left >= 0 && board.getPiece(pawnRow, left) == pawn) return true;
            int right = col + 1;
            if (right < 8 && board.getPiece(pawnRow, right) == pawn) return true;
        }

        char knight = byWhite ? 'N' : 'n';
        for (int[] offset : KNIGHT_OFFSETS) {
            int r = row + offset[0];
            int c = col + offset[1];

            if (inside(r, c) && board.getPiece(r, c) == knight) {
                return true;
            }
        }

        char king = byWhite ? 'K' : 'k';
        for (int dr = -1; dr <= 1; dr++) {
            for (int dc = -1; dc <= 1; dc++) {
                if (dr == 0 && dc == 0) continue;

                int r = row + dr;
                int c = col + dc;

                if (inside(r, c) && board.getPiece(r, c) == king) {
                    return true;
                }
            }
        }

        // Rook and queen attacks
        char rook = byWhite ? 'R' : 'r';
        char queen = byWhite ? 'Q' : 'q';
        if (attackedAlong(board, row, col, STRAIGHT, rook, queen)) {
            return true;
        }

        // Bishop and queen attacks
        char bishop = byWhite ? 'B' : 'b';
        return attackedAlong(board, row, col, DIAGONAL, bishop, queen);
    }

    private boolean attackedAlong(
            Board board, int row, int col,
            int[][] directions, char slider, char queen) {

        for (int[] direction : directions) {
            int dr = direction[0];
            int dc = direction[1];
            int r = row + dr;
            int c = col + dc;

            while (inside(r, c)) {
                char piece = board.getPiece(r, c);

                if (piece != '.') {
                    if (piece == slider || piece == queen) {
                        return true;
                    }
                    break;
                }

                r += dr;
                c += dc;
            }
        }

        return false;
    }

    public boolean isKingInCheck(
            Board board, boolean whiteKing) {

        int kingRow = board.getKingRow(whiteKing);
        int kingCol = board.getKingCol(whiteKing);
        if (kingRow >= 0 && kingCol >= 0) {
            return isSquareAttacked(board, kingRow, kingCol, !whiteKing);
        }

        char king = whiteKing ? 'K' : 'k';
        throw new IllegalStateException(
            "King not found on board: " + king
        );
    }
}
