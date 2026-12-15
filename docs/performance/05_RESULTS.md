# PlySense — experiment ledger

## Phase 01 baseline · 2026-12-14

- SohamxP/chess-engine at `a82a26e3657db177987394bd8b780e6409f316ad`. No tracked changes. Existing untracked performance docs and web lockfile outside the Java build.
- Apple M4, 10 processors, 16 GiB RAM, macOS 27.2.1 (26B131) aarch64. Maven 3.9.12 and Java both pinned to Temurin OpenJDK 25.0.1+8-LTS, 64-bit Server VM, default G1, 256 MiB initial heap, 4 GiB max. No custom tuning. Local runs in sequence, background activity uncontrolled.
- [Environment](phase01/environment.txt) and [commands](phase01/commands.txt). First sandboxed Maven attempt failed writing the cache before tests ([log](phase01/verify.log)). [Clean verify](phase01/maven.log) passed all 213 tests with cache access, zero skips. [Perft](phase01/perft.txt) matched start 20/400/8,902, Kiwipete 48/2,039/97,862 and rook/pawn 14/191/2,812 at depths 1–3. CLI checked depth 3 for all three, JUnit covered the shallower levels.
- Unchanged [EngineBenchmark](../../src/test/java/com/chessengine/benchmark/EngineBenchmark.java) fixed FENs START, TACTICAL and ENDGAME, separate JVMs, [depth 2](phase01/depth2.csv) with 3 warmups and [depth 3](phase01/depth3.csv) with 5, then 15 samples per position and strategy. CSV files preserve every emitted row including both controls. Nearest-rank p95 is the maximum of 15. ThreadMXBean bytes are allocated per search, not retained memory. No PGNs or browser workload.

### Java opponent baseline

Medians except p95. Scores are centipawns for the side to move. Both alpha-beta modes agreed on move, score, nodes, cutoffs and TT hits across all measured runs. Unpruned scores agreed, moves were legal and root identities were preserved.

| Position | Depth | p50 ms | p95 ms | Bytes | Nodes | Cutoffs | TT hits | Q nodes | Move | Score |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---|---:|
| start | 2 | 1.515 | 2.185 | 3849152 | 86 | 59 | 0 | 66 | d2d4 | 0 |
| tactical | 2 | 2.645 | 3.072 | 9165720 | 160 | 105 | 0 | 141 | d1g4 | -503 |
| endgame | 2 | 0.141 | 0.164 | 470888 | 23 | 15 | 0 | 17 | e2e4 | 0 |
| start | 3 | 9.068 | 9.403 | 33016080 | 666 | 553 | 20 | 587 | d2d4 | 24 |
| tactical | 3 | 17.750 | 18.959 | 61094912 | 960 | 679 | 19 | 828 | d1g4 | -501 |
| endgame | 3 | 0.496 | 0.524 | 1763944 | 86 | 65 | 6 | 63 | e2e4 | 0 |

### Separate JFR diagnostic

[Profile.java](phase01/Profile.java) ran one warmup pass, then 100 recorded passes. Each pass ran depths 1–3 on the three benchmark positions plus two fixtures, then a service session per depth (create, e2e4, AI reply, undo both plies, verify initial FEN, delete). No HTTP or browser. The additional fixtures cover gaps in the original benchmark.

- Rights fixture `r3k2r/ppp2ppp/2n1bn2/3pP3/8/2N2N2/PPP2PPP/R3K2R w KQkq d6 0 12` checked both white castles and legal e5d6. Best e5f6 scored −153/−153/−129 at depths 1/2/3.
- From start, two cycles of g1f3 g8f6 f3g1 f6g8 made threefold claimable. Best d2d4 scored 24/0/24. [All 15 observed reference results](phase01/results.csv) repeated exactly, including counters, with unchanged final search keys. These extra cases check determinism only. They have no independent minimax oracle.
- [Recording](phase01/profile.jfr) and [summary](phase01/summary.csv) via [Summary.java](phase01/Summary.java). Both helpers stay outside Maven. Stack collection, allocation sampling, recording and session checks add overhead. Only the original unprofiled CSVs supply latency. Over about 12 seconds G1 recorded 171 collections with 64.19 ms total pauses and 1.028 ms longest pause across the JVM.
- Of 1,439 main-thread execution samples, 1,411 included `ChessAI.search`. Those search stacks also accounted for 5,941 allocation samples with 38,858,097,528 weighted bytes. Percentages below use those search denominators. JFR runnable stacks (requested 2 ms) approximate CPU distribution. Allocation weights (500/s throttle) estimate volume. Pooled results favor expensive positions and depths. Inlining and sampling bias limit line-level attribution. Zero samples cannot establish zero cost.

