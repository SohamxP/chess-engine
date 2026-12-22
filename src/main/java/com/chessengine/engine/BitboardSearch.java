package com.chessengine.engine;

import java.util.Arrays;

/**
 * Thread-local zero-allocation negamax search engine over {@link BitboardPosition}.
 * Supports configurable search policies ({@link SearchConfig}) for controlled
 * ablation experiments, plus fixed-depth, fixed-node, deadline, and cooperative
 * cancellation ({@link SearchLimits}).
 *
 * <p>A {@code BitboardSearch} instance holds thread-local buffers (move stacks,
 * killers, history, PV table) and is designed to be reused across searches on a
 * single thread while optionally sharing a lockless {@link TranspositionTable}
 * across Lazy SMP workers.
 */
public final class BitboardSearch {
    private static final int INFINITY = 1_000_000;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_ABS_PLY = 64;
    private static final int MOVE_BUF_SIZE = MAX_ABS_PLY * BitboardPosition.MAX_MOVES + 256;
    private static final int STOP_CHECK_MASK = 2047; // check every 2,048 nodes

    private static final int[] MVV_LVA_VAL = { 100, 320, 330, 500, 900, 10_000, 100, 320, 330, 500, 900, 10_000 };

    private final SearchConfig config;
    private final BitboardEvaluator evaluator;
    private final TranspositionTable tt;

    // Thread-local search buffers (zero allocation per node)
    private final int[] moveBuf = new int[MOVE_BUF_SIZE];
    private final int[] scoreBuf = new int[MOVE_BUF_SIZE];
    private final int[][] killers = new int[MAX_ABS_PLY][2];
    private final int[][][] history = new int[2][64][64];
    private final int[][] pvTable = new int[MAX_ABS_PLY + 1][MAX_ABS_PLY + 1];
    private final int[] pvLength = new int[MAX_ABS_PLY + 1];
    private final int[] seeGainBuf = new int[32];

    // Per-search runtime state
    private SearchLimits limits;
    private boolean aborted;
    private long nodes;
    private long qNodes;
    private long cutoffs;
    private long ttHits;
    private long ttCutoffs;
    private int selDepth;

    public BitboardSearch(SearchConfig config, BitboardEvaluator evaluator, TranspositionTable tt) {
        this.config = config;
        this.evaluator = evaluator;
        this.tt = tt;
    }

    public BitboardSearch(SearchConfig config, TranspositionTable tt) {
        this(config, BitboardEvaluator.BASELINE, tt);
    }

    public BitboardSearch(SearchConfig config) {
        this(config, BitboardEvaluator.BASELINE, config.useTT() ? new TranspositionTable(16) : null);
    }

    public TranspositionTable getTranspositionTable() { return tt; }
    public SearchConfig getConfig() { return config; }

    public BitboardSearchResult search(BitboardPosition root, SearchLimits limits) {
        return search(root, limits, null);
    }

    /** Optional {@code infoCallback} receives completed iteration snapshots (used by UCI). */
    public BitboardSearchResult search(BitboardPosition root, SearchLimits limits,
                                       java.util.function.Consumer<BitboardSearchResult> infoCallback) {
        return search(root, limits, infoCallback, true);
    }

