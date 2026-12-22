package com.chessengine.engine;

import com.chessengine.board.Board;
import com.chessengine.board.FenParser;
import com.chessengine.board.Zobrist;
import java.util.Arrays;

/**
 * 64-bit bitboard representation with incremental Zobrist hashing, primitive
 * undo stack, reversible make/unmake, and allocation-free move generation.
 *
 * <p>Piece indices match {@link Zobrist}: 0..5 = P,N,B,R,Q,K; 6..11 = p,n,b,r,q,k.
 * Square index: {@code (row << 3) | col} with {@code 0 = a8}, {@code 63 = h1}.
 */
public final class BitboardPosition {
    public static final int MAX_PLY = 512;
    public static final int MAX_MOVES = 256;

    public static final int WP = 0, WN = 1, WB = 2, WR = 3, WQ = 4, WK = 5;
    public static final int BP = 6, BN = 7, BB = 8, BR = 9, BQ = 10, BK = 11;

    private static final char[] PIECE_CHARS = {
        'P', 'N', 'B', 'R', 'Q', 'K', 'p', 'n', 'b', 'r', 'q', 'k'
    };

    private static final int[] CASTLE_MASK = new int[64];
    static {
        Arrays.fill(CASTLE_MASK, 15);
        CASTLE_MASK[0]  = 15 & ~8; // a8 -> black Q-side
        CASTLE_MASK[4]  = 15 & ~12; // e8 -> black K+Q
        CASTLE_MASK[7]  = 15 & ~4; // h8 -> black K-side
        CASTLE_MASK[56] = 15 & ~2; // a1 -> white Q-side
        CASTLE_MASK[60] = 15 & ~3; // e1 -> white K+Q
        CASTLE_MASK[63] = 15 & ~1; // h1 -> white K-side
    }

    public final long[] pieces = new long[12];
    public final int[] mailbox = new int[64];
    public long whiteOcc;
    public long blackOcc;
    public long allOcc;

    public boolean whiteToMove;
    public int castling; // WK=1, WQ=2, BK=4, BQ=8
    public int epSquare; // -1 or 0..63
    public int halfmoveClock;
    public int fullmoveNumber;
    public int whiteKingSq;
    public int blackKingSq;
    public long hash;

    // Primitive undo / repetition stacks (zero allocation during search)
    private int historyTop;
    private int irreversiblePly;
    private final long[] hashHistory = new long[MAX_PLY];
    private final long[] repHashHistory = new long[MAX_PLY];
    private final int[] castleHistory = new int[MAX_PLY];
    private final int[] epHistory = new int[MAX_PLY];
    private final int[] halfmoveHistory = new int[MAX_PLY];
    private final int[] irrevHistory = new int[MAX_PLY];

    public BitboardPosition() {
        Arrays.fill(mailbox, -1);
    }

    public static BitboardPosition startPosition() {
        return fromBoard(new Board());
    }

    public static BitboardPosition fromFen(String fen) {
        return fromBoard(FenParser.parse(fen));
    }