### Ranked findings and feasibility

| Search work, disjoint groups | Execution samples | Weighted allocation share | Interpretation |
|---|---:|---:|---|
| 1. Board.copy | 498 (35.3%) | 90.6% | Most actionable. Board.fromPosition appeared in 396 copy samples. Copying goes through temporary arrays, row strings and reconstruction. |
| 2. Applying simulated candidates | 304 (21.5%) | No samples | Includes Board.makeMove below legal generation and leaf samples at its call site (LegalMoveGenerator line 27). Adjacent instructions may be attributed here. |
| 3. Attack detection | 302 (21.4%) | No samples | Includes king safety checks. Effectively tied with simulation. Changing either touches rule-sensitive code. |

The summary lists overlapping inclusive stacks and separate first-match buckets. The simulation row combines call site and callee across buckets. Do not add it to the bucket totals. After board copies, remaining legal-list work and pseudo-move generation each contributed about 3.5% of allocation weight in separate buckets.

| Inclusive search path | Execution samples | Weighted bytes |
|---|---:|---:|
| ChessAI.orderedMoves | 94 | 682994616 |
| ChessAI.priority | 81 | 0 |
| Game.copy | 47 | 1469607440 |
| Game.getBoard | 35 | 1757270016 |
| Game.getSearchKey | 2 | 71230336 |
| Game.makeMove | 189 | 5303817160 |
| Game.repetitionKey | 51 | 516282680 |
| LegalMoveGenerator.generateLegalMoves | 1076 | 34325098160 |
| LegalMoveGenerator.isLegalMove | 163 | 5046138992 |
| PositionEvaluator.evaluate | 8 | 0 |

### Summary for the next session

- Legal generation included 439 of 498 board-copy execution samples and 32.17 of 35.19 GB of board-copy weight.
- Full legal lists accounted for 27.26 GB of that copy weight. Copies under Game.makeMove accounted for 4.91 GB. Revalidation generates candidates for the source piece only.
- Game.copy and defensive getBoard together were much smaller allocation sources. Preserve snapshot independence and the public defensive API.
- Move ordering included 81 samples in priority scoring. Evaluation and history-aware search keys were comparatively sparse. Histories here are short.
- Outside search, Game.copy appeared in one allocation sample and no execution samples. API snapshots and undo were exercised, but their separate cost is unresolved.
- These findings apply to the Java opponent at depths 1–3. Browser Stockfish review runs separately and was unmeasured.
- If approved, first isolate a direct, independent Board copy preserving every state field. Rerun the identical baseline and rules checks before considering broader changes.
- Defer make/unmake, validation changes and hashing. Retain history-sensitive identity, draw handling and legal en passant normalization.
- Phase 01 ends here. No production changes, before/after comparison or speedup claim. Phase 02 requires approval.

## Phase 02A · Direct Board.copy · 2026-12-14

**Decision** — Keep the direct copy. The private copy constructor allocates one outer array and clones each row once, then copies the side, four castling flags, both en passant coordinates and both clocks. It removes the intermediate matrix, row strings and reconstruction through fromPosition. Each board owns its rows. No new shared state, APIs, synchronization, rule, history, validation or search changes. As before, copying does not synchronize concurrent writes to the same mutable board.

**Provenance** — Phase 01 measured `a82a26e` and was archived in `3c699d721945104b348c927490aaec9cdbcf0fe4`. The after CSVs identify that parent plus the tested Board.java Git blob `f1a173a4869669b89ad3626342d610cb32c0d5bd`, the only production delta. [Environment](phase02a/environment.txt) matched Phase 01 except HEAD. [Commands and parity checks](phase02a/commands.txt) used unchanged EngineBenchmark, fixtures, JVM settings and sequence. Warmups were 3 at depth 2 and 5 at depth 3, then 15 samples per row. Full raw results for all strategies are in [depth 2](phase02a/depth2.csv) and [depth 3](phase02a/depth3.csv).

### Java opponent before → after

Each percentage is relative to its Phase 01 row. Approximate nodes/s divides median nodes by the reported median seconds. One local run per depth and version, background activity uncontrolled. With 15 samples p95 is the slowest observation, so tail estimates are especially noisy. These are fixed-workload measurements.