    BitboardSearchResult search(BitboardPosition root, SearchLimits limits,
                                java.util.function.Consumer<BitboardSearchResult> infoCallback,
                                boolean advanceTtAge) {
        long startNanos = System.nanoTime();
        this.limits = limits;
        this.aborted = false;
        this.nodes = 0L;
        this.qNodes = 0L;
        this.cutoffs = 0L;
        this.ttHits = 0L;
        this.ttCutoffs = 0L;
        this.selDepth = 0;

        for (int p = 0; p < MAX_ABS_PLY; p++) {
            killers[p][0] = 0;
            killers[p][1] = 0;
        }
        // Soft-age history instead of zeroing completely? Zero per search for determinism.
        for (int s = 0; s < 2; s++) {
            for (int f = 0; f < 64; f++) Arrays.fill(history[s][f], 0);
        }

        if (advanceTtAge && config.useTT() && tt != null) {
            tt.newSearch();
        }

        // Verify root has legal moves
        int rootEnd = root.generateLegal(moveBuf, 0);
        if (rootEnd == 0) {
            int score = root.isInCheck() ? -TranspositionTable.MATE_SCORE : 0;
            return new BitboardSearchResult(0, score, 0, 0, 1L, 0L, 0L, 0L, 0L,
                new int[0], false, System.nanoTime() - startNanos);
        }

        int bestMove = moveBuf[0];
        int bestScore = 0;
        int completedDepth = 0;
        int[] bestPv = { bestMove };

        int maxD = Math.min(limits.maxDepth, MAX_DEPTH);
        for (int depth = 1; depth <= maxD; depth++) {
            int score;
            if (config.useAspiration() && depth >= 4 && Math.abs(bestScore) < TranspositionTable.MATE_THRESHOLD) {
                int delta = 35;
                int alpha = Math.max(-INFINITY, bestScore - delta);
                int beta = Math.min(INFINITY, bestScore + delta);
                while (true) {
                    score = searchRoot(root, depth, alpha, beta, rootEnd);
                    if (aborted) break;
                    if (score <= alpha) {
                        delta = Math.min(delta * 2, INFINITY);
                        alpha = Math.max(-INFINITY, bestScore - delta);
                    } else if (score >= beta) {
                        delta = Math.min(delta * 2, INFINITY);
                        beta = Math.min(INFINITY, bestScore + delta);
                    } else {
                        break;
                    }
                    if (delta >= INFINITY) {
                        score = searchRoot(root, depth, -INFINITY, INFINITY, rootEnd);
                        break;
                    }
                }
            } else {
                score = searchRoot(root, depth, -INFINITY, INFINITY, rootEnd);
            }

            if (aborted) break;

            completedDepth = depth;
            bestScore = score;
            if (pvLength[0] > 0) {
                bestMove = pvTable[0][0];
                bestPv = Arrays.copyOf(pvTable[0], pvLength[0]);
            }

            if (infoCallback != null) {
                infoCallback.accept(new BitboardSearchResult(
                    bestMove, bestScore, completedDepth, selDepth,
                    nodes, qNodes, cutoffs, ttHits, ttCutoffs,
                    bestPv, false, System.nanoTime() - startNanos));
            }
            if (Math.abs(bestScore) >= TranspositionTable.MATE_THRESHOLD) {
                int matePlies = TranspositionTable.MATE_SCORE - Math.abs(bestScore);
                if (matePlies <= depth) break; // Found forced mate within current depth
            }
        }

        return new BitboardSearchResult(
            bestMove, bestScore, completedDepth, selDepth,
            nodes, qNodes, cutoffs, ttHits, ttCutoffs,
            bestPv, aborted, System.nanoTime() - startNanos);
    }

    private int searchRoot(BitboardPosition pos, int depth, int alpha, int beta, int rootEnd) {
        pvLength[0] = 0;
        nodes++;

        int ttMove = 0;
        if (config.useTT() && tt != null) {
            long packed = tt.probe(pos.hash);
            if (packed != 0L) {
                ttHits++;
                ttMove = TranspositionTable.unpackMove(packed);
            }
        }

        scoreMoves(pos, 0, rootEnd, ttMove, 0, false);
        int origAlpha = alpha;
        int bestScore = -INFINITY;
        int bestMove = moveBuf[0];

        for (int i = 0; i < rootEnd; i++) {
            int move = pickBestMove(i, rootEnd);
            if (!pos.makeMove(move)) continue;

            int score;
            if (config.usePVS() && i > 0) {
                score = -negamax(pos, depth - 1, -alpha - 1, -alpha, 1, rootEnd, true);
                if (!aborted && score > alpha && score < beta) {
                    score = -negamax(pos, depth - 1, -beta, -alpha, 1, rootEnd, true);
                }
            } else {
                score = -negamax(pos, depth - 1, -beta, -alpha, 1, rootEnd, true);
            }
            pos.unmakeMove(move);

            if (aborted) return 0;

            if (score > bestScore) {
                bestScore = score;
                bestMove = move;
                pvTable[0][0] = move;
                int childLen = pvLength[1];
                System.arraycopy(pvTable[1], 0, pvTable[0], 1, childLen);
                pvLength[0] = childLen + 1;
            }
            if (score > alpha) {
                alpha = score;
                if (alpha >= beta) {
                    cutoffs++;
                    break;
                }
            }
        }

        if (config.useTT() && tt != null && !aborted) {
            int bound = bestScore <= origAlpha ? TranspositionTable.BOUND_UPPER
                : bestScore >= beta ? TranspositionTable.BOUND_LOWER
                : TranspositionTable.BOUND_EXACT;
            tt.store(pos.hash, depth, bestScore, bound, bestMove, 0);
        }
        return bestScore;
    }

