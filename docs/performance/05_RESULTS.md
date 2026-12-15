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

## Experiments

| ID | Scope | Files | Before | After | Correctness | Decision |
|---|---|---|---|---|---|---|
| 001 | Baseline and diagnosis | This ledger and phase01/ | Tables and CSVs above | N/A | Passed | Await approval |

## Regression gate

- [x] Java `mvn --batch-mode clean verify`
- [x] Perft reference positions through depth 3
- [x] Benchmark parity and root immutability
- [x] Repetition, 50/75-move and 3/5-fold rules
- [x] Promotion, castling, en passant and undo
- [ ] Web tests, build, E2E, cold/warm cache, cancellation, resume, browser memory, worker termination and cache versioning were outside Phase 01.
- [ ] Same-machine before/after runs await an approved change.

## No invented claims

Only report measurable improvements with machine, workload and commit context. A projected gain is not a result. If unsuccessful, report the result and revert or flag the experiment.
