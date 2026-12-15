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

## Phase 02B · Reuse validated moves · 2026-12-14

**Keep the change.** Against three fresh runs of `403f854`, tactical and endgame searches used less time and memory at both depths. All six production cases allocated fewer bytes. Opening latency varied and showed no reliable improvement.

### What changed

Previously ChessAI copied the game and called Game.makeMove, regenerating legal moves for the source piece on every edge. The root, negamax and quiescence now traverse Game.SearchNode in all three strategies. Each node owns a private game snapshot and immutable scan. Ordering copies references. A transposition move supplies ordering priority only.

The read-only traversal type is visible across Java packages. Its constructors and the actual move application are private. Child creation requires an ongoing position and an identity match in that node's own list. An equal move from another scan, a previous occurrence of the same position or external coordinates cannot authorize a child. A linear identity scan and a node object per position are the tradeoff. Generators currently allocate fresh move objects. Future move interning would require revisiting this invariant.

Only a fresh copy of the node's exact position is advanced. Both paths use the same board mutation and repetition recording. Public makeMove and playMove retain their checks, including analysis versus terminal play behavior. API sessions still call playMove for both sides. Board access remains defensive. The repeated-generation control still regenerates at move ordering.

### Evidence and correctness

- The [environment](phase02b/environment.txt) matched Phase 02A. [Commands](phase02b/commands.txt) and [benchmark runner](phase02b/benchmark.sh) used the same unmodified positions, JVM settings, warmups (3/5) and 15 measurements per row. [Raw files](phase02b/) use a1–a3 for clean `403f8546fdfee03ec044712e76f9829a87103ff9` and b1–b3 for the candidate. Candidate headers add Game and ChessAI Git blob IDs to the parent SHA. The original compiled classes were kept outside Maven clean.
- [Baseline](phase02b/baseline.log) passed 217 tests. [Candidate](phase02b/maven.log) passed 220, zero failures, errors or skips. SearchNodeTest covers foreign, stale, forged and illegal moves, defensive snapshots, sibling traversal, special moves, clocks, history, claims and fivefold termination. Concurrent session search and undo, API rejection, draw rules and input preservation also passed.
- Existing perft tests and [direct search traversal](phase02b/SearchPerft.java) matched [all eight counts](phase02b/perft.csv). Depth 3 gave 8,902 / 97,862 / 2,812 / 9,467 / 62,379 / 89,890 and depth 4 gave 197,281 / 4,085,603.
- [Comparison](phase02b/compare.py) verified 18 benchmark rows per run against both archives (108 new rows). Best moves, scores, median nodes, cutoffs, TT hits and quiescence nodes matched exactly. [All 15 diagnostics](phase02b/results.csv) matched both previous CSVs byte for byte and repeated exactly during 100 recorded passes.

### Incremental results from Phase 02A to 02B

Each depth ran in a fresh JVM in A1, B1, B2, A2, A3, B3 order. Entries are medians of three JVM summaries for the production strategy. Approximate nodes/s uses the displayed p50. [Ranges and archived values](phase02b/comparison.csv) include each minimum and maximum. With 15 samples, each JVM's p95 is its maximum. These are descriptive results from one machine, with uncontrolled background activity.

| Position, depth | p50 ms | p95 ms | Median bytes/search | Approx. nodes/s |
|---|---:|---:|---:|---:|
| start, 2 | 0.716 → 0.667 (-6.8%) | 1.064 → 1.211 (+13.8%) | 1,513,984 → 1,430,232 (-5.5%) | 120,112 → 128,936 |
| tactical, 2 | 0.803 → 0.688 (-14.3%) | 1.058 → 0.802 (-24.2%) | 3,111,184 → 2,285,576 (-26.5%) | 199,253 → 232,558 |
| endgame, 2 | 0.061 → 0.055 (-9.8%) | 0.083 → 0.067 (-19.3%) | 198,672 → 169,784 (-14.5%) | 377,049 → 418,182 |
| start, 3 | 3.107 → 3.167 (+1.9%) | 4.397 → 3.444 (-21.7%) | 12,490,800 → 11,812,144 (-5.4%) | 214,355 → 210,294 |
| tactical, 3 | 5.665 → 4.167 (-26.4%) | 6.007 → 4.298 (-28.5%) | 20,529,056 → 15,007,400 (-26.9%) | 169,462 → 230,382 |
| endgame, 3 | 0.191 → 0.150 (-21.5%) | 0.219 → 0.177 (-19.2%) | 740,200 → 604,120 (-18.4%) | 450,262 → 573,333 |

The tactical and endgame p50 ranges did not overlap between builds at either depth. Opening depth 3 overlapped (3.037–3.196 vs 3.044–3.202 ms), with a 1.9% higher median. Opening depth 2 p95 rose 13.8%, including one 3.318 ms run. The lower allocations were consistent even in the opening. No general opening speedup is established.

### Cumulative results from Phase 01 to 02B

Direct change from the single archived Phase 01 run to the Phase 02B median. The original Phase 01 table above supplies the starting values.

| Position, depth | p50 | p95 | Bytes/search |
|---|---:|---:|---:|
| start, 2 | -56.0% | -44.6% | -62.8% |
| tactical, 2 | -74.0% | -73.9% | -75.1% |
| endgame, 2 | -61.0% | -59.1% | -63.9% |
| start, 3 | -65.1% | -63.4% | -64.2% |
| tactical, 3 | -76.5% | -77.3% | -75.4% |
| endgame, 3 | -69.8% | -66.2% | -65.8% |

### JFR and stopping point

The unchanged Phase 01 workload ran once after the timing runs. [Recording](phase02b/profile.jfr) and [summary](phase02b/summary.csv) compared with [02A](phase02a/summary.csv) show 151/1,615 → 1/1,411 search execution samples containing LegalMoveGenerator.isLegalMove. The [remaining stack](phase02b/validation-stack.txt) checks legal en passant availability inside repetitionKey. No recursive search call to Game.makeMove remains.

Legal generation still accounted for 904/1,411 samples (64.1% inclusive). Simulation and attack detection accounted for 405 and 413 samples respectively. Board.copy remained the largest allocation source at 6.54 of 12.56 GB weighted search allocation (52.1%). G1 collections changed from 63 to 57, summed pauses from 28.75 to 26.49 ms and longest pause from 0.953 to 1.058 ms. These are sampled stack distributions and whole-recording GC observations. Use the thread counters above for bytes per search.

