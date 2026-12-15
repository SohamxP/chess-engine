# PlySense — source-reviewed performance roadmap

Repository: `SohamxP/chess-engine`, `main`. Prepared after read-only inspection on 2026-12-12. **These are proposed experiments, not measured performance defects.** All paths below were inspected or confirmed in the repository tree. Verify current code before each task as the repository may have changed.

## Execution order
1. `01_PROFILE.md`: reproducible performance baseline and diagnosis (no production optimizations).
2. `02_GAME_STATE.md`: copy/make/unmake, move validation and position identity (only if profiling supports it).
3. `03_SEARCH.md`: move ordering, hashing, transposition-table and search experiments (one isolated change at a time).
4. `04_BROWSER.md`: benchmark and optimize Stockfish worker, IndexedDB caching and progressive review, avoiding features already implemented.
5. `05_RESULTS.md`: shared results ledger and regression/release gate; update after every task.

## Observations verified from source
- `ChessAI.apply` makes `Game.copy()` then calls `child.makeMove`; each cloned game copies board and repetition counts. `LegalMoveGenerator.generateLegalMoves` also makes a board copy for each pseudo-legal candidate. `Game.makeMove` validates by regenerating legal moves. This is a likely allocation/CPU hotspot, not yet profiled.
- `Game.getSearchKey()` concatenates full FEN with *sorted entries* of the repetition-count map, and the transposition table uses `Map<String,Transposition>`. The history-aware identity is deliberate: **do not replace it with a position-only hash**.
- `Game.getBoard()` returns a defensive board copy, also used by quiescence search for evaluation and ordering. Preserve public API defensiveness; investigate internal read-only views or carefully scoped engine APIs.
- `ChessAI` already has iterative deepening, alpha-beta, quiescence, transposition lookup, move ordering, and legal move list reuse. `EngineBenchmark` already reports median/p95, allocations (where available), nodes, cutoffs, TT hits; A/B search variants and parity tests exist.
- Browser code already has Stockfish 19 Lite in a single Web Worker, a versioned 8-MB-hash cache with bounded IndexedDB storage, progressive base-depth 10 plus selective confirmation at depth 16, cancellation, resumable checkpoints, and limited deep checks per pass.
- `Game` implements repetition, fivefold/75-move automatic draws, claimable threefold/50-move rules; legal-move correctness is tested with perft. These are non-negotiable invariants.

## General Codex instructions (apply to each phase)
- Work only on the named phase. Read specific referenced paths, not the entire repo or unrelated docs; inspect additional files when necessary.
- Do not silently overwrite existing benchmarks, optimize away correctness, loosen validation, or claim speedups not measured.
- Before code modifications, record commit SHA, Java version, machine, commands, test inputs, warmups, sample counts, and baseline numbers.
- After each experimental change run relevant tests and report results in `05_RESULTS.md`. Keep baseline commit/results intact and compare on the *same local hardware*, JVM flags and workload.
- Prefer one controlled experiment per commit/diff, and keep a rollback plan. Do not push, deploy, or change remote GitHub without user approval.
- When uncertain about correctness or performance, stop and document the uncertainty instead of guessing.

## Recommended interaction
Start a fresh Codex session for each phase. Give it only `00_ROADMAP.md`, the current phase file, and `05_RESULTS.md`. A single mega-prompt is not automatically cheaper: concise targeted context usually limits token use and reduces rework.
