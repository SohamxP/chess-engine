# Phase 02 — reduce state copying and redundant move validation

## Source-backed reason
`ChessAI.apply` currently does `Game.copy()` + `makeMove`; `Game.copy` copies a board and repetition history. `Game.makeMove` re-checks legality via `LegalMoveGenerator.isLegalMove`, which enumerates moves using per-candidate board copies. `Game.getBoard()` creates another board copy in quiescence and move-ordering paths. Measure each before changing it.

## Read first
`src/main/java/com/chessengine/ai/ChessAI.java`, `src/main/java/com/chessengine/game/Game.java`, `src/main/java/com/chessengine/board/Board.java`, `src/main/java/com/chessengine/rules/LegalMoveGenerator.java`, `src/main/java/com/chessengine/board/Move.java`, `src/test/java/com/chessengine/benchmark/PerftTest.java`, `src/test/java/com/chessengine/game/SpecialMovesTest.java`, and Phase 01 results.

## Recommended experiments, in order of risk
1. **Low-risk fast path:** the search already receives a move from a verified legal list; provide a tightly scoped *internal* apply-verified-move path to avoid redoing full legal enumeration. Do not expose this to user/API callers. Ensure repetition recording and draw semantics remain intact. Measure effect alone.
2. **Reduce needless defensive copies:** investigate an immutable/read-only internal board view for search/evaluation; public `Game.getBoard()` must continue returning a defensive copy unless proven safe. Measure allocations and ensure no shared-state mutation escapes.
3. **Higher-risk reversible moves:** only if allocation/copy still dominates, design `make/unmake` with undo records including captured piece, en passant, promotion, castling rook motion/rights, side to move, clocks, draw claim and repetition map counts. Recursion should use `try/finally` restoration. Preserve game status and history; do not prematurely substitute a global mutable game for per-session state.

## Non-negotiable tests
- Canonical perft, particularly Kiwipete and special moves; `Game` draw-status tests, threefold/fivefold and 50/75 move rules, claim state, promotion, castling and en passant.
- Input game unchanged after search, even on error. Existing score/move parity where algorithm is intended unchanged; if some search stats change due to a deliberate move-tree change, justify it.
- Concurrent API sessions still isolated. No unchecked public move path or unsafe exposure of mutable `Board`.
- Compare same positions/depths/JVM/hardware against Phase 01. Report p50, p95, allocated bytes, nodes/second and correctness.

## Stop condition
If the low-risk change is a clear win, do not force a complicated make/unmake redesign. Stop after independently benchmarking each experiment and update `05_RESULTS.md`.