Stop at 02B. No changes to attack detection, search heuristics, hashing, board representation or undo. Rollback is a revert of the single 02B commit, preserving 02A.

## Phase 02C · Reversible candidate simulation · 2026-12-14

**Keep the change.** All six production cases had lower p50 and allocation in every candidate JVM than in any corresponding baseline JVM. Opening p50 and p95 both improved at both depths. The benefit supports the extra restoration code, with no change to recursive search.

### Scope and invariants

- Game.getAllLegalMoves delegates one row-major scan to LegalMoveGenerator. The scan appends directly to one result list and returns an immutable copy. Per-piece queries use their own scan. Both preserve candidate order, castling transit checks and the generated Move objects used for node authorization.
- Board.candidateTest captures one independent scratch copy per scan. It runs the existing Board.makeMove and a read-only king-safety check. The finally block restores one or two complete ranks from the unchanged source and copies all flags, en passant coordinates and clocks. This includes promotions, captures, the en passant victim and the castling rook. No per-move undo object or shared scratch state.
- The predicate is single-scan and requires a fixed source. New rules that write outside the two ranks or add board metadata must update restoration and tests. Full-side generation also avoids intermediate per-piece legal lists. Measurements cover the combined scan change and cannot isolate the contribution of each allocation source.
- Game.SearchNode snapshots, move authorization, public validation, defensive board access, history recording, adjudication, attack detection and ChessAI are unchanged.

### Verification and reproducibility

- [Baseline](phase02c/baseline.log) at `af6c15b2b39a03cf7e5b1bebdef85c086544b8e2` passed 220 tests. [Candidate](phase02c/maven.log) passed 225 with no failures, errors or skips. Candidate CSV headers include the three tested production Git blob IDs.
- [Round trips](../../src/test/java/com/chessengine/board/CandidateSimulationTest.java) checked intermediate FEN against fresh copies and exact restoration across siblings, accepted, rejected and throwing checks, both castles, en passant, promotions, rook captures, rights and clocks. [Differential tests](../../src/test/java/com/chessengine/rules/LegalMoveDifferentialTest.java) compared per-piece and full ordered move lists against the 02B algorithm at 1,000 reachable positions (seed 0x02C2026, restart every 100 plies or on termination). Four workers shared an AI and two roots, comparing scans and results with serial runs. Existing session isolation and stale-move tests also passed.
- Both the existing suite and [direct search perft](phase02c/perft.csv) matched depth 3 counts 8,902 / 97,862 / 2,812 / 9,467 / 62,379 / 89,890 and depth 4 counts 197,281 / 4,085,603.
- [Parity check](phase02c/compare.py) verified all 108 new benchmark rows against Phase 01 and the archived 02B runs. Moves, scores, nodes, cutoffs, TT hits and quiescence counters matched. [All 15 diagnostic results](phase02c/results.csv) repeated exactly across 100 passes and matched all three previous phases byte for byte.
- Same [environment](phase02c/environment.txt), [commands](phase02c/commands.txt), [runner](phase02b/benchmark.sh) and fixtures. The [raw files](phase02c/) use b1–b3 for clean 02B classes and c1–c3 for 02C. Order was B1, C1, C2, B2, B3, C3, sequentially, fresh JVM per depth, 3/5 warmups at depth 2/3 and 15 measurements per strategy and position. Timing excludes JFR.

### Incremental results from 02B to 02C

Production alpha-beta search. Figures are medians of three independent JVM summaries per build. Nodes/s uses the reported median node count and rounded p50. [Comparison CSV](phase02c/comparison.csv) includes min, median and max for every metric.

| Position, depth | p50 ms | p95 ms | Median bytes/search | Approx. nodes/s |
|---|---:|---:|---:|---:|
| start, 2 | 0.867 → 0.537 (-38.1%) | 1.297 → 0.975 (-24.8%) | 1,430,232 → 600,784 (-58.0%) | 99,193 → 160,149 (+61.5%) |
| tactical, 2 | 0.818 → 0.537 (-34.4%) | 1.003 → 0.774 (-22.8%) | 2,285,576 → 859,600 (-62.4%) | 195,599 → 297,952 (+52.3%) |
| endgame, 2 | 0.055 → 0.046 (-16.4%) | 0.072 → 0.061 (-15.3%) | 170,544 → 97,960 (-42.6%) | 418,182 → 500,000 (+19.6%) |
| start, 3 | 3.038 → 1.941 (-36.1%) | 3.356 → 2.376 (-29.2%) | 11,828,128 → 4,534,152 (-61.7%) | 219,223 → 343,122 (+56.5%) |
| tactical, 3 | 4.581 → 2.814 (-38.6%) | 5.341 → 3.144 (-41.1%) | 15,048,704 → 5,386,712 (-64.2%) | 209,561 → 341,151 (+62.8%) |
| endgame, 3 | 0.180 → 0.121 (-32.8%) | 0.213 → 0.156 (-26.8%) | 608,976 → 353,104 (-42.0%) | 477,778 → 710,744 (+48.8%) |

**Opening check.** Depth 2 p50 ranged from 0.866–1.460 to 0.410–0.818 ms and p95 from 1.288–1.993 to 0.813–1.130 ms. Depth 3 p50 ranged from 2.972–3.218 to 1.891–2.048 ms and p95 from 3.298–4.721 to 2.155–2.561 ms. No opening regression was observed. These are small local samples with uncontrolled background activity. Each run's p95 is the maximum of 15. One candidate depth-3 endgame run reached 0.384 ms p95, above the baseline range of 0.176–0.223 ms, despite a lower median p95.

### Cumulative results from Phase 01 to 02C

Each change uses the original single-run Phase 01 value as its denominator and the 02C median as its endpoint.

| Position, depth | p50 | p95 | Bytes/search | Approx. nodes/s |
|---|---:|---:|---:|---:|
| start, 2 | -64.6% | -55.4% | -84.4% | +182.1% |
| tactical, 2 | -79.7% | -74.8% | -90.6% | +392.6% |
| endgame, 2 | -67.4% | -62.8% | -79.2% | +206.5% |
| start, 3 | -78.6% | -74.7% | -86.3% | +367.2% |
| tactical, 3 | -84.1% | -83.4% | -91.2% | +530.8% |
| endgame, 3 | -75.6% | -70.2% | -80.0% | +309.9% |

### JFR and decision boundary