    private int negamax(BitboardPosition pos, int depth, int alpha, int beta,
                        int ply, int bufOffset, boolean allowNull) {
        if (ply >= MAX_ABS_PLY) {
            return evaluator.evaluate(pos);
        }
        pvLength[ply] = 0;
        if (ply > selDepth) selDepth = ply;

        if ((nodes & STOP_CHECK_MASK) == 0 && limits.isStopped(nodes)) {
            aborted = true;
            return 0;
        }

        // Draw detection inside search tree
        if (pos.isRepetitionSinceIrreversible() || pos.halfmoveClock >= 100 || pos.isInsufficientMaterial()) {
            return 0;
        }

        boolean inCheck = pos.isInCheck();
        // Selective check extension (bounded by ply cap)
        if (config.useCheckExtension() && inCheck && ply < MAX_ABS_PLY - 4) {
            depth++;
        }

        if (depth <= 0) {
            return quiescence(pos, alpha, beta, ply, 0, bufOffset);
        }

        nodes++;
        boolean isPV = (beta - alpha) > 1;
        int origAlpha = alpha;
        int ttMove = 0;

        if (config.useTT() && tt != null) {
            long packed = tt.probe(pos.hash);
            if (packed != 0L) {
                ttHits++;
                ttMove = TranspositionTable.unpackMove(packed);
                int ttDepth = TranspositionTable.unpackDepth(packed);
                if (!isPV && ttDepth >= depth) {
                    int ttScore = TranspositionTable.scoreFromTT(TranspositionTable.unpackRawScore(packed), ply);
                    int bound = TranspositionTable.unpackBound(packed);
                    if (bound == TranspositionTable.BOUND_EXACT) {
                        ttCutoffs++;
                        tt.recordCutoff();
                        return ttScore;
                    }
                    if (bound == TranspositionTable.BOUND_LOWER && ttScore > alpha) {
                        alpha = ttScore;
                    } else if (bound == TranspositionTable.BOUND_UPPER && ttScore < beta) {
                        beta = ttScore;
                    }
                    if (alpha >= beta) {
                        ttCutoffs++;
                        cutoffs++;
                        tt.recordCutoff();
                        return ttScore;
                    }
                }
            }
        }

        // Null-move pruning (with zugzwang safeguard: disable in check or pawn-only endgame)
        if (config.useNMP() && allowNull && !isPV && !inCheck && depth >= 3 && hasNonPawnMaterial(pos, pos.whiteToMove)) {
            int staticEval = evaluator.evaluate(pos);
            if (staticEval >= beta) {
                int reduction = 2 + (depth >= 6 ? 1 : 0);
                pos.makeNullMove();
                int nullScore = -negamax(pos, depth - 1 - reduction, -beta, -beta + 1, ply + 1, bufOffset, false);
                pos.unmakeNullMove();
                if (aborted) return 0;
                if (nullScore >= beta && nullScore < TranspositionTable.MATE_THRESHOLD) {
                    cutoffs++;
                    return beta;
                }
            }
        }

        int moveEnd = pos.generatePseudoLegal(moveBuf, bufOffset, false);
        scoreMoves(pos, bufOffset, moveEnd, ttMove, ply, false);

        int bestScore = -INFINITY;
        int bestMove = 0;
        int legalMovesSearched = 0;

        for (int i = bufOffset; i < moveEnd; i++) {
            int move = pickBestMove(i, moveEnd);
            if (!pos.makeMove(move)) continue;

            legalMovesSearched++;
            boolean givesCheck = pos.isInCheck();
            boolean isTactical = BitMove.isTactical(move);

            int score;
            if (config.usePVS() && legalMovesSearched > 1) {
                int reduction = 0;
                if (config.useLMR() && depth >= 3 && legalMovesSearched >= 4
                        && !inCheck && !givesCheck && !isTactical) {
                    reduction = (legalMovesSearched >= 10 && depth >= 6) ? 2 : 1;
                }
                score = -negamax(pos, depth - 1 - reduction, -alpha - 1, -alpha, ply + 1, moveEnd, true);
                if (!aborted && reduction > 0 && score > alpha) {
                    // Re-search at full depth with null window
                    score = -negamax(pos, depth - 1, -alpha - 1, -alpha, ply + 1, moveEnd, true);
                }
                if (!aborted && score > alpha && score < beta) {
                    // Full PV re-search
                    score = -negamax(pos, depth - 1, -beta, -alpha, ply + 1, moveEnd, true);
                }
            } else {
                score = -negamax(pos, depth - 1, -beta, -alpha, ply + 1, moveEnd, true);
            }

            pos.unmakeMove(move);
            if (aborted) return 0;

            if (score > bestScore) {
                bestScore = score;
                bestMove = move;
                if (isPV) {
                    pvTable[ply][0] = move;
                    int childLen = pvLength[ply + 1];
                    System.arraycopy(pvTable[ply + 1], 0, pvTable[ply], 1, childLen);
                    pvLength[ply] = childLen + 1;
                }
            }
            if (score > alpha) {
                alpha = score;
                if (alpha >= beta) {
                    cutoffs++;
                    if (!isTactical) {
                        if (config.useKillers()) recordKiller(ply, move);
                        if (config.useHistory()) recordHistory(pos.whiteToMove, move, depth);
                    }
                    break;
                }
            }
        }

        if (legalMovesSearched == 0) {
            return inCheck ? -TranspositionTable.MATE_SCORE + ply : 0;
        }

        if (config.useTT() && tt != null && !aborted) {
            int bound = bestScore <= origAlpha ? TranspositionTable.BOUND_UPPER
                : bestScore >= beta ? TranspositionTable.BOUND_LOWER
                : TranspositionTable.BOUND_EXACT;
            tt.store(pos.hash, depth, bestScore, bound, bestMove, ply);
        }
        return bestScore;
    }