    public static BitboardPosition fromBoard(Board board) {
        BitboardPosition pos = new BitboardPosition();
        Arrays.fill(pos.pieces, 0L);
        Arrays.fill(pos.mailbox, -1);
        pos.whiteOcc = 0L;
        pos.blackOcc = 0L;
        pos.whiteKingSq = -1;
        pos.blackKingSq = -1;

        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                char ch = board.getPiece(r, c);
                if (ch == '.') continue;
                int p = Zobrist.pieceIndex(ch);
                int sq = (r << 3) | c;
                long bit = 1L << sq;
                pos.pieces[p] |= bit;
                pos.mailbox[sq] = p;
                if (p < 6) {
                    pos.whiteOcc |= bit;
                    if (p == WK) pos.whiteKingSq = sq;
                } else {
                    pos.blackOcc |= bit;
                    if (p == BK) pos.blackKingSq = sq;
                }
            }
        }
        pos.allOcc = pos.whiteOcc | pos.blackOcc;
        pos.whiteToMove = board.isWhiteToMove();
        pos.castling = board.getCastlingMask();
        pos.epSquare = board.getEnPassantRow() >= 0
            ? (board.getEnPassantRow() << 3) | board.getEnPassantCol() : -1;
        pos.halfmoveClock = board.getHalfmoveClock();
        pos.fullmoveNumber = board.getFullmoveNumber();
        pos.hash = pos.computeHash();
        pos.historyTop = 0;
        pos.irreversiblePly = 0;
        pos.repHashHistory[0] = pos.repetitionHash();
        pos.hashHistory[0] = pos.hash;
        return pos;
    }

    /** Copy position state cleanly (for parallel threads / independent roots). */
    public BitboardPosition copy() {
        BitboardPosition c = new BitboardPosition();
        System.arraycopy(pieces, 0, c.pieces, 0, 12);
        System.arraycopy(mailbox, 0, c.mailbox, 0, 64);
        c.whiteOcc = whiteOcc;
        c.blackOcc = blackOcc;
        c.allOcc = allOcc;
        c.whiteToMove = whiteToMove;
        c.castling = castling;
        c.epSquare = epSquare;
        c.halfmoveClock = halfmoveClock;
        c.fullmoveNumber = fullmoveNumber;
        c.whiteKingSq = whiteKingSq;
        c.blackKingSq = blackKingSq;
        c.hash = hash;
        c.historyTop = historyTop;
        c.irreversiblePly = irreversiblePly;
        int len = historyTop + 1;
        System.arraycopy(hashHistory, 0, c.hashHistory, 0, len);
        System.arraycopy(repHashHistory, 0, c.repHashHistory, 0, len);
        System.arraycopy(castleHistory, 0, c.castleHistory, 0, len);
        System.arraycopy(epHistory, 0, c.epHistory, 0, len);
        System.arraycopy(halfmoveHistory, 0, c.halfmoveHistory, 0, len);
        System.arraycopy(irrevHistory, 0, c.irrevHistory, 0, len);
        return c;
    }

    /** Push external repetition hash history (from Game.playMove before search). */
    public void seedRepetitionHistory(long[] priorHashes, int length, int irrevIdx) {
        int count = Math.min(length, MAX_PLY - 1);
        int start = length - count;
        System.arraycopy(priorHashes, start, repHashHistory, 0, count);
        historyTop = Math.max(0, count - 1);
        irreversiblePly = Math.max(0, irrevIdx - start);
    }

    public long computeHash() {
        long h = 0L;
        for (int p = 0; p < 12; p++) {
            long bb = pieces[p];
            while (bb != 0L) {
                int sq = Long.numberOfTrailingZeros(bb);
                h ^= Zobrist.PIECE[p][sq];
                bb &= bb - 1;
            }
        }
        if (!whiteToMove) h ^= Zobrist.SIDE_TO_MOVE;
        h ^= Zobrist.CASTLING[castling];
        if (epSquare >= 0) h ^= Zobrist.EP_FILE[epSquare & 7];
        return h;
    }

    public long repetitionHash() {
        long h = hash;
        if (epSquare >= 0 && !hasLegalEnPassantCapture()) {
            h ^= Zobrist.EP_FILE[epSquare & 7];
        }
        return h;
    }

    public int repetitionCount() {
        long current = repHashHistory[historyTop];
        int count = 0;
        for (int i = historyTop; i >= irreversiblePly; i--) {
            if (repHashHistory[i] == current) count++;
        }
        return count;
    }

    /** Returns true if current position occurred at least once before since last irreversible move. */
    public boolean isRepetitionSinceIrreversible() {
        long current = repHashHistory[historyTop];
        for (int i = historyTop - 2; i >= irreversiblePly; i -= 2) {
            if (repHashHistory[i] == current) return true;
        }
        return false;
    }

    public int getHistoryTop() { return historyTop; }

    public boolean isInsufficientMaterial() {
        // Any pawn, rook, or queen means sufficient material.
        if ((pieces[WP] | pieces[BP] | pieces[WR] | pieces[BR] | pieces[WQ] | pieces[BQ]) != 0L) {
            return false;
        }
        int wn = Long.bitCount(pieces[WN]);
        int bn = Long.bitCount(pieces[BN]);
        int wb = Long.bitCount(pieces[WB]);
        int bb = Long.bitCount(pieces[BB]);
        int totalMinors = wn + bn + wb + bb;
        if (totalMinors <= 1) return true;
        if (totalMinors == 2 && wb == 1 && bb == 1) {
            int wSq = Long.numberOfTrailingZeros(pieces[WB]);
            int bSq = Long.numberOfTrailingZeros(pieces[BB]);
            return (((wSq >>> 3) + (wSq & 7)) & 1) == (((bSq >>> 3) + (bSq & 7)) & 1);
        }
        return false;
    }

    public boolean isSquareAttacked(int sq, boolean byWhite) {
        if (byWhite) {
            if ((BitAttacks.BLACK_PAWN[sq] & pieces[WP]) != 0L) return true;
            if ((BitAttacks.KNIGHT[sq] & pieces[WN]) != 0L) return true;
            if ((BitAttacks.KING[sq] & pieces[WK]) != 0L) return true;
            long rq = pieces[WR] | pieces[WQ];
            if (rq != 0L && (BitAttacks.rookAttacks(sq, allOcc) & rq) != 0L) return true;
            long bq = pieces[WB] | pieces[WQ];
            return bq != 0L && (BitAttacks.bishopAttacks(sq, allOcc) & bq) != 0L;
        } else {
            if ((BitAttacks.WHITE_PAWN[sq] & pieces[BP]) != 0L) return true;
            if ((BitAttacks.KNIGHT[sq] & pieces[BN]) != 0L) return true;
            if ((BitAttacks.KING[sq] & pieces[BK]) != 0L) return true;
            long rq = pieces[BR] | pieces[BQ];
            if (rq != 0L && (BitAttacks.rookAttacks(sq, allOcc) & rq) != 0L) return true;
            long bq = pieces[BB] | pieces[BQ];
            return bq != 0L && (BitAttacks.bishopAttacks(sq, allOcc) & bq) != 0L;
        }
    }

    public boolean isInCheck(boolean white) {
        return isSquareAttacked(white ? whiteKingSq : blackKingSq, !white);
    }

    public boolean isInCheck() {
        return isInCheck(whiteToMove);
    }

    /** Make a pseudo-legal move. Returns true if the mover's king is NOT left in check. */
    public boolean makeMove(int move) {
        int from = BitMove.from(move);
        int to = BitMove.to(move);
        int piece = BitMove.piece(move);
        int captured = BitMove.captured(move);
        int promo = BitMove.promo(move);
        int flags = BitMove.flags(move);
        boolean white = piece < 6;

        hashHistory[historyTop] = hash;
        castleHistory[historyTop] = castling;
        epHistory[historyTop] = epSquare;
        halfmoveHistory[historyTop] = halfmoveClock;
        irrevHistory[historyTop] = irreversiblePly;

        long h = hash;
        if (epSquare >= 0) h ^= Zobrist.EP_FILE[epSquare & 7];

        long fromBit = 1L << from;
        long toBit = 1L << to;

        // Remove captured piece
        if ((flags & BitMove.FLAG_EP) != 0) {
            int capSq = white ? to + 8 : to - 8;
            long capBit = 1L << capSq;
            pieces[captured] ^= capBit;
            mailbox[capSq] = -1;
            if (white) blackOcc ^= capBit; else whiteOcc ^= capBit;
            allOcc ^= capBit;
            h ^= Zobrist.PIECE[captured][capSq];
        } else if (captured != BitMove.NO_PIECE) {
            pieces[captured] ^= toBit;
            if (white) blackOcc ^= toBit; else whiteOcc ^= toBit;
            h ^= Zobrist.PIECE[captured][to];
        }

        // Move piece
        pieces[piece] ^= fromBit;
        mailbox[from] = -1;
        h ^= Zobrist.PIECE[piece][from];

        int placed = promo != BitMove.PROMO_NONE ? BitMove.promoPiece(promo, white) : piece;
        pieces[placed] |= toBit;
        mailbox[to] = placed;
        h ^= Zobrist.PIECE[placed][to];

        long moveMask = fromBit | toBit;
        if (white) whiteOcc ^= moveMask; else blackOcc ^= moveMask;

        // King tracking & castling rook move
        if (piece == WK) {
            whiteKingSq = to;
            if ((flags & BitMove.FLAG_CASTLE) != 0) {
                int rFrom = to == 62 ? 63 : 56;
                int rTo = to == 62 ? 61 : 59;
                long rMask = (1L << rFrom) | (1L << rTo);
                pieces[WR] ^= rMask;
                whiteOcc ^= rMask;
                mailbox[rFrom] = -1;
                mailbox[rTo] = WR;
                h ^= Zobrist.PIECE[WR][rFrom] ^ Zobrist.PIECE[WR][rTo];
            }
        } else if (piece == BK) {
            blackKingSq = to;
            if ((flags & BitMove.FLAG_CASTLE) != 0) {
                int rFrom = to == 6 ? 7 : 0;
                int rTo = to == 6 ? 5 : 3;
                long rMask = (1L << rFrom) | (1L << rTo);
                pieces[BR] ^= rMask;
                blackOcc ^= rMask;
                mailbox[rFrom] = -1;
                mailbox[rTo] = BR;
                h ^= Zobrist.PIECE[BR][rFrom] ^ Zobrist.PIECE[BR][rTo];
            }
        }

        allOcc = whiteOcc | blackOcc;

        // Update castling rights
        int newCastling = castling & CASTLE_MASK[from] & CASTLE_MASK[to];
        if (newCastling != castling) {
            h ^= Zobrist.CASTLING[castling] ^ Zobrist.CASTLING[newCastling];
            castling = newCastling;
        }

        // Update en passant square
        if ((flags & BitMove.FLAG_DOUBLE_PUSH) != 0) {
            epSquare = (from + to) >>> 1;
            h ^= Zobrist.EP_FILE[epSquare & 7];
        } else {
            epSquare = -1;
        }

        // Clocks & side
        if (piece == WP || piece == BP || captured != BitMove.NO_PIECE) {
            halfmoveClock = 0;
            irreversiblePly = historyTop + 1;
        } else {
            halfmoveClock++;
        }
        if (!white) fullmoveNumber++;
        whiteToMove = !white;
        hash = h ^ Zobrist.SIDE_TO_MOVE;

        historyTop++;
        // Check mover's king safety before finalizing repetition hash?
        // Always update repHashHistory lazily only if legal — safe & fast.
        if (isSquareAttacked(white ? whiteKingSq : blackKingSq, !white)) {
            unmakeMove(move);
            return false;
        }
        repHashHistory[historyTop] = repetitionHash();
        return true;
    }

    /** Exact reverse of {@link #makeMove(int)}. */
    public void unmakeMove(int move) {
        historyTop--;
        int from = BitMove.from(move);
        int to = BitMove.to(move);
        int piece = BitMove.piece(move);
        int captured = BitMove.captured(move);
        int promo = BitMove.promo(move);
        int flags = BitMove.flags(move);
        boolean white = piece < 6;

        whiteToMove = white;
        if (!white) fullmoveNumber--;
        hash = hashHistory[historyTop];
        castling = castleHistory[historyTop];
        epSquare = epHistory[historyTop];
        halfmoveClock = halfmoveHistory[historyTop];
        irreversiblePly = irrevHistory[historyTop];

        long fromBit = 1L << from;
        long toBit = 1L << to;
        int placed = promo != BitMove.PROMO_NONE ? BitMove.promoPiece(promo, white) : piece;

        pieces[placed] ^= toBit;
        pieces[piece] |= fromBit;
        mailbox[from] = piece;
        mailbox[to] = -1;

        long moveMask = fromBit | toBit;
        if (white) whiteOcc ^= moveMask; else blackOcc ^= moveMask;

        if (piece == WK) {
            whiteKingSq = from;
            if ((flags & BitMove.FLAG_CASTLE) != 0) {
                int rFrom = to == 62 ? 63 : 56;
                int rTo = to == 62 ? 61 : 59;
                long rMask = (1L << rFrom) | (1L << rTo);
                pieces[WR] ^= rMask;
                whiteOcc ^= rMask;
                mailbox[rTo] = -1;
                mailbox[rFrom] = WR;
            }
        } else if (piece == BK) {
            blackKingSq = from;
            if ((flags & BitMove.FLAG_CASTLE) != 0) {
                int rFrom = to == 6 ? 7 : 0;
                int rTo = to == 6 ? 5 : 3;
                long rMask = (1L << rFrom) | (1L << rTo);
                pieces[BR] ^= rMask;
                blackOcc ^= rMask;
                mailbox[rTo] = -1;
                mailbox[rFrom] = BR;
            }
        }

        if ((flags & BitMove.FLAG_EP) != 0) {
            int capSq = white ? to + 8 : to - 8;
            long capBit = 1L << capSq;
            pieces[captured] |= capBit;
            mailbox[capSq] = captured;
            if (white) blackOcc |= capBit; else whiteOcc |= capBit;
        } else if (captured != BitMove.NO_PIECE) {
            pieces[captured] |= toBit;
            mailbox[to] = captured;
            if (white) blackOcc |= toBit; else whiteOcc |= toBit;
        }
        allOcc = whiteOcc | blackOcc;
    }

    /** Null-move support (used by M3 NMP ablation). */
    public void makeNullMove() {
        hashHistory[historyTop] = hash;
        castleHistory[historyTop] = castling;
        epHistory[historyTop] = epSquare;
        halfmoveHistory[historyTop] = halfmoveClock;
        irrevHistory[historyTop] = irreversiblePly;

        long h = hash;
        if (epSquare >= 0) h ^= Zobrist.EP_FILE[epSquare & 7];
        epSquare = -1;
        halfmoveClock++;
        if (!whiteToMove) fullmoveNumber++;
        whiteToMove = !whiteToMove;
        hash = h ^ Zobrist.SIDE_TO_MOVE;
        // Null move breaks repetition continuity (parity shift), restored on unmakeNullMove().
        irreversiblePly = historyTop + 1;
        historyTop++;
        repHashHistory[historyTop] = hash;
    }

    public void unmakeNullMove() {
        historyTop--;
        whiteToMove = !whiteToMove;
        if (!whiteToMove) fullmoveNumber--;
        hash = hashHistory[historyTop];
        castling = castleHistory[historyTop];
        epSquare = epHistory[historyTop];
        halfmoveClock = halfmoveHistory[historyTop];
        irreversiblePly = irrevHistory[historyTop];
    }

    /** Allocation-free pseudo-legal move generation into {@code buf[offset..]}. */
    public int generatePseudoLegal(int[] buf, int offset, boolean capturesOnly) {
        int count = offset;
        boolean white = whiteToMove;
        long friendly = white ? whiteOcc : blackOcc;
        long enemy = white ? blackOcc : whiteOcc;
        long targets = capturesOnly ? enemy : ~friendly;
        int base = white ? 0 : 6;

        // Pawns
        long pawns = pieces[base + WP];
        if (white) {
            long promoRank = pawns & 0x0000_0000_0000_FF00L; // row 1 (7th rank)
            long normalPawns = pawns ^ promoRank;

            if (!capturesOnly) {
                long push = (normalPawns >>> 8) & ~allOcc;
                long bb = push;
                while (bb != 0L) {
                    int to = Long.numberOfTrailingZeros(bb);
                    buf[count++] = BitMove.encode(to + 8, to, WP, BitMove.NO_PIECE, 0, 0);
                    bb &= bb - 1;
                }
                long dbl = ((push & 0x0000_FF00_0000_0000L) >>> 8) & ~allOcc; // pushed to rank 3 (row 5) -> rank 4 (row 4)
                while (dbl != 0L) {
                    int to = Long.numberOfTrailingZeros(dbl);
                    buf[count++] = BitMove.encode(to + 16, to, WP, BitMove.NO_PIECE, 0, BitMove.FLAG_DOUBLE_PUSH);
                    dbl &= dbl - 1;
                }
            }
            // Quiet promotions (always generated even in capturesOnly? Yes, promotions are tactical)
            long promoPush = (promoRank >>> 8) & ~allOcc;
            while (promoPush != 0L) {
                int to = Long.numberOfTrailingZeros(promoPush);
                int from = to + 8;
                buf[count++] = BitMove.encode(from, to, WP, BitMove.NO_PIECE, BitMove.PROMO_Q, 0);
                buf[count++] = BitMove.encode(from, to, WP, BitMove.NO_PIECE, BitMove.PROMO_R, 0);
                buf[count++] = BitMove.encode(from, to, WP, BitMove.NO_PIECE, BitMove.PROMO_B, 0);
                buf[count++] = BitMove.encode(from, to, WP, BitMove.NO_PIECE, BitMove.PROMO_N, 0);
                promoPush &= promoPush - 1;
            }
            // Captures
            long bb = pawns;
            while (bb != 0L) {
                int from = Long.numberOfTrailingZeros(bb);
                long att = BitAttacks.WHITE_PAWN[from] & enemy;
                while (att != 0L) {
                    int to = Long.numberOfTrailingZeros(att);
                    int cap = mailbox[to];
                    if (to < 8) {
                        buf[count++] = BitMove.encode(from, to, WP, cap, BitMove.PROMO_Q, BitMove.FLAG_CAPTURE);
                        buf[count++] = BitMove.encode(from, to, WP, cap, BitMove.PROMO_R, BitMove.FLAG_CAPTURE);
                        buf[count++] = BitMove.encode(from, to, WP, cap, BitMove.PROMO_B, BitMove.FLAG_CAPTURE);
                        buf[count++] = BitMove.encode(from, to, WP, cap, BitMove.PROMO_N, BitMove.FLAG_CAPTURE);
                    } else {
                        buf[count++] = BitMove.encode(from, to, WP, cap, 0, BitMove.FLAG_CAPTURE);
                    }
                    att &= att - 1;
                }
                if (epSquare >= 0 && (BitAttacks.WHITE_PAWN[from] & (1L << epSquare)) != 0L) {
                    buf[count++] = BitMove.encode(from, epSquare, WP, BP, 0, BitMove.FLAG_EP | BitMove.FLAG_CAPTURE);
                }
                bb &= bb - 1;
            }
        } else {
            long promoRank = pawns & 0x00FF_0000_0000_0000L; // row 6 (2nd rank)
            long normalPawns = pawns ^ promoRank;

            if (!capturesOnly) {
                long push = (normalPawns << 8) & ~allOcc;
                long bb = push;
                while (bb != 0L) {
                    int to = Long.numberOfTrailingZeros(bb);
                    buf[count++] = BitMove.encode(to - 8, to, BP, BitMove.NO_PIECE, 0, 0);
                    bb &= bb - 1;
                }
                long dbl = ((push & 0x0000_0000_00FF_0000L) << 8) & ~allOcc; // pushed to row 2 -> row 3
                while (dbl != 0L) {
                    int to = Long.numberOfTrailingZeros(dbl);
                    buf[count++] = BitMove.encode(to - 16, to, BP, BitMove.NO_PIECE, 0, BitMove.FLAG_DOUBLE_PUSH);
                    dbl &= dbl - 1;
                }
            }
            long promoPush = (promoRank << 8) & ~allOcc;
            while (promoPush != 0L) {
                int to = Long.numberOfTrailingZeros(promoPush);
                int from = to - 8;
                buf[count++] = BitMove.encode(from, to, BP, BitMove.NO_PIECE, BitMove.PROMO_Q, 0);
                buf[count++] = BitMove.encode(from, to, BP, BitMove.NO_PIECE, BitMove.PROMO_R, 0);
                buf[count++] = BitMove.encode(from, to, BP, BitMove.NO_PIECE, BitMove.PROMO_B, 0);
                buf[count++] = BitMove.encode(from, to, BP, BitMove.NO_PIECE, BitMove.PROMO_N, 0);
                promoPush &= promoPush - 1;
            }
            long bb = pawns;
            while (bb != 0L) {
                int from = Long.numberOfTrailingZeros(bb);
                long att = BitAttacks.BLACK_PAWN[from] & enemy;
                while (att != 0L) {
                    int to = Long.numberOfTrailingZeros(att);
                    int cap = mailbox[to];
                    if (to >= 56) {
                        buf[count++] = BitMove.encode(from, to, BP, cap, BitMove.PROMO_Q, BitMove.FLAG_CAPTURE);
                        buf[count++] = BitMove.encode(from, to, BP, cap, BitMove.PROMO_R, BitMove.FLAG_CAPTURE);
                        buf[count++] = BitMove.encode(from, to, BP, cap, BitMove.PROMO_B, BitMove.FLAG_CAPTURE);
                        buf[count++] = BitMove.encode(from, to, BP, cap, BitMove.PROMO_N, BitMove.FLAG_CAPTURE);
                    } else {
                        buf[count++] = BitMove.encode(from, to, BP, cap, 0, BitMove.FLAG_CAPTURE);
                    }
                    att &= att - 1;
                }
                if (epSquare >= 0 && (BitAttacks.BLACK_PAWN[from] & (1L << epSquare)) != 0L) {
                    buf[count++] = BitMove.encode(from, epSquare, BP, WP, 0, BitMove.FLAG_EP | BitMove.FLAG_CAPTURE);
                }
                bb &= bb - 1;
            }
        }

        // Knights
        int knightPiece = base + WN;
        long knights = pieces[knightPiece];
        while (knights != 0L) {
            int from = Long.numberOfTrailingZeros(knights);
            long att = BitAttacks.KNIGHT[from] & targets;
            while (att != 0L) {
                int to = Long.numberOfTrailingZeros(att);
                int cap = mailbox[to];
                buf[count++] = cap >= 0
                    ? BitMove.encode(from, to, knightPiece, cap, 0, BitMove.FLAG_CAPTURE)
                    : BitMove.encode(from, to, knightPiece, BitMove.NO_PIECE, 0, 0);
                att &= att - 1;
            }
            knights &= knights - 1;
        }

        // Bishops
        int bishopPiece = base + WB;
        long bishops = pieces[bishopPiece];
        while (bishops != 0L) {
            int from = Long.numberOfTrailingZeros(bishops);
            long att = BitAttacks.bishopAttacks(from, allOcc) & targets;
            while (att != 0L) {
                int to = Long.numberOfTrailingZeros(att);
                int cap = mailbox[to];
                buf[count++] = cap >= 0
                    ? BitMove.encode(from, to, bishopPiece, cap, 0, BitMove.FLAG_CAPTURE)
                    : BitMove.encode(from, to, bishopPiece, BitMove.NO_PIECE, 0, 0);
                att &= att - 1;
            }
            bishops &= bishops - 1;
        }

        // Rooks
        int rookPiece = base + WR;
        long rooks = pieces[rookPiece];
        while (rooks != 0L) {
            int from = Long.numberOfTrailingZeros(rooks);
            long att = BitAttacks.rookAttacks(from, allOcc) & targets;
            while (att != 0L) {
                int to = Long.numberOfTrailingZeros(att);
                int cap = mailbox[to];
                buf[count++] = cap >= 0
                    ? BitMove.encode(from, to, rookPiece, cap, 0, BitMove.FLAG_CAPTURE)
                    : BitMove.encode(from, to, rookPiece, BitMove.NO_PIECE, 0, 0);
                att &= att - 1;
            }
            rooks &= rooks - 1;
        }

        // Queens
        int queenPiece = base + WQ;
        long queens = pieces[queenPiece];
        while (queens != 0L) {
            int from = Long.numberOfTrailingZeros(queens);
            long att = BitAttacks.queenAttacks(from, allOcc) & targets;
            while (att != 0L) {
                int to = Long.numberOfTrailingZeros(att);
                int cap = mailbox[to];
                buf[count++] = cap >= 0
                    ? BitMove.encode(from, to, queenPiece, cap, 0, BitMove.FLAG_CAPTURE)
                    : BitMove.encode(from, to, queenPiece, BitMove.NO_PIECE, 0, 0);
                att &= att - 1;
            }
            queens &= queens - 1;
        }

        // King
        int kingPiece = base + WK;
        int kSq = white ? whiteKingSq : blackKingSq;
        long kAtt = BitAttacks.KING[kSq] & targets;
        while (kAtt != 0L) {
            int to = Long.numberOfTrailingZeros(kAtt);
            int cap = mailbox[to];
            buf[count++] = cap >= 0
                ? BitMove.encode(kSq, to, kingPiece, cap, 0, BitMove.FLAG_CAPTURE)
                : BitMove.encode(kSq, to, kingPiece, BitMove.NO_PIECE, 0, 0);
            kAtt &= kAtt - 1;
        }

        // Castling (only when not capturesOnly)
        if (!capturesOnly) {
            if (white && kSq == 60) {
                if ((castling & 1) != 0 && (allOcc & ((1L << 61) | (1L << 62))) == 0L
                        && !isSquareAttacked(60, false) && !isSquareAttacked(61, false)
                        && !isSquareAttacked(62, false)) {
                    buf[count++] = BitMove.encode(60, 62, WK, BitMove.NO_PIECE, 0, BitMove.FLAG_CASTLE);
                }
                if ((castling & 2) != 0 && (allOcc & ((1L << 57) | (1L << 58) | (1L << 59))) == 0L
                        && !isSquareAttacked(60, false) && !isSquareAttacked(59, false)
                        && !isSquareAttacked(58, false)) {
                    buf[count++] = BitMove.encode(60, 58, WK, BitMove.NO_PIECE, 0, BitMove.FLAG_CASTLE);
                }
            } else if (!white && kSq == 4) {
                if ((castling & 4) != 0 && (allOcc & ((1L << 5) | (1L << 6))) == 0L
                        && !isSquareAttacked(4, true) && !isSquareAttacked(5, true)
                        && !isSquareAttacked(6, true)) {
                    buf[count++] = BitMove.encode(4, 6, BK, BitMove.NO_PIECE, 0, BitMove.FLAG_CASTLE);
                }
                if ((castling & 8) != 0 && (allOcc & ((1L << 1) | (1L << 2) | (1L << 3))) == 0L
                        && !isSquareAttacked(4, true) && !isSquareAttacked(3, true)
                        && !isSquareAttacked(2, true)) {
                    buf[count++] = BitMove.encode(4, 2, BK, BitMove.NO_PIECE, 0, BitMove.FLAG_CASTLE);
                }
            }
        }
        return count;
    }

    /** Allocation-free legal move generation into {@code buf[offset..]}. */
    public int generateLegal(int[] buf, int offset) {
        int pseudoEnd = generatePseudoLegal(buf, offset, false);
        int legal = offset;
        for (int i = offset; i < pseudoEnd; i++) {
            int m = buf[i];
            if (makeMove(m)) {
                unmakeMove(m);
                buf[legal++] = m;
            }
        }
        return legal;
    }

    /** Check if a legal en passant capture exists (used by FIDE repetition key). */
    private boolean hasLegalEnPassantCapture() {
        if (epSquare < 0) return false;
        boolean white = whiteToMove;
        long candidates = (white ? BitAttacks.BLACK_PAWN[epSquare] : BitAttacks.WHITE_PAWN[epSquare])
            & pieces[white ? WP : BP];
        while (candidates != 0L) {
            int from = Long.numberOfTrailingZeros(candidates);
            int epMove = BitMove.encode(from, epSquare, white ? WP : BP, white ? BP : WP,
                0, BitMove.FLAG_EP | BitMove.FLAG_CAPTURE);
            if (makeMove(epMove)) {
                unmakeMove(epMove);
                return true;
            }
            candidates &= candidates - 1;
        }
        return false;
    }

    /** Quick UCI lookup among legal moves. */
    public int findLegalMove(String uci) {
        int[] buf = new int[MAX_MOVES];
        int end = generateLegal(buf, 0);
        for (int i = 0; i < end; i++) {
            if (BitMove.toUci(buf[i]).equals(uci)) return buf[i];
        }
        return 0;
    }

    /** Fast perft using zero-allocation make/unmake and a single shared ply buffer (leaf bulk-counting at depth 1). */
    public long perft(int depth) {
        if (depth == 0) return 1L;
        int[] buf = new int[MAX_MOVES * (depth + 1)];
        return perftRecursive(depth, buf, 0);
    }

    private long perftRecursive(int depth, int[] buf, int offset) {
        int pseudoEnd = generatePseudoLegal(buf, offset, false);
        if (depth == 1) {
            long legal = 0L;
            for (int i = offset; i < pseudoEnd; i++) {
                if (makeMove(buf[i])) {
                    unmakeMove(buf[i]);
                    legal++;
                }
            }
            return legal;
        }
        long nodes = 0L;
        for (int i = offset; i < pseudoEnd; i++) {
            int m = buf[i];
            if (makeMove(m)) {
                nodes += perftRecursive(depth - 1, buf, pseudoEnd);
                unmakeMove(m);
            }
        }
        return nodes;
    }

    public String toFen() {
        StringBuilder sb = new StringBuilder(64);
        for (int r = 0; r < 8; r++) {
            if (r > 0) sb.append('/');
            int empty = 0;
            for (int c = 0; c < 8; c++) {
                int p = mailbox[(r << 3) | c];
                if (p < 0) empty++;
                else {
                    if (empty > 0) { sb.append(empty); empty = 0; }
                    sb.append(PIECE_CHARS[p]);
                }
            }
            if (empty > 0) sb.append(empty);
        }
        sb.append(whiteToMove ? " w " : " b ");
        if (castling == 0) sb.append('-');
        else {
            if ((castling & 1) != 0) sb.append('K');
            if ((castling & 2) != 0) sb.append('Q');
            if ((castling & 4) != 0) sb.append('k');
            if ((castling & 8) != 0) sb.append('q');
        }
        sb.append(' ');
        if (epSquare < 0) sb.append('-');
        else sb.append((char) ('a' + (epSquare & 7))).append((char) ('8' - (epSquare >>> 3)));
        return sb.append(' ').append(halfmoveClock).append(' ').append(fullmoveNumber).toString();
    }
}