Same diagnostic workload including service sessions, one warmup and 100 recorded passes. [02B summary](phase02b/summary.csv), [02C recording](phase02c/profile.jfr) and [02C summary](phase02c/summary.csv). Compare the stable Game.getAllLegalMoves stack across versions. The old helper's line-27 simulation classification refers to the old code and is excluded from interpretation.

| Search measurement | 02B | 02C |
|---|---:|---:|
| Execution samples | 1,411 | 1,030 |
| Full legal list, inclusive | 1,004 (71.2%) | 631 (61.3%) |
| Attack detection | 413 (29.3%) | 371 (36.0%) |
| Weighted search allocation | 12.56 GB | 4.48 GB |
| Board.copy weight | 6.54 GB (52.1%) | 0.74 GB (16.5%) |
| Board.copy within full legal lists | 6.44 GB | 0.32 GB |
| JVM collections / summed pauses | 57 / 26.49 ms | 29 / 16.28 ms |

Attack detection is the largest separate execution group. Pseudo-legal move generation has the largest separate sampled allocation weight (2.23 GB, 49.8%). Inclusive categories overlap. Changing sample shares do not establish absolute method timings. Thread allocation counters in the paired table are the per-search measurements.

Stop after 02C. Revert only the 02C commit if a regression appears. No recursive make/unmake or other performance work was undertaken.

## Phase 02D · Direct attack matching · 2026-12-14

**Keep the simpler piece comparisons.** In a separate warmed check the median time for a pass through six searches fell 3.35%, with a lower median in five of six JVM pairs. Standard opening tail latency was mixed. There is no consistent allocation gain.

### Investigation and choice

The [stack breakdown](phase02d/attacks.awk) groups each main-thread search execution sample by its deepest AttackDetector frame. The [02C counts](phase02d/attacks-before.txt) partition the 371 attack samples out of 1,030 total. Inlining and sampling limit attribution, especially to individual lines.

| Priority | Baseline observation | Decision |
|---|---|---|
| 1. Piece matching | 175 samples in matches, all with Character.toLowerCase on the stack. 155 came from knight probes and 20 from king probes. | Select the exact pawn, knight and king symbols by attacking color once per piece type and compare directly. Small, local and stateless. |
| 2. Sliding rays | 141 samples in attackedAlong. Direction vectors are already static and each ray stops at the first blocker. | No evidence separating direction arithmetic from square reads. Reworking blocker logic carries greater rule risk. |
| 3. Fixed offsets and temporary arrays | 52 remaining isSquareAttacked samples. Knight offsets are already static. The pawn loop has a two-element array in source, but no sampled attack allocations. | No demonstrated allocation bottleneck here. No lookup tables added. |
| 4. King lookup | Only 3 samples in isKingInCheck outside the square check. | A cache would add state to every copy, move and restoration without strong evidence. |

Pseudo-legal generation creates move objects and lists before legality checks. It accounted for 49.8% of 02C weighted allocation in the summary's MoveGenerator bucket. This is separate from the detector. No move generators were rewritten.

The only production edit is in [AttackDetector](../../src/main/java/com/chessengine/rules/AttackDetector.java). It uses the existing case-sensitive chess alphabet. Bounds, offsets, attack order, pins, ray blocking, adjacent kings and castling checks follow the same paths. Board metadata, scratch restoration, independent search nodes and move authorization are unchanged.

### Verification

- [Clean baseline](phase02d/baseline.log) at `4c92d0c8af9ec6d9264086e0e58d413631d0f34b` passed 225 tests. [Candidate](phase02d/maven.log) passed 229 with zero failures, errors or skips. The CSV headers identify the parent and AttackDetector Git blob.
- The [frozen 02C implementation](../../src/test/java/com/chessengine/rules/ReferenceAttackDetector.java) supplies the oracle for both ordered legal moves and [attack maps](../../src/test/java/com/chessengine/rules/AttackDifferentialTest.java). Seed 0x2D2026 produced 1,000 distinct reachable piece placements, with 128,000 square/color comparisons plus both king checks. Fixtures also cover pinned knights, adjacent kings, discovered and double checks, castling through attack, promotion and en passant.
- The existing seeded legal-list comparison, node identity checks, parallel searches, session isolation and scratch round trips (including exceptions) passed. [Search perft](phase02d/perft.csv) matched 8,902 / 97,862 / 2,812 / 9,467 / 62,379 / 89,890 at depth 3 and 197,281 / 4,085,603 at depth 4.
- [Parity checks](phase02d/compare.py) matched every move, score, node count, cutoff, TT hit and quiescence count reported in all 108 new rows against Phase 01 and archived 02C. [Diagnostic output](phase02d/results.csv) was identical to all previous phases across 15 fixtures, repeated over 100 passes.

### Incremental results from 02C to 02D

[Environment](phase02d/environment.txt), [commands](phase02d/commands.txt) and [raw files](phase02d/) follow the 02C protocol. Clean baseline classes and the candidate ran sequentially in C1, D1, D2, C2, C3, D3 order. Each depth used a fresh JVM with 3/5 warmups respectively and 15 samples per position and strategy. These are medians of three JVM summaries for production search. Approximate nodes/s uses the reported p50. [Variability](phase02d/comparison.csv) includes minima and maxima for all metrics.

| Position, depth | p50 ms | p95 ms | Median bytes/search | Approx. nodes/s |
|---|---:|---:|---:|---:|
| start, 2 | 0.473 → 0.440 (-7.0%) | 0.897 → 1.661 (+85.2%) | 610,048 → 600,784 (-1.5%) | 181,818 → 195,455 (+7.5%) |
| tactical, 2 | 0.485 → 0.457 (-5.8%) | 0.706 → 0.681 (-3.5%) | 855,896 → 858,080 (+0.3%) | 329,897 → 350,109 (+6.1%) |
| endgame, 2 | 0.046 → 0.045 (-2.2%) | 0.063 → 0.062 (-1.6%) | 97,960 → 98,152 (+0.2%) | 500,000 → 511,111 (+2.2%) |
| start, 3 | 1.938 → 1.909 (-1.5%) | 2.075 → 2.097 (+1.1%) | 4,573,088 → 4,576,944 (+0.1%) | 343,653 → 348,874 (+1.5%) |
| tactical, 3 | 2.951 → 2.618 (-11.3%) | 3.112 → 2.711 (-12.9%) | 5,385,400 → 5,296,368 (-1.7%) | 325,313 → 366,692 (+12.7%) |
| endgame, 3 | 0.132 → 0.111 (-15.9%) | 0.150 → 0.133 (-11.3%) | 353,840 → 346,528 (-2.1%) | 651,515 → 774,775 (+18.9%) |

