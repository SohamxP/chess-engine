# Phase 01 — baseline and causal profiling (no production optimizations)

## Why
Source review shows potential redundant state cloning in `ChessAI.apply`, `Game.copy`, `LegalMoveGenerator.generateLegalMoves`, and `Game.makeMove`. It also shows history-heavy `Game.getSearchKey` and defensive `getBoard` copies. These are *hypotheses*, not proven hotspots.

## Read first
- `src/main/java/com/chessengine/ai/ChessAI.java`
- `src/main/java/com/chessengine/game/Game.java`
- `src/main/java/com/chessengine/board/Board.java`
- `src/main/java/com/chessengine/rules/LegalMoveGenerator.java`
- `src/test/java/com/chessengine/benchmark/EngineBenchmark.java`
- `docs/benchmarks/README.md`
- `src/test/java/com/chessengine/benchmark/PerftTest.java`

## Tasks
1. Record `git rev-parse HEAD`, JDK 25 build details, CPU, OS, heap, GC and environment. Run existing Maven tests and opt-in perft tests as reasonable (document any resource limits).
2. Run the existing `EngineBenchmark` first, unchanged, using its documented depth-2 and depth-3 settings where feasible; capture full raw CSV and command lines. Observe that the benchmark includes an expensive unpruned control, so do not increase depth blindly. Do not use CI machine latency as a speedup claim.
3. Measure per-thread allocation where supported, GC events and CPU call stacks using JFR or async-profiler if available. If neither is available, use instrumentation added only to diagnostic/benchmark code. Investigate `Game.copy`, `Board.copy`, `Game.getSearchKey`, `Game.repetitionKey`, `LegalMoveGenerator.generateLegalMoves`, `Game.makeMove`, `Game.getBoard`, evaluator, sorting move lists, API session copies.
4. Identify top 3 *measured* costs and identify which affect real user flows (depth-1..3 Java opponent) versus browser-based Stockfish review.
5. Add/extend small representative benchmarks only when needed: opening, tactical, middlegame with castling/en-passant rights, endgame and repetition-sensitive setup. Avoid JMH unless a microbenchmark is truly needed and explain its setup.
6. Keep production code unchanged. If test/measurement code is added, keep it isolated and explain expected overhead.

## Acceptance
- Reproducible local baseline, raw outputs, p50/p95, median allocated bytes if available, node and cutoff counts, all tied to commit and environment.
- Findings ranked by measured CPU/allocations and feasibility; recommended Phase 02 scope may be narrowed or replaced.
- A correctness baseline: full tests, perft, expected best moves and scores.
- Write findings in `05_RESULTS.md` and stop. No performance claims without actual before/after measurements.
