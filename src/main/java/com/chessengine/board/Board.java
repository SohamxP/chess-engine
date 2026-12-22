package com.chessengine.board;

import java.util.function.Predicate;

public class Board {
    private final char[][] squares;
    private boolean whiteToMove;
    private boolean whiteKingSide, whiteQueenSide, blackKingSide, blackQueenSide;
    private int enPassantRow, enPassantCol;
    private int halfmoveClock, fullmoveNumber;
    private int whiteKingRow = -1, whiteKingCol = -1;
    private int blackKingRow = -1, blackKingCol = -1;
    private long zobristHash;

    public Board() {
        this(new String[]{"rnbqkbnr", "pppppppp", "........", "........",
                          "........", "........", "PPPPPPPP", "RNBQKBNR"},
             true, true, true, true, true, -1, -1, 0, 1);
    }

    private Board(String[] rows, boolean whiteToMove,
            boolean whiteKingSide, boolean whiteQueenSide,
            boolean blackKingSide, boolean blackQueenSide,
            int enPassantRow, int enPassantCol,
            int halfmoveClock, int fullmoveNumber) {
        this.squares = new char[8][8];
        for (int r = 0; r < 8; r++) this.squares[r] = rows[r].toCharArray();
        this.whiteToMove = whiteToMove;
        this.whiteKingSide = whiteKingSide;
        this.whiteQueenSide = whiteQueenSide;
        this.blackKingSide = blackKingSide;
        this.blackQueenSide = blackQueenSide;
        this.enPassantRow = enPassantRow;
        this.enPassantCol = enPassantCol;
        this.halfmoveClock = halfmoveClock;
        this.fullmoveNumber = fullmoveNumber;
        recomputeDerived();
    }

    public static Board fromPosition(char[][] position) {
        if (position == null || position.length != 8) {
            throw new IllegalArgumentException("Board must have exactly 8 rows");
        }
        String[] rows = new String[8];
        for (int r = 0; r < 8; r++) {
            if (position[r] == null || position[r].length != 8) {
                throw new IllegalArgumentException("Each board row must have exactly 8 columns");
            }
            rows[r] = new String(position[r]);
        }
        return new Board(rows, true, false, false, false, false, -1, -1, 0, 1);
    }

    void setFenState(boolean activeWhite, String castling, int epRow, int epCol,
                     int halfmove, int fullmove) {
        whiteToMove = activeWhite;
        whiteKingSide = castling.contains("K");
        whiteQueenSide = castling.contains("Q");
        blackKingSide = castling.contains("k");
        blackQueenSide = castling.contains("q");
        enPassantRow = epRow;
        enPassantCol = epCol;
        halfmoveClock = halfmove;
        fullmoveNumber = fullmove;
        recomputeDerived();
    }