**Opening and variability.** Opening depth-2 p95 rose 85.2% (ranges 0.794–1.349 vs 0.890–1.767 ms). Depth-3 p95 rose 1.1% with overlapping ranges. Each p95 is the maximum of just 15 measurements. Both opening p50 ranges also overlap. Tactical and endgame p50 ranges separated at both depths. The standard results alone do not establish a consistent opening benefit.

**Supplementary check.** Because of the opening tail result, [WarmSearch](phase02d/WarmSearch.java) ran six additional fresh JVM pairs, alternating which build went first. Each JVM ran 100 warmup and 150 measured passes through the same three production searches at depth 2 then 3. Each pass summed the six timed calls, checking deterministic results outside timing. [Raw summaries](phase02d/warm.csv) are in nanoseconds. Across six JVM medians, the summed pass fell from 5.453 to 5.271 ms and p95 from 5.898 to 5.782 ms. Opening p95 fell from 0.282 to 0.271 ms at depth 2 and 2.054 to 1.949 ms at depth 3. The short-run tail increase did not recur under sustained load. Its cause remains unresolved. These measurements are separate from the standard tables, with uncontrolled background activity and no claim of statistical significance.

### Cumulative results from Phase 01 to 02D

Direct change from the original single-run Phase 01 values to the 02D standard-run medians.

| Position, depth | p50 | p95 | Bytes/search | Approx. nodes/s |
|---|---:|---:|---:|---:|
| start, 2 | -71.0% | -24.0% | -84.4% | +244.3% |
| tactical, 2 | -82.7% | -77.8% | -90.6% | +478.8% |
| endgame, 2 | -68.1% | -62.2% | -79.2% | +213.3% |
| start, 3 | -78.9% | -77.7% | -86.1% | +375.0% |
| tactical, 3 | -85.3% | -85.7% | -91.3% | +578.0% |
| endgame, 3 | -77.6% | -74.6% | -80.4% | +346.8% |

### JFR and stopping point

[Recording](phase02d/profile.jfr), [summary](phase02d/summary.csv) and [detector breakdown](phase02d/attacks-after.txt) use the unchanged diagnostic workload. Attack stacks went from 371/1,030 (36.0%) to 303/987 (30.7%). The new breakdown had 186 square-check, 112 sliding-ray and 5 king-lookup samples. No sampled attack stack contained Character.toLowerCase. Sampling shares are relative and do not quantify absolute method speed. Pseudo-legal generation remained the largest separate allocation group at 1.80 of 4.47 GB weighted search allocation. G1 recorded 29 collections in both runs with summed pauses of 16.28 → 16.12 ms.

No new board state or recursive changes. Stop after 02D. Revert only the local 02D commit if needed. GitHub was explicitly updated through accepted 02C before this experiment.

## Phase 03A · Expanded baseline and search audit · 2026-12-15