    private int quiescence(BitboardPosition pos, int alpha, int beta, int ply, int qPly, int bufOffset) {
        nodes++;
        qNodes++;
        if (ply > selDepth) selDepth = ply;
        if (ply >= MAX_ABS_PLY) {
            return evaluator.evaluate(pos);
        }
        if ((nodes & STOP_CHECK_MASK) == 0 && limits.isStopped(nodes)) {
            aborted = true;
            return 0;
        }
        if (pos.isRepetitionSinceIrreversible() || pos.halfmoveClock >= 100 || pos.isInsufficientMaterial()) {
            return 0;
        }

        boolean inCheck = pos.isInCheck();
        int best = -INFINITY;

        if (!inCheck) {
            best = evaluator.evaluate(pos);
            if (qPly >= config.maxQuiescencePly()) return best;
            if (best >= beta) {
                cutoffs++;
                return best;
            }
            if (best > alpha) alpha = best;
        }

        int moveEnd = pos.generatePseudoLegal(moveBuf, bufOffset, !inCheck);
        scoreMoves(pos, bufOffset, moveEnd, 0, ply, true);

        int legalSearched = 0;
        for (int i = bufOffset; i < moveEnd; i++) {
            int move = pickBestMove(i, moveEnd);

            // SEE bad-capture pruning in quiescence (never when in check or promoting)
            if (!inCheck && config.useQSeePruning() && BitMove.isCapture(move) && !BitMove.isPromotion(move)) {
                if (StaticExchangeEvaluator.see(pos, move, seeGainBuf) < 0) continue;
            }

            if (!pos.makeMove(move)) continue;
            legalSearched++;

            int score = -quiescence(pos, -beta, -alpha, ply + 1, qPly + 1, moveEnd);
            pos.unmakeMove(move);
            if (aborted) return 0;

            if (score > best) best = score;
            if (score > alpha) {
                alpha = score;
                if (alpha >= beta) {
                    cutoffs++;
                    break;
                }
            }
        }

        if (inCheck && legalSearched == 0) {
            return -TranspositionTable.MATE_SCORE + ply;
        }
        return best;
    }