    private void recomputeDerived() {
        whiteKingRow = -1;
        whiteKingCol = -1;
        blackKingRow = -1;
        blackKingCol = -1;
        long h = 0L;
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                char p = squares[r][c];
                if (p == '.') continue;
                h ^= Zobrist.pieceKey(p, r, c);
                if (p == 'K') { whiteKingRow = r; whiteKingCol = c; }
                else if (p == 'k') { blackKingRow = r; blackKingCol = c; }
            }
        }
        if (!whiteToMove) h ^= Zobrist.SIDE_TO_MOVE;
        h ^= Zobrist.CASTLING[Zobrist.castlingMask(whiteKingSide, whiteQueenSide, blackKingSide, blackQueenSide)];
        if (enPassantRow >= 0 && enPassantCol >= 0) h ^= Zobrist.EP_FILE[enPassantCol];
        this.zobristHash = h;
    }

    public char getPiece(int row, int col) { return squares[row][col]; }
    public boolean isWhiteToMove() { return whiteToMove; }
    public boolean canCastleKingSide(boolean white) { return white ? whiteKingSide : blackKingSide; }
    public boolean canCastleQueenSide(boolean white) { return white ? whiteQueenSide : blackQueenSide; }
    public int getEnPassantRow() { return enPassantRow; }
    public int getEnPassantCol() { return enPassantCol; }
    public int getHalfmoveClock() { return halfmoveClock; }
    public int getFullmoveNumber() { return fullmoveNumber; }
    public int getKingRow(boolean white) { return white ? whiteKingRow : blackKingRow; }
    public int getKingCol(boolean white) { return white ? whiteKingCol : blackKingCol; }
    public long getZobristHash() { return zobristHash; }
    public int getCastlingMask() {
        return Zobrist.castlingMask(whiteKingSide, whiteQueenSide, blackKingSide, blackQueenSide);
    }

    /** Applies a move without checking its legality. Game validates moves first. */
    public void makeMove(Move move) {
        int fr = move.getFromRow(), fc = move.getFromCol();
        int tr = move.getToRow(), tc = move.getToCol();
        char piece = squares[fr][fc];
        char captured = squares[tr][tc];
        boolean white = piece <= 'Z';
        boolean pawn = piece == 'P' || piece == 'p';
        boolean king = piece == 'K' || piece == 'k';
        boolean rook = piece == 'R' || piece == 'r';
        boolean enPassant = pawn && fc != tc && captured == '.'
                && tr == enPassantRow && tc == enPassantCol;

        long h = zobristHash;
        int oldCastle = getCastlingMask();
        if (enPassantRow >= 0 && enPassantCol >= 0) h ^= Zobrist.EP_FILE[enPassantCol];

        // A pawn capture en passant removes the pawn on its original rank.
        if (enPassant) {
            captured = squares[fr][tc];
            h ^= Zobrist.pieceKey(captured, fr, tc);
            squares[fr][tc] = '.';
        } else if (captured != '.') {
            h ^= Zobrist.pieceKey(captured, tr, tc);
        }

        // Update rights for kings/rooks moved and original-square rooks captured.
        if (king) {
            if (white) { whiteKingSide = false; whiteQueenSide = false; whiteKingRow = tr; whiteKingCol = tc; }
            else { blackKingSide = false; blackQueenSide = false; blackKingRow = tr; blackKingCol = tc; }
        }
        if (rook) revokeRookRight(fr, fc);
        if ((captured == 'R' || captured == 'r') && !enPassant) revokeRookRight(tr, tc);

        h ^= Zobrist.pieceKey(piece, fr, fc);
        squares[tr][tc] = piece;
        squares[fr][fc] = '.';

        // Move the rook as part of castling.
        if (king && fr == tr && fc == 4 && Math.abs(tc - fc) == 2) {
            if (tc == 6) {
                char castledRook = squares[fr][7];
                h ^= Zobrist.pieceKey(castledRook, fr, 7) ^ Zobrist.pieceKey(castledRook, fr, 5);
                squares[fr][5] = castledRook;
                squares[fr][7] = '.';
            } else if (tc == 2) {
                char castledRook = squares[fr][0];
                h ^= Zobrist.pieceKey(castledRook, fr, 0) ^ Zobrist.pieceKey(castledRook, fr, 3);
                squares[fr][3] = castledRook;
                squares[fr][0] = '.';
            }
        }

        char placed = piece;
        if (pawn && (tr == 0 || tr == 7)) {
            char promotion = move.getPromotion() == '\0' ? 'Q' : move.getPromotion();
            placed = white ? promotion : Character.toLowerCase(promotion);
            squares[tr][tc] = placed;
        }
        h ^= Zobrist.pieceKey(placed, tr, tc);

        enPassantRow = -1;
        enPassantCol = -1;
        if (pawn && fc == tc && Math.abs(tr - fr) == 2) {
            enPassantRow = (fr + tr) / 2;
            enPassantCol = fc;
            h ^= Zobrist.EP_FILE[fc];
        }
        int newCastle = getCastlingMask();
        if (newCastle != oldCastle) h ^= Zobrist.CASTLING[oldCastle] ^ Zobrist.CASTLING[newCastle];

        halfmoveClock = (pawn || captured != '.') ? 0 : halfmoveClock + 1;
        if (!white) fullmoveNumber++;
        whiteToMove = !white;
        zobristHash = h ^ Zobrist.SIDE_TO_MOVE;
    }

    private void revokeRookRight(int row, int col) {
        if (row == 7 && col == 0) whiteQueenSide = false;
        else if (row == 7 && col == 7) whiteKingSide = false;
        else if (row == 0 && col == 0) blackQueenSide = false;
        else if (row == 0 && col == 7) blackKingSide = false;
    }

    public Board copy() {
        return new Board(this);
    }

    private Board(Board source) {
        squares = new char[8][];
        for (int r = 0; r < 8; r++) squares[r] = source.squares[r].clone();
        copyState(source);
    }

    private void copyState(Board source) {
        whiteToMove = source.whiteToMove;
        whiteKingSide = source.whiteKingSide;
        whiteQueenSide = source.whiteQueenSide;
        blackKingSide = source.blackKingSide;
        blackQueenSide = source.blackQueenSide;
        enPassantRow = source.enPassantRow;
        enPassantCol = source.enPassantCol;
        halfmoveClock = source.halfmoveClock;
        fullmoveNumber = source.fullmoveNumber;
        whiteKingRow = source.whiteKingRow;
        whiteKingCol = source.whiteKingCol;
        blackKingRow = source.blackKingRow;
        blackKingCol = source.blackKingCol;
        zobristHash = source.zobristHash;
    }

    /**
     * One scan of a fixed source position. The predicate may inspect the temporary
     * board only during the call. Keep each simulation local to its caller.
     */
    public Predicate<Move> candidateTest(Predicate<Board> check) {
        Board scratch = copy();
        return move -> {
            int from = move.getFromRow();
            int to = move.getToRow();
            try {
                scratch.makeMove(move);
                return check.test(scratch);
            } finally {
                // Even the castling rook and en passant victim are on these ranks.
                System.arraycopy(squares[from], 0, scratch.squares[from], 0, 8);
                if (to != from) System.arraycopy(squares[to], 0, scratch.squares[to], 0, 8);
                scratch.copyState(this);
            }
        };
    }

    public String toFen() {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < 8; r++) {
            if (r > 0) sb.append('/');
            int empty = 0;
            for (int c = 0; c < 8; c++) {
                char p = squares[r][c];
                if (p == '.') empty++;
                else {
                    if (empty > 0) { sb.append(empty); empty = 0; }
                    sb.append(p);
                }
            }
            if (empty > 0) sb.append(empty);
        }
        sb.append(whiteToMove ? " w " : " b ");
        String rights = (whiteKingSide ? "K" : "") + (whiteQueenSide ? "Q" : "")
                + (blackKingSide ? "k" : "") + (blackQueenSide ? "q" : "");
        sb.append(rights.isEmpty() ? "-" : rights).append(' ');
        if (enPassantRow == -1) sb.append('-');
        else sb.append((char)('a' + enPassantCol)).append((char)('8' - enPassantRow));
        return sb.append(' ').append(halfmoveClock).append(' ').append(fullmoveNumber).toString();
    }

    public void printBoard() {
        for (int row = 0; row < 8; row++) {
            System.out.print((8 - row) + " ");
            for (int col = 0; col < 8; col++) System.out.print(squares[row][col] + " ");
            System.out.println();
        }
        System.out.println("  a b c d e f g h");
    }
}