**Stopped at the correctness gate.** At [ChessAI.java lines 165–167](../../src/main/java/com/chessengine/ai/ChessAI.java#L165-L167), the quiescence limit returns static evaluation before checking whether the moving side is in check. This pre-existing behavior changed a root score in a controlled diagnostic. No production edits, killer heuristic, search optimization or strength claims. Geometric speedup, median improvement and regression counts require a candidate and are therefore unavailable.

### Frozen corpus and baseline

- Local `44e67c55a916d9c44c9f8dd1b3454d77dbd2134c` on perf/java-engine. [Environment](phase03a/environment.txt) matches 02D except HEAD. [Commands](phase03a/commands.txt) use Temurin 25.0.1+8, default G1 and a 4 GiB max heap on the same M4.
- [Corpus](phase03a/corpus.tsv) and [SHA-256](phase03a/corpus.sha256) frozen before measurement. Six openings, six tactical positions, six quiet middlegames, six endgames, five rules fixtures and three history fixtures. The first three historical benchmark positions are represented by start, poisoned-rook and pawns. The original EngineBenchmark is unchanged.
- [Runner](phase03a/Corpus.java) replays UCI sequences through legal play. The [pilot](phase03a/pilot.csv) sized the workload and is excluded. [JVM 1](phase03a/baseline-1.csv), [JVM 2](phase03a/baseline-2.csv) and [JVM 3](phase03a/baseline-3.csv) ran sequentially. Each preheated on three depth-2 passes, then ran five warmups and 20 measurements per case. All 32 roots at depths 2–4 plus six smaller depth-5 cases gave 102 cases and 6,120 recorded searches. The depth-5 subset is deliberately cheaper.
- The runner times only production search and records per-thread allocated bytes. It checks legal moves, root identity and deterministic results including all counters. The [summarizer](phase03a/summarize.py) checks cross-JVM identity and computes nearest-rank p50/p95 within each JVM, then the median across JVMs. The [per-case table](phase03a/summary.csv) includes ranges, approximate nodes/s, quiescence nodes, cutoffs, TT hits, scores and UCI moves. Local timings are descriptive. No CI latency thresholds.

| Depth | Cases | Median case p50 ms | Median case p95 ms | Median case bytes | Total nodes for one pass | Quiescence nodes |
|---|---:|---:|---:|---:|---:|---:|
| 2 | 32 | 0.485 | 0.499 | 1,105,612 | 20,069 | 19,331 |
| 3 | 32 | 2.559 | 2.743 | 5,533,200 | 97,242 | 93,477 |
| 4 | 32 | 14.407 | 14.736 | 28,980,732 | 456,513 | 425,607 |
| 5 | 6 | 2.565 | 2.784 | 6,649,628 | 14,745 | 11,388 |

### Material quiescence finding

[Instrumentation](phase03a/instrument.py) generates a separate class under target. The [audit](phase03a/Audit.java) first requires the traced baseline to equal each original SearchResult. It then tests sensitivity by allowing exactly one extra reply only at checked nonterminal leaves at quiescence ply eight. This bounded probe can itself reach another checked leaf. Its score is diagnostic, not a proposed fix or an independent exact value.

- [Audit rows](phase03a/audit.csv) cover iterative-deepening visits, including repeated positions and earlier iterations. In 25 of 102 searches, 2,870 visits reached the cap in check. Of those, 69 had only one legal reply and it captured a piece on its destination.
- [Witness lines](phase03a/lines.txt) record the largest static change per case with a sole capturing reply leading to a nonterminal, unchecked position. Fields are fixture and requested depth, UCI line, checked FEN, static cp, forced move and resulting cp from the same side. [Independent replay](phase03a/Replay.java) verified [all 12 recorded lines](phase03a/replay.txt) through public checked play. For example, Kiwipete depth 2 ends a line in check at −431 cp for White. The only legal move, a1d1, takes the checking queen and yields +475 cp.
- At **countercheck depth 3**, the root changed from −354 to −425 cp under the probe. Both chose c4c5. The other 101 scores and all 102 selected moves matched. The recorded witness for a search need not be the line responsible for its root change.
- Terminal adjudication runs before the cutoff, so the demonstrated failure involves a live checked position with available evasions. Both search modes share this cutoff. Agreement with the unpruned reference cannot certify it.

### Other checks

- TT lookup uses an adequate-depth guard, exact returns, lower bounds to raise alpha and upper bounds to lower beta. Stores compare the result to the original window. Of 4,993 hits, none qualified for score reuse in this corpus. They supplied preferred moves only. The audit therefore does not dynamically establish correct bound reuse.
- Mate scores include ply. The current table is per search, and the full FEN, side to move and repetition counts constrain a hit to the same ply. No cross-ply hit occurred. The back-rank fixture returned e1e8 and +99,999 at depths 2–4. Revisit mate normalization if identity or table lifetime changes.
- Stable root ordering and strict greater-than replacement preserve first-best ties. No measured nondeterminism. [Draw checks](phase03a/draws.txt) confirm that identical rook FENs with different histories diverge after h7h8 (fivefold vs ongoing). Claimed draws return zero and no move. The engine intentionally does not auto-claim. Mate/stalemate precede automatic draw tests.
- [Maven](phase03a/maven.log) passed all 229 tests with zero skips. [Search perft](phase03a/perft.csv) matched the six depth-3 and both depth-4 references.
- [Reference comparisons](phase03a/reference.csv) used [separate JVMs](phase03a/reference.py) and [public searches](phase03a/Reference.java) with a four-second wall limit per case including startup. All 68 completed cases agreed on score and move (29/24/9/6 at depths 1/2/3/4). Eight timed out, including countercheck at depth 1. Deeper unpruned runs on those fixtures were skipped. There is no unpruned depth-3 countercheck result.

**Decision** — Resolve the in-check quiescence policy separately before testing killer moves. No heuristic or production fix was made.

## Phase 03-Q · Checked quiescence · 2026-12-15

**Keep the correctness fix.** The immediate baseline was `97689d6` with identical production sources to `44e67c5`. [Commands](phase03q/commands.txt) and [environment](phase03q/environment.txt) reproduce the experiment. The original [audit](phase03q/before-audit.csv) and [12 lines](phase03q/before-lines.txt) matched Phase 03A byte for byte. Its one-reply diagnostic changed countercheck at depth 3 from −354 to −425 cp.

[Quiescence](../../src/main/java/com/chessengine/ai/ChessAI.java#L154) still adjudicates terminal positions first. Ply 8 ends optional tactics. A live check always searches legal evasions including quiet moves, with the existing alpha-beta window and cutoffs. Each countercheck advances both counters, so mate distance uses the actual root ply. After the limit the first unchecked position ends the line. Move ordering, evaluation weights, state handling and public interfaces are unchanged.

Automatic fivefold repetition and the 150-halfmove rule still terminate play. Only captures and pawn moves reset the clock. Captures reduce piece count and each pawn has finitely many advances before promotion or removal. This bounds legal sequences even with repeated counterchecks. No extra resource cutoff or incomplete result was needed in testing. This argument does not guarantee a particular JVM stack or time budget for adversarial positions.

### Correctness evidence

- [229 baseline tests](phase03q/before-maven.log) passed. Four of six [new tests](../../src/test/java/com/chessengine/ai/QuiescenceTest.java) [failed before the fix](phase03q/red.log). [Clean verify](phase03q/maven.log) passed all 235, including concurrent isolation, with zero skips. [All eight perft counts](phase03q/perft.csv) and [draw diagnostics](phase03q/draws.txt) matched.
- The bounded test oracle exhausts legal replies via public game copies, shares the static evaluator at unchecked leaves and fails if its bound leaves a check unresolved. It covers forced capture, quiet blocks, seven successive rook counterchecks followed by an evasion (synthetic q8 through q16), counterchecking mate at different absolute plies, stalemate, threefold claims, fivefold and 75-move termination. Both search modes agree. [Public replay](phase03q/replay.txt) and [boundary scores](phase03q/witnesses.csv) confirm all 12 lines in both modes, including Kiwipete −431 → +475 after a1d1.
- [Unpruned comparisons](phase03q/reference.csv) agreed on score and move for all 68 completions (29/24/9/6 at depths 1–4). Eight exceeded the original four-second process limit and deeper comparisons there were skipped. Countercheck timed out at depth 1, so its depth-3 score has no full unpruned confirmation.
- [Case differences](phase03q/changes.csv) show one root score change, countercheck depth 3, −354 → −425 cp with c4c5, consistent with the isolated evasion probe. All 102 selected moves stayed legal and identical. Root keys and repeated results were stable. Only cases that previously stopped in check changed search statistics. Revised leaf values affect pruning and subsequent iterations, including six additional TT hits at countercheck depth 4 with unchanged −475 cp and d2d4.
- [Instrumentation](phase03q/trace.py) and [checks](phase03q/Trace.java) ran separately from timings. [Per-case depth counts](phase03q/depths.csv) sum to the production quiescence counts. Before, 2,870 of 45,960 checked nonterminal visits stopped at q8 across 25 cases. After, all 45,594 such visits searched a reply and zero invoked static evaluation. Maximum corpus qply rose from 8 to 11 (absolute ply 12 → 15, deepest in Kiwipete depth 4). Of 542,920 visits, 3,799 reached q9, 100 q10 and 10 q11. [Report](phase03q/report.txt) includes every depth.

### Corrected baseline for future comparisons

The [frozen corpus](phase03a/corpus.tsv) and runner are unchanged. Three sequential independent Temurin 25 JVMs on the M4 used three depth-2 preheat passes, five warmups and 20 measured searches per case. [Run 1](phase03q/baseline-1.csv), [run 2](phase03q/baseline-2.csv) and [run 3](phase03q/baseline-3.csv) contain 6,120 measurements. Compare the [archived Phase 03A results](phase03a/summary.csv) with the [fresh corrected baseline](phase03q/summary.csv). Each cell shows before → after. Latency and bytes are medians across cases of median JVM estimates using nearest ranks within each JVM. Nodes include all iterations for one pass. Depth 5 uses the six smaller fixtures.

| Depth | Cases | p50 ms | p95 ms | Bytes/search | Nodes | Quiescence nodes |
|---|---:|---:|---:|---:|---:|---:|
| 2 | 32 | 0.485 → 0.486 | 0.499 → 0.500 | 1,105,612 → 1,105,612 | 20,069 → 20,249 | 19,331 → 19,511 |
| 3 | 32 | 2.559 → 2.513 | 2.743 → 2.705 | 5,533,200 → 5,533,104 | 97,242 → 93,807 | 93,477 → 90,042 |
| 4 | 32 | 14.407 → 14.154 | 14.736 → 15.198 | 28,980,732 → 28,980,732 | 456,513 → 452,869 | 425,607 → 421,979 |
| 5 | 6 | 2.565 → 2.505 | 2.784 → 2.671 | 6,649,628 → 6,649,628 | 14,745 → 14,745 | 11,388 → 11,388 |

**Cost of correctness.** Nodes increased in 20 cases, fell in four and stayed equal in 78. Kiwipete had the largest absolute increase (+2,193 nodes at depth 4) and relative increase (+5.55% nodes and +5.45% bytes at depth 3). French depth 2 had the largest observed p95 increase (+9.33%). Total nodes fell from 588,569 to 581,670, driven by countercheck depths 3 and 4 (−12,575 combined). Excluding those two cases adds 5,676 nodes overall. [Comparison script](phase03q/compare.py) reports ratios as corrected / archived. These separate timing runs support a new baseline only. No speedup or playing-strength claim. Stopped before heuristics.

## Phase 03B · Killer moves · 2026-12-15

### Scope and method

The candidate adds two quiet cutoff moves at each internal search ply. One search owns the pairs across all its iterations. A new distinct cutoff moves to the front and the previous first choice becomes second. Captures, en passant and promotions cannot enter the pairs. A TT match remains first, followed by tactics, the two quiet hints by recency, and the other quiet moves. The existing stable sort and center score break ties. Only generated move objects reach child creation. Root order, strict root tie handling, quiescence rules, evaluation, game state and APIs are unchanged.

- [Environment](phase03b/environment.txt) and [commands](phase03b/commands.txt) identify corrected baseline `511ba02` and candidate ChessAI blob `2eefaa8c91c670bf9126e5c864af607e6bdc8b9d`. The M4 used Temurin 25.0.1+8 with default G1 and 4 GiB maximum heap. Baseline classes were saved before rebuilding the candidate.
- The unchanged [32-position corpus](phase03a/corpus.tsv) passed its SHA-256 check. The [runner](phase03a/Corpus.java) used three depth-2 preheat passes, five warmups and 20 timed searches per case. Six independent sequential JVMs ran in paired order [B1](phase03b/base-1.csv), [C1](phase03b/cand-1.csv), [C2](phase03b/cand-2.csv), [B2](phase03b/base-2.csv), [B3](phase03b/base-3.csv), [C3](phase03b/cand-3.csv). Each build contributed 6,120 measurements. B denotes baseline and C denotes candidate. Diagnostics were excluded from timing.
- [Baseline](phase03b/base-summary.csv) and [candidate](phase03b/cand-summary.csv) use the [same summarizer](phase03a/summarize.py). Nearest-rank p50/p95 and allocated bytes per search are summarized by the median of three JVM estimates with per-case ranges. [Analysis](phase03b/compare.py) weights cases equally for the geometric mean of baseline/candidate p50 and the median percentage change. Positive reductions mean lower candidate values. Work and allocation totals sum one representative search per case including all iterative passes. The selected depth-5 subset is smaller and cheaper.

### Correctness and ordering evidence

- [Baseline Maven](phase03b/baseline.log) passed 235 tests. [Candidate clean verify](phase03b/maven.log) passed 239 with zero skips. [Four new tests](../../src/test/java/com/chessengine/ai/KillerMoveTest.java) cover recency, duplicates, replacement, independent pairs, captures, en passant, promotion, stale objects, ordering and concurrent searches on one engine. All [eight perft counts](phase03b/perft.csv) matched.
- The baseline exactly reproduced Phase 03-Q scores, moves and work counters. All 102 candidate scores and moves matched. No move changes required full-window investigation. Legal moves, root identity and deterministic results were checked throughout. [Unpruned comparisons](phase03b/reference.csv) matched on score and move for all 68 completions. The four-second cap expired at depth 1 for kiwipete, central-tension and countercheck and at depth 2 for queens-gambit, italian, french, promotion-net and castle-ep. Deeper unpruned checks there were skipped.
- [Instrumented copies](phase03b/instrument.py) and [probe](phase03b/Probe.java) reproduced uninstrumented counters for both [baseline](phase03b/base-probe.csv) and [candidate](phase03b/cand-probe.csv). All 37,376 checked candidate quiescence visits at nonterminal positions searched a reply without static evaluation. Maximum qply remained 11 and all [12 witness scores](phase03b/cand-witnesses.csv) matched in both modes. TT hits went from 4,999 to 4,996. Neither build found any adequate-depth exact, lower or upper entry, so no score reuse was newly exercised. These runs do not establish TT bound correctness on other workloads.
- Across one corpus pass, 47,244 legal quiet hints matched after excluding TT choices. Of those, 17,033 were reached and 12,062 caused cutoffs, out of 15,274 total quiet move cutoffs. These include moves that might also have cut off without the heuristic. Total cutoffs fell from 395,775 to 343,771 and quiescence visits from 542,920 to 453,358.

### Performance

[Aggregates](phase03b/aggregate.csv) show baseline → candidate medians across cases in milliseconds. The percentage column takes the median of individual case p50 reductions, which can differ from comparing the two column medians. Counts use strict p50 comparisons. Pair ranges show geometric mean speedups across the three independent pairs.

| Depth | Faster / tied / slower | Geometric mean | Pair range | Median p50 reduction | p50 ms | p95 ms | Nodes | Allocation reduction |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 2 | 11 / 0 / 21 | 1.052× | 1.033–1.078× | −2.39% | 0.474 → 0.403 | 0.486 → 0.414 | 20,249 → 18,765 (−7.33%) | 7.19% |
| 3 | 15 / 0 / 17 | 1.039× | 1.019–1.055× | −1.08% | 2.464 → 2.520 | 2.600 → 2.564 | 93,807 → 88,457 (−5.70%) | 5.86% |
| 4 | 26 / 0 / 6 | 1.170× | 1.154–1.188× | 9.18% | 13.888 → 13.504 | 14.392 → 13.884 | 452,869 → 371,277 (−18.02%) | 17.87% |
| 5 | 4 / 0 / 2 | 1.073× | 1.036–1.086× | 7.65% | 2.458 → 2.276 | 2.524 → 2.395 | 14,745 → 12,159 (−17.54%) | 17.08% |
| All | 56 / 0 / 46 | 1.085× | 1.065–1.104× | 1.88% | 2.464 → 2.144 | 2.600 → 2.251 | 581,670 → 490,658 (−15.65%) | 15.56% |

[Case changes](phase03b/changes.csv) and [variability](phase03b/report.txt) show 51 faster, 14 within ±2% and 37 slower using a descriptive noise band. Across the three pairs 50 were faster every time and 32 never faster. JVM p50 ranges separated in favor of the candidate for 48 cases and the baseline for 19. Median per-case p95 reduction was 2.49%. Total allocated bytes fell from 4,237,432,216 to 3,578,290,160. Summed case p50 fell by 309.4 ms, of which Italian depth 4 contributed 101.0 ms.

The five worst p50 regressions occurred in every pair. Poisoned-rook depth 4 rose 8.87% (13.781 → 15.003 ms, 198 extra nodes), back-rank depth 2 rose 8.80%, rook-pawn depth 2 rose 7.84%, locked-wings depth 2 rose 7.78% and central-tension depth 4 rose 7.61%. All five searched more nodes. The worst p95 was English depth 2 (+24.43%, 1.035 → 1.288 ms) despite 14 fewer nodes. Timing varies with JIT and background load. No statistical significance is assumed.

### Secondary comparison and decision

The original [three-position benchmark](phase03b/secondary.csv) used the same paired order, separate JVMs per depth, 3/5 warmups and 15 samples at depths 2/3. Each p95 is the slowest of 15. All strategies agreed on moves and scores. Production medians across runs follow.

| Position | Depth 2 p50 / p95 ms | Depth 3 p50 / p95 ms |
|---|---:|---:|
| Start | 0.498 / 0.909 → 0.730 / 1.170 | 1.917 / 2.108 → 1.925 / 2.114 |
| Tactical | 0.509 / 0.776 → 0.656 / 1.143 | 2.731 / 3.001 → 2.740 / 2.985 |
| Endgame | 0.043 / 0.063 → 0.042 / 0.058 | 0.125 / 0.142 → 0.118 / 0.146 |

Given the short depth-2 regressions, the separate [warmed repeat](phase03b/warm.csv) reused [WarmSearch](phase02d/WarmSearch.java) with six additional alternating JVM pairs, 100 warmup passes and 150 timed passes of the six production calls. The sum was slower in every pair. Median p50 rose 2.53% (5.212 → 5.344 ms) and p95 rose from 5.798 to 5.879 ms. Start depth 2 rose from 0.246 to 0.265 ms and tactical from 0.407 to 0.420 ms. These shallow positions offer little pruning benefit to offset the ordering work.

**Keep the heuristic for the expanded workload.** Every primary JVM pair gained in geometric mean latency, including at depth 4 where 26 of 32 cases improved and both median per-case latency and p95 fell. That measured benefit and the allocation savings justify two hints per internal ply despite the shallow regressions. Workloads concentrated on the original six shallow searches could be slower. No strength or Elo inference. Reverting this isolated commit restores the corrected baseline. Stop after Phase 03B.

## Phase 03C · Final Java and API validation · 2026-12-15

**Ready for PR #1 review.** Keep production commit `6c4a14a` unchanged. Local main `a82a26e` supplies the original engine. Corrected pre-heuristic baseline `511ba02` isolates killer ordering. See the [PR summary](phase03c/PR.md), [reproduction guide](phase03c/README.md) and [environment](phase03c/environment.txt).

### Production policy

Spring game creation defaults to depth 2 and rejects values outside 1–3. Local HTTP checks confirmed both limits. The [three-way comparison](phase03c/policy.csv) used nine independent JVMs and 12 fixtures at depths 1–3. At default depth 2 with four workers, off / on / 4+ delivered 2,175 / 2,789 / 2,145 searches per second. Search p95 was 8.83 / 6.10 / 8.90 ms. The same ordering held for serial throughput and depth-3 throughput. A new depth gate would discard these gains. No policy change or limit increase. Depth 1 has no node savings and a variable throughput penalty. The earlier shallow six-call regression remains relevant for other mixes.

### Cumulative results

[Complete runs](phase03c/cumulative.csv) used all 102 frozen cases across 32 roots with three independent JVMs per build. Each case has 21 measured searches after warmup. The [case file](phase03c/cases.csv) preserves JVM p50 variability and pooled p95. The original/final pair order alternated. The corrected original was a temporary build changing only checked quiescence. All comparisons below are measured separately.

| Comparison | Geometric speedup | Median case p50 reduction | Median case p95 ms | Allocated bytes reduction | Node reduction | Slower p50 cases |
|---|---:|---:|---:|---:|---:|---:|
| Original → corrected original | 1.004× | −0.02% | 14.277 → 13.466 | 1.37% | 1.17% | 52 |
| Corrected original → 511ba02 | 4.886× | 79.61% | 13.466 → 2.725 | 88.67% | 0% | 0 |
| 511ba02 → 6c4a14a | 1.107× | 3.54% | 2.725 → 2.363 | 15.56% | 15.65% | 30 |
| Corrected original → final | 5.406× | 81.29% | 13.466 → 2.363 | 90.44% | 15.65% | 0 |
| Original → final | 5.428× | 81.41% | 14.277 → 2.363 | 90.57% | 16.64% | 0 |

[Regression details](phase03c/deltas.txt) include the intentional −354 → −425 cp correction at countercheck depth 3. Every final score and move matched the corrected original. Across the branch, all cases improved latency and allocation. Search work grew in 21 cases, up to 13.70% at promotion depth 2. Original/final pair speedups ranged from 5.407× to 5.487×. The shorter sampling protocol and separate off runs limit comparisons with Phase 03B.

### HTTP and regression gate

[Local HTTP](phase03c/http.csv) used one server launch per version, 640 new games at each of 1/4/8/16 clients and five measured calls per game. No errors or timeouts across 25,600 requests. Mixed throughput rose from 889 to 2,579 requests/s at one client and from 4,448 to 11,782 at 16. [Default-depth AI reply p95](phase03c/tails.csv) fell from 2.698 to 0.858 ms serially and 12.774 to 3.407 ms at 16. [Longer games](phase03c/stages.csv) reached middlegames and endgames via legal play. The PR summary details CPU, heap, GC, p99, all levels and limitations. These are loopback results.

- [243 Maven tests](phase03c/maven.log), [eight perft checks](phase03c/perft.csv), [12 witnesses](phase03c/witnesses.csv), [draw checks](phase03c/draws.txt), concurrency, session isolation and root immutability passed. [Unpruned reference](phase03c/reference.csv) agreed in 68 completed cases with eight timeouts.
- [Synthetic TT tests](phase03c/tt.log) passed. The [corpus](phase03c/probe.csv) still had zero adequate-depth score hits. [Isolated stress](phase03c/stress.csv) reached q16 / absolute ply 18 on the countercheck chain. All completed checks resolved legally. Two additional expensive unpruned runs exceeded eight seconds. Worst-case time and stack consumption remain unbounded by an explicit production resource budget.
- [78 web tests](phase03c/web-test.log), [build](phase03c/web-build.log) and [36 E2E checks](phase03c/web-e2e.log) passed. No browser optimization or public deployment. Branch review found no unrelated files, credential pattern matches or artifacts over 1 MB. Stop pending approval.

### Résumé metrics

- Optimized a Java chess engine for 5.43× geometric mean speedup and 90.6% fewer allocated bytes across 102 benchmark cases in three independent JVM pairs.
- Increased local Spring Boot throughput from 4,448 to 11,782 requests/s at 16 clients while reducing mixed-request p99 from 39.7 to 8.2 ms.

## Experiments

| ID | Scope | Files | Before | After | Correctness | Decision |
|---|---|---|---|---|---|---|
| 001 | Baseline and diagnosis | This ledger and phase01/ | Tables and CSVs above | N/A | Passed | Archived |
| 002A | Direct board copy | Board.java, tests, ledger and phase02a/ | Phase 01 table | Paired table above | 217 passed, exact parity | Keep, stop for approval |
| 002B | Reuse generated moves | Game, ChessAI, SearchNodeTest, ledger and phase02b/ | Fresh 403f854 runs | Paired table above | 220 passed, exact parity | Keep, stop for approval |
| 002C | Scratch candidate board | Board, Game, LegalMoveGenerator, tests, ledger and phase02c/ | Fresh af6c15b runs | Paired table above | 225 passed, exact parity | Keep, stop for approval |
| 002D | Direct attack matching | AttackDetector, tests, ledger and phase02d/ | Fresh 4c92d0c runs | Paired table above | 229 passed, exact parity | Keep, stop for approval |
| 003A | Frozen benchmark and correctness audit | phase03a/ and ledger | 44e67c5 | No candidate | Pre-existing checked-leaf issue | Stop before heuristic |
| 003Q | Resolve checked quiescence | ChessAI, QuiescenceTest, ledger and phase03q/ | 97689d6 | Corrected baseline | 235 tests, eight perft checks, 12 witnesses | Keep, stop for approval |
| 003B | Two quiet killers per internal ply | ChessAI, KillerMoveTest, ledger and phase03b/ | 511ba02 | 1.085× geometric mean on 102 cases | 239 tests, eight perft checks, score and move parity | Keep with shallow regressions, stop for approval |
| 003C | Production policy and final validation | TT tests, ledger and phase03c/ | a82a26e and 511ba02 | 6c4a14a unchanged | Java, API and web gates passed | Ready for review |

## Regression gate

- [x] Java `mvn --batch-mode clean verify`
- [x] Perft reference positions through depth 3
- [x] Benchmark parity and root immutability
- [x] Repetition, 50/75-move and 3/5-fold rules
- [x] Promotion, castling, en passant and undo
- [x] Web tests, build and E2E in Phase 03C.
- [x] Browser cache, cancellation, resume and worker timing profiled in Phase 04A; replay completed in Phase 04B.
- [ ] Reliable worker memory, CPU/energy and device-level UI profiling remain unmeasured.
- [x] Final local regression passed: 357/357 tests.
- [ ] Production deployment readiness review remains pending.
- [x] Same-machine before/after runs for Phases 02A, 02B, 02C and 02D.

## No invented claims

Only report measurable improvements with machine, workload and commit context. A projected gain is not a result. If unsuccessful, report the result and revert or flag the experiment.

## Phase 04A / 04B / 05 · Browser investigation and closeout · 2026-12-15

[Final report](phase05/FINAL_REPORT.md) records baseline data, fixed-workload replay, decision, evidence fingerprints and remaining gates. Java PR #30 merged at `8b7e4e5`, preserving ten original commits. Browser production source unchanged.

- 27 normal browser baseline passes completed. Cold medians: 915.1 / 5,183.0 / 7,729.6 ms for 24 / 80 / 150 plies. Some warm passes continue capped depth-16 verification. Deep search dominates cold latency; cache overhead is not a primary optimization target. Resume output variation remains a limitation.
- Worker replay: 18 executions, 2,148 searches completed, all 27 workers terminated. Single-worker exact baseline reproduction 1,074/1,074; two-worker median speedups 1.480× / 1.162× / 1.934×, but 294 differing results and 36 changed best moves across repeated workloads. Reject for drop-in production use; no accuracy loss or gain established.
- Retain current browser implementation. No further production performance PR justified. Final regression runner: `bash docs/performance/phase05/validate.sh`. Public deployment and resource-risk review remain pending.

## Phase 05 — Final local validation

- Java: 243/243 tests passed.
- Frontend: 78/78 unit tests passed.
- Playwright: 36/36 E2E tests passed.
- Search benchmark and production frontend build passed.
- Evidence: phase05/validation/20261215T113708Z/
- Docker and production deployment not run locally.