| Position, depth | p50 ms | p95 ms | Median bytes/search | Approx. nodes/s |
|---|---:|---:|---:|---:|
| start, 2 | 1.515 → 0.924 (-39.0%) | 2.185 → 1.328 (-39.2%) | 3,849,152 → 1,513,984 (-60.7%) | 56,766 → 93,074 |
| tactical, 2 | 2.645 → 0.848 (-67.9%) | 3.072 → 1.910 (-37.8%) | 9,165,720 → 3,111,792 (-66.0%) | 60,491 → 188,679 |
| endgame, 2 | 0.141 → 0.059 (-58.2%) | 0.164 → 0.082 (-50.0%) | 470,888 → 198,672 (-57.8%) | 163,121 → 389,831 |
| start, 3 | 9.068 → 3.078 (-66.1%) | 9.403 → 3.391 (-63.9%) | 33,016,080 → 12,536,504 (-62.0%) | 73,445 → 216,374 |
| tactical, 3 | 17.750 → 5.719 (-67.8%) | 18.959 → 6.191 (-67.3%) | 61,094,912 → 20,529,056 (-66.4%) | 54,085 → 167,862 |
| endgame, 3 | 0.496 → 0.184 (-62.9%) | 0.524 → 0.192 (-63.4%) | 1,763,944 → 740,200 (-58.0%) | 173,387 → 467,391 |

### Correctness

- [Clean verify](phase02a/maven.log) passed 217 tests, zero failures, errors or skips. New tests cover all squares and metadata, independent en passant and castling branches, defensive snapshots and concurrent service searches with independent undo. Invalid-depth searches now also check unchanged input identity. Existing draw, promotion, special-move and parity tests passed.
- [Depth-3 CLI](phase02a/perft.txt) reproduced start 8,902, Kiwipete 97,862 and rook/pawn 2,812. SpecialMovesTest also passed depth-3 counts 9,467, 62,379 and 89,890, plus depth-4 start and Kiwipete.
- All 18 emitted rows across three strategies matched Phase 01 on position, depth, runs, best move, score and median nodes, cutoffs, TT hits and quiescence nodes. The six production results are in the baseline table above. The harness reports aggregate counters. The separate [15 diagnostic results](phase02a/results.csv) were byte-identical to Phase 01 and repeated exactly over all 100 passes.

### JFR before → after

Unchanged Phase 01 diagnostics, one warmup pass and 100 recorded passes across depths 1–3 including rights, repetition and service sessions. [Recording](phase02a/profile.jfr) and [summary](phase02a/summary.csv). Search execution samples totaled 1,411 → 1,615 and weighted allocation totaled 38.86 → 13.86 GB. G1 collections fell from 171 to 63, summed pauses from 64.19 to 28.75 ms and longest pause from 1.028 to 0.953 ms during these recordings.

| Search path | Execution samples before → after | Weighted allocation before → after |
|---|---:|---:|
| Board.copy | 498 (35.3%) → 2 (0.1%) | 35.19 GB (90.6%) → 7.94 GB (57.3%) |
| Simulated move call site or callee | 304 (21.5%) → 506 (31.3%) | No allocation samples in either run |
| Attack detection | 302 (21.4%) → 473 (29.3%) | No allocation samples in either run |
| LegalMoveGenerator.generateLegalMoves, inclusive | 1,076 (76.3%) → 1,086 (67.2%) | 34.33 GB → 9.50 GB |

**Remaining bottleneck** — Legal move generation dominates sampled execution. Candidate simulation and king safety together accounted for 979 of 1,615 search samples. The inclusive generator overlaps these groups. Sampling near the copy and simulation boundary can shift attribution, especially after JIT inlining. The two copy samples do not establish negligible CPU cost. Shares are relative to different recordings and cannot establish a slowdown in simulation or attack detection. Board.copy remains the largest allocation source, with 7.25 GB of its 7.94 GB sampled weight under legal generation.

**Boundary and rollback** — Phase 02A ends here. No further optimizations or browser work. If a regression appears, revert the single Phase 02A commit and rerun the Phase 01 commands in a fresh output directory. The separate baseline commit stays intact.

## Experiments

| ID | Scope | Files | Before | After | Correctness | Decision |
|---|---|---|---|---|---|---|
| 001 | Baseline and diagnosis | This ledger and phase01/ | Tables and CSVs above | N/A | Passed | Archived |
| 002A | Direct board copy | Board.java, tests, ledger and phase02a/ | Phase 01 table | Paired table above | 217 passed, exact parity | Keep, stop for approval |

## Regression gate

- [x] Java `mvn --batch-mode clean verify`
- [x] Perft reference positions through depth 3
- [x] Benchmark parity and root immutability
- [x] Repetition, 50/75-move and 3/5-fold rules
- [x] Promotion, castling, en passant and undo
- [ ] Web tests, build, E2E, cold/warm cache, cancellation, resume, browser memory, worker termination and cache versioning were outside Phases 01 and 02A.
- [x] Same-machine before/after runs for Phase 02A.

## No invented claims

Only report measurable improvements with machine, workload and commit context. A projected gain is not a result. If unsuccessful, report the result and revert or flag the experiment.