    private void scoreMoves(BitboardPosition pos, int start, int end, int ttMove, int ply, boolean quiescence) {
        int side = pos.whiteToMove ? 0 : 1;
        int k1 = (config.useKillers() && !quiescence && ply < MAX_ABS_PLY) ? killers[ply][0] : 0;
        int k2 = (config.useKillers() && !quiescence && ply < MAX_ABS_PLY) ? killers[ply][1] : 0;

        for (int i = start; i < end; i++) {
            int m = moveBuf[i];
            int score;
            if (m == ttMove && ttMove != 0) {
                score = 10_000_000;
            } else if (BitMove.isCapture(m) || BitMove.isPromotion(m)) {
                int cap = BitMove.captured(m);
                int piece = BitMove.piece(m);
                int mvv = (cap != BitMove.NO_PIECE ? MVV_LVA_VAL[cap] * 10 - MVV_LVA_VAL[piece] : 0);
                if (BitMove.isPromotion(m)) {
                    mvv += MVV_LVA_VAL[BitMove.promoPiece(BitMove.promo(m), true)];
                }
                if (config.useSEE() && BitMove.isCapture(m) && !BitMove.isPromotion(m)) {
                    int seeVal = StaticExchangeEvaluator.see(pos, m, seeGainBuf);
                    score = (seeVal >= 0 ? 1_000_000 : -1_000_000) + seeVal * 10 + mvv;
                } else {
                    score = 1_000_000 + mvv;
                }
            } else if (m == k1 && k1 != 0) {
                score = 900_000;
            } else if (m == k2 && k2 != 0) {
                score = 800_000;
            } else if (config.useHistory()) {
                score = history[side][BitMove.from(m)][BitMove.to(m)];
            } else {
                int to = BitMove.to(m);
                int fileD = Math.min(Math.abs((to & 7) - 3), Math.abs((to & 7) - 4));
                int rankD = Math.min(Math.abs((to >>> 3) - 3), Math.abs((to >>> 3) - 4));
                score = 6 - fileD - rankD;
            }
            scoreBuf[i] = score;
        }
    }

    private int pickBestMove(int index, int end) {
        int bestIdx = index;
        int bestVal = scoreBuf[index];
        for (int i = index + 1; i < end; i++) {
            if (scoreBuf[i] > bestVal) {
                bestVal = scoreBuf[i];
                bestIdx = i;
            }
        }
        if (bestIdx != index) {
            int tmpM = moveBuf[index];
            moveBuf[index] = moveBuf[bestIdx];
            moveBuf[bestIdx] = tmpM;
            int tmpS = scoreBuf[index];
            scoreBuf[index] = scoreBuf[bestIdx];
            scoreBuf[bestIdx] = tmpS;
        }
        return moveBuf[index];
    }

    private void recordKiller(int ply, int move) {
        if (ply >= MAX_ABS_PLY || killers[ply][0] == move) return;
        killers[ply][1] = killers[ply][0];
        killers[ply][0] = move;
    }

    private void recordHistory(boolean white, int move, int depth) {
        int side = white ? 0 : 1;
        int f = BitMove.from(move);
        int t = BitMove.to(move);
        int bonus = depth * depth;
        int val = history[side][f][t] + bonus;
        if (val > 700_000) {
            // Decay to prevent overflowing killer/capture bands
            for (int r = 0; r < 64; r++) {
                for (int c = 0; c < 64; c++) history[side][r][c] >>>= 1;
            }
            val = history[side][f][t] + bonus;
        }
        history[side][f][t] = val;
    }

    private static boolean hasNonPawnMaterial(BitboardPosition pos, boolean white) {
        if (white) {
            return (pos.pieces[BitboardPosition.WN] | pos.pieces[BitboardPosition.WB]
                  | pos.pieces[BitboardPosition.WR] | pos.pieces[BitboardPosition.WQ]) != 0L;
        } else {
            return (pos.pieces[BitboardPosition.BN] | pos.pieces[BitboardPosition.BB]
                  | pos.pieces[BitboardPosition.BR] | pos.pieces[BitboardPosition.BQ]) != 0L;
        }
    }
}
