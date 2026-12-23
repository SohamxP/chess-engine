# PlySense Engineering Backlog

Persistent source of truth for milestones, audit findings, decisions, measurements, negative results, limitations, and remaining work.

## Environment & Provenance (Baseline M1)

- **Branch:** `perf/engine-infrastructure` (branched from `origin/main` at `c8ee578e84781f420a476db899dba3f82698c918`)
- **Hardware:** Apple M4 MacBook Air, 10 cores, 16 GB unified memory, passive cooling
- **OS:** macOS 27.2.1 (26B131) arm64 (`Darwin 27.2.0`)
- **JDK:** Temurin OpenJDK 25.0.1+8-LTS (64-bit Server VM, mixed mode, sharing), Maven 3.9.12
- **External tools:** Native `stockfish`, `cutechess-cli`, `fastchess` are **not installed** in this environment. Only browser WASM `stockfish-19-lite-single.{js,wasm}` exists under `web/public/engine/`.
- **Existing untracked files (untouched, not staged):** `docs/performance/03_SEARCH.md`, `docs/performance/04_BROWSER.md`, `web/package-lock.json`
- **Local agent config (excluded via `.git/info/exclude`):** `AGENTS.md`

## System Boundary: Custom Java Engine vs. External Stockfish

| Component | Location | Role |
|---|---|---|
| Custom Java engine | `src/main/java/com/chessengine/{board,rules,game,ai}` | Authoritative rules, legal moves, negamax/alpha-beta search, evaluation, TT, draw adjudication |
| Spring Boot REST API | `src/main/java/com/chessengine/api` | In-memory game sessions, human/AI moves, undo, draw claims/offers, resignation, `/healthz` |
| External Stockfish WASM | `web/public/engine/stockfish-19-lite-single.{js,wasm}` | Browser-only GPLv3 worker for Game Review & Decision Lab; never runs on Java server |

## Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| M1 | Repository audit and reproducible baseline | **Complete** |
| M2 | Board representation and low-level optimization | **Complete** |
| M3 | Search algorithm optimization | **Complete** |
| M4 | JVM profiling and memory engineering | **Complete** |
| M5 | Parallel search and concurrency | **Complete** |
| M6 | UCI compatibility and playing-strength evaluation | **Complete** |
| M7 | Position evaluation | **Complete** |
| M8 | Production search infrastructure | **Complete** |
| M9 | Engineering evidence and release audit | **Complete** |
| M10 | Independent correctness, benchmark integrity & release audit | **Complete** |

## M10 Independent Audit — Bugs Caught, Fixes & Final Verification

### Real Bugs & Reporting Errors Caught and Fixed
1. **Apples-to-oranges comparison corrected:** M1's `13.923 ms` was the **median** of 32 depth-4 positions (whose **sum** was `1,591.8 ms`), whereas M3's `18.49 ms` was the **sum** of all 32 positions. Fixed in fresh 3-fork alternating `c8ee578` vs `FINAL` runs below.
2. **JMM publication ordering in `TranspositionTable`:** Upgraded plain `long[]` reads/writes to `VarHandle` (`setOpaque` key, `setRelease` data / `getAcquire` data, `getOpaque` key) + `volatile int age` for ARM64 weak-memory-model safety. Verified **0 torn entries** across 8 threads × 100K ops on forced 16-key collision buckets.
3. **Null-move repetition parity bug in `BitboardPosition.makeNullMove()`:** Added `irreversiblePly = historyTop + 1` (restored on `unmakeNullMove`) so repetition checks never falsely cross a null move.
4. **Timeout/cancel bug in `SearchAdmissionService`:** Previously, passing non-null `externalCancel` caused timeouts to signal an unused `stop` flag. Added `secondaryStopFlag` in `SearchLimits` so timeout, interrupt, and external cancellation all stop the worker cleanly without mutating the caller's flag.
5. **Per-request `tt.clear()` overhead reduced 4×:** Lowered default API `tt-mib` from `4` to `1` (`4 MiB` total pool for 4 workers, `2 MiB` for 2), dropping `avgExecMs` from `0.757 ms` → **`0.346 ms`** (`heapUsed 39 → 32 MiB`) while preserving strict cross-game isolation.

### Fresh 3-Fork Alternating `c8ee578` vs `FINAL` Comparison (32-pos corpus, depth 4, `-Xmx2g`)
| Metric (median across 3 forks) | `c8ee578` (origin/main) | `final` (`BASELINE`) | `final` (`TAPERED`) | Change (`TAPERED`) |
|---|---:|---:|---:|---:|
| Median case p50 | `14.884 ms` | `0.422 ms` | **`0.387 ms`** | **`38.5×` faster** |
| p95 case | `246.709 ms` | `2.854 ms` | **`1.870 ms`** | **`131.9×` faster** |
| **TOTAL sum (32 pos)** | `1,546.888 ms` | `29.140 ms` | **`25.494 ms`** | **`60.7×` faster** |
| Total nodes | `371,277` | `119,063` | **`117,511`** | **`-68.3%`** |
| Total allocated bytes | `2.72 GB` (`7,334 B/n`) | **`8,520 B` (`0.07 B/n`)** | **`8,520 B` (`0.07 B/n`)** | **`-99.9997%`** |
| NPS | `240,015` | `4,085,872` | **`4,609,404`** | **`19.2×` higher** |
| GC pauses / time | `85 / 30 ms` | **`0 / 0 ms`** | **`0 / 0 ms`** | Eliminated |

### Deeper Perft, Holdout Tournament & Open-Loop Pure Search
- **Deeper canonical perft (`M10AuditCorrectnessTest`):** `start` d5 = `4,865,609`, `kiwipete` d4 = `4,085,603`, `rook-pawn` d5 = `674,624`, `pos4` d4 = `422,333`, `pos5` d4 = `2,103,487`, `pos6` d4 = `3,894,594` — all exact.
- **12 unseen holdout openings × 2 colors at `100 ms/move` (paired-cluster SE, asymmetric logistic 95% CI):** `FULL+TAPERED` vs `CONSERVATIVE+BASELINE`: **W/D/L `22/1/1` (`93.8%`)**, paired SE `0.0449`, rel. Elo **`+470.4` (`[+300.8, +919.5]`)**, `0` illegal, `0` crashes.
- **True open-loop 100% pure `/ai` d3 benchmark (`open_loop_api.json`, `max-concurrent=2`, `max-queue=4`, `tt-mib=1`, `-Xmx512m`):** At `100 / 150 / 400 / 80` RPS across opening + early-midgame games, `1,695/1,695` completed (`0` 503s, `0` errors), p99 `1.26 / 1.81 / 1.35 / 3.24 ms`, `avgQueueMs = 0.008`, `avgExecMs = 0.346`, `heapUsed = 32 MiB`, `100%` met `50 ms` SLO.
- **Production wiring trace verified:** `ChessGameController.ai` → `ChessGameService.aiMove` → `SearchAdmissionService` (`ThreadPoolExecutor` + pre-allocated `TT` pool + `BitboardSearch` + `SearchConfig.FULL` + `TaperedEvaluator.INSTANCE` + `threads=1` + deadline/node/cancel limits).
- **Validation:** `mvn clean verify`: **`268/268` passed**.
### Final Narrow Audit (2026-12-22)
- **JMM TranspositionTable fix:** Proved two-word lockless XOR can leave permanently mismatched `(key_W2 ^ d_W2, d_W1)` under competing writers on the same slot (enabling false colliding hits). Replaced with **1,024-stripe `StampedLock`** (`writeLock` on `store`, wait-free `tryOptimisticRead` + `validate` + `VarHandle.getOpaque`/`setOpaque` on `probe`, full 64-bit key stored directly, 56-bit monotonic stamp prevents ABA, `0 B` alloc). Single-thread d4 `0.449 → 0.388 ms` (`4.45M → 5.18M NPS`); 8t Lazy SMP `28.33M → 26.53M` (`-6.4%`).
- **Independent `python-chess 1.11.2` oracle (temp venv, removed):** **`1,310/1,310`** seeded randomized positions matched (`0` mismatches; EP, pinned EP, promotions, castling, checkmate).
- **Open-loop 100% pure `/ai` d3 middlegame saturation (`open_loop_saturation.json`, `max-concurrent=1`, `max-queue=2`, `1 MiB` TT, `-Xmx512m`):**
  - `502.9 RPS`: `0%` 503, p99 `2.12 ms`; `996.4 RPS`: `0%` 503, p99 `1.92 ms`.
  - `1,776.3 RPS` (saturation): **`1,229.2` SLO goodput RPS**, **`30.8%` shed (`503`)**, `0` errors, p99 `4.29 ms`.
  - `3,310.2 RPS` (overload): **`1,180.6` SLO goodput RPS**, **`64.3%` shed (`503`)**, `0` errors, p99 `7.18 ms`.
  - `201.7 RPS` (recovery): `100/100`, `0%` 503, p99 `2.06 ms`, `queueDepth=0`.
- **Unresolved external limitations:** Native `stockfish`, `cutechess-cli`, `fastchess`, and `JMH` are not installed locally; Render Free capacity remains unmeasured.

## M1 Repository Audit

### Current Architecture Summary
- **Board (`Board.java`):** `char[8][8]` squares, boolean castling flags, `enPassantRow/Col`, `halfmoveClock`, `fullmoveNumber`. Direct row-clone `copy()` and single-scan `candidateTest()` restoring 1–2 ranks. No bitboards, no Zobrist hashing, no recursive make/unmake.
- **Move (`Move.java`):** Immutable object (`int fromRow, fromCol, toRow, toCol; char promotion`). Heap-allocated on every pseudo-legal candidate.
- **Move generation (`rules/`):** 6 piece generators + `MoveGenerator` dispatcher + `LegalMoveGenerator` + `AttackDetector`. Each `new Game()` instantiates a fresh `MoveGenerator` (and all 6 piece generators), `LegalMoveGenerator`, and `AttackDetector` — pure stateless object churn inside `Game.snapshot()`.
- **Game & history (`Game.java`):** Owns `Board`, `HashMap<String, Integer> positionCounts`, `claimedDraw`. `SearchNode` wraps a full `Game.snapshot()` copy at every ply. `repetitionKey()` calls `board.toFen().split(" ")` + allocates `new int[]{-1, 1}` on every move. `getSearchKey()` calls `board.toFen()` + sorts `positionCounts` via Java Streams.
- **Search (`ChessAI.java`):** Fixed-depth iterative deepening negamax with alpha-beta pruning, checked-position quiescence (max optional qply 8, unbounded countercheck evasions), 2 quiet killer moves per internal ply, and per-search `HashMap<String, Transposition>`. No PVS, aspiration windows, LMR, NMP, history heuristic, SEE, node/time budgets, cancellation, or UCI.
- **Evaluation (`PositionEvaluator.java`):** Stateless material + simple center/advancement bonus (`evaluate` allocates 0 B after warmup). No tapered MG/EG, king safety, mobility, passed pawns, or incremental eval.
- **Concurrency & API (`ChessGameService.java`):** `ConcurrentHashMap<UUID, Session>` with per-session `synchronized` monitor. Search executes synchronously on Tomcat servlet worker threads with no bounded search executor, admission control, cancellation, or time/memory budgets. No `application.properties` duplicate check yet (`server.port=8080` is duplicated before `server.port=${PORT:8080}`).

### Reproducibility of Prior Claims (Phase 03C / `docs/performance/05_RESULTS.md`)
- **Search determinism & node counts:** **Reproduced 102/102** corpus cases with **0 node mismatches** against archived `docs/performance/phase03c/cases.csv` (`final`).
- **Search latency:** M1 single-JVM run (2 warmups / 7 runs) had geomean p50 ratio `1.119×` vs archived 3-JVM Phase 03C `final` (21 samples), reflecting warmup/sampling protocol and uncontrolled laptop thermal/background variance.
- **Standard `EngineBenchmark`:** `start` d3 = `1.894 ms` / `655` nodes (03C/03B range ~`1.9 ms`); `tactical` d3 = `2.783 ms` / `952` nodes; `endgame` d3 = `0.126 ms` / `86` nodes.
- **Local HTTP throughput:** 16-client loopback `11,303 req/s` (`p50 1.003 ms`, `p99 6.446 ms`, 0 errors / 3,200 requests) at `-Xmx512m`, consistent with Phase 03C `final` (`11,782 req/s`, `p99 8.236 ms`). Note: loopback only, NOT deployed Render capacity.
- **Previously rejected optimization (preserved):** Phase 04B browser 2-worker Stockfish WASM replay achieved 1.16–1.93× speedup but altered 294/1,074 evaluations and 36 best moves; rejected for drop-in production use.

## M1 Baseline Measurements

All raw files live in [`docs/benchmarks/baseline-m1/`](benchmarks/baseline-m1/).

### 1. Perft Correctness & NPS (`perft.csv`)
- **21/21 canonical checks passed** (`start` d1–4, `kiwipete` d1–4, `rook-pawn` d1–4, `pos4` d1–3, `pos5` d1–3, `pos6` d1–3), root immutability verified.
- `start` d4 (197,281): `public_perft` `106.45 ms` (`1.85M NPS`), `search_node` `94.86 ms` (`2.08M NPS`).
- `kiwipete` d4 (4,085,603): `search_node` `445.13 ms` (`9.18M NPS`, leaf-bulk counting at d=1).
- `rook-pawn` d4 (43,238): `public_perft` `27.21 ms` (`1.59M NPS`), `search_node` `15.01 ms` (`2.88M NPS`).

### 2. Fixed-Depth Search Corpus (`search_corpus.csv`, `summary.json`)
Frozen 32-position corpus (`docs/performance/phase03a/corpus.tsv`, SHA-256 verified), 102 cases, 2 warmups + 7 measured runs, `-Xmx4g`. Fixed-node search is **not yet implemented**.

| Depth | Cases | Median p50 (ms) | Median p95 (ms) | Median bytes | Total nodes | Q-node share | TT hits | EBF (`n_d/n_{d-1}`) | EBF (`n^(1/d)`) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 2 | 32 | 0.608 | 0.738 | 883,656 | 18,765 | 96.1% | 0 | — | 12.98 |
| 3 | 32 | 2.882 | 3.054 | 5,498,512 | 88,457 | 95.8% | 734 | 4.73 | 9.82 |
| 4 | 32 | 13.923 | 14.418 | 26,478,772 | 371,277 | 92.0% | 3,434 | 4.48 | 7.99 |
| 5 | 6 | 2.300 | 2.329 | 6,054,688 | 12,159 | 73.9% | 828 | 3.06 | 4.12 |

### 3. Transposition Table Diagnostics (`tt_diagnostics.csv`)
- Across 102 cases: `37,093` lookups, `4,996` hits (`13.47%` hit rate), **`0` adequate-depth hits**, `0` exact returns, `0` bound tightenings/cutoffs.
- `37,093` stores, `4,996` overwrites, peak `2,371` entries in a single search.
- Weighted mean key length: **`332.5` chars** (max `710` chars) — full FEN + sorted repetition map serialized to `String`.

### 4. Microbenchmarks (`microbench.csv`, 10,000 iters)
- `generateAllLegalMoves`: `3,722 ns` / `3,294 B` (`start`), `3,675 ns` / `4,488 B` (`kiwipete`), `512 ns` / `952 B` (`pawns`).
- `getSearchKey`: `1,092 ns` / `1,072 B` (`start`), `2,035 ns` / `2,872 B` (`italian`) — ~15–30× slower than `boardCopy`.
- `boardCopy`: `22–110 ns` / `304–344 B`.
- `evaluate`: `31–88 ns` / `0 B` (warmed; `start` first-call JIT outlier noted).

### 5. JFR Profile (`jfr_summary.txt`, 571 exec samples, 2,040 alloc samples, 10.72 GB weighted)
- **GC:** 69 pause events, `32.68 ms` total pause, `1.28 ms` max pause.
- **Top allocation sites (weighted bytes):**
  1. `Board.toFen` (`20.0%`) + `Game.repetitionKey` (`14.6%`) = **34.6%** — string serialization on every node!
  2. `Board.<init>` (`15.9%`) + `Game.<init>` (`6.8%`) + stateless generator re-creation (`MoveGenerator`, `KnightMoveGenerator`, etc. ≈ `4.6%+`) = **~27%+**.
  3. Piece move generators + `LegalMoveGenerator` + `Move` (`13.1%` class share) + `ArrayList` (`6.8%`).
  4. `HashMap$Node` + `HashMap$Node[]` (`6.3%` class share) from copying `positionCounts`.
- **Top CPU leaf frames:**
  1. `AttackDetector.attackedAlong` (`16.5%`) + `isSquareAttacked` (`8.1%`) = **24.6%**
  2. `LegalMoveGenerator.appendLegalMoves` (`13.1%`)
  3. `AbstractStringBuilder.append` (`9.8%`) + `String.split` (`2.8%`) = **12.6%**
  4. `ChessAI.priority` (`9.1%`) + `TimSort.binarySort` (`3.3%`) + `Move.equals` (`3.3%`) = **15.7%**
  5. `HashMap.putAll` (`2.3%`) + `HashIterator.nextNode` (`1.4%`) = **3.7%**

### 6. Loopback API Baseline (`api_bench.json`, `-Xmx512m`, 160 games/level = 800 req/level)
Health endpoint (`/healthz`) verified separately and excluded from throughput.
**Endpoint mix caveat:** Each game issues 5 requests (`POST /api/games`, `POST /moves`, `POST /ai`, `POST /undo`, `DELETE`). Only **20% (1/5)** execute AI search (ply-2 opening positions; 25% d1, 50% d2, 25% d3); the other **80%** are lightweight session/move/undo/delete calls. Therefore `11,303 req/s` is mixed lifecycle throughput — implied **AI-search throughput is ~2,260 searches/s** (`160 / 0.0708 s`) on shallow openings only, NOT middlegame search capacity or deployed Render Free (512 MiB) capacity.

| Clients | Mixed Req/s | AI Searches/s | Mixed p50 / p95 / p99 (ms) | AI d2 p50 / p95 / p99 (ms) | AI d3 p50 / p95 / p99 (ms) | Errors |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 2,253.8 | 450.7 | 0.218 / 1.592 / 3.812 | 0.733 / 1.102 / 1.356 | 3.188 / 4.321 / 4.907 | 0 |
| 4 | 8,579.6 | 1,715.9 | 0.250 / 1.686 / 2.864 | 0.670 / 1.446 / 1.686 | 2.618 / 3.450 / 3.653 | 0 |
| 8 | 10,271.0 | 2,054.2 | 0.481 / 2.216 / 5.201 | 1.204 / 1.736 / 2.125 | 3.859 / 6.704 / 6.804 | 0 |
| 16 | 11,303.5 | 2,260.7 | 1.003 / 3.555 / 6.446 | 1.690 / 3.447 / 5.293 | 4.542 / 7.797 / 10.329 | 0 |

## M2 Results — Incremental Zobrist, Generator Reuse & 64-Bit Bitboard Engine

### M2a — Existing `char[8][8]` optimizations (100% API compatible)
- Added deterministic 64-bit `Zobrist` keys (SplitMix64, seed `0x506C7953656E7365L`).
- Added incremental `zobristHash` and cached `whiteKingRow/Col`, `blackKingRow/Col` in `Board` (O(1) `isKingInCheck`).
- Replaced `HashMap<String, Integer>` repetition tracking in `Game` with primitive `long[] repetitionHashes` + `irreversibleIndex`; kept `getSearchKey()` lazily for API/test compatibility.
- Shared stateless `MoveGenerator`, `LegalMoveGenerator`, `AttackDetector` and piece generators as `static final`.
- Removed `new int[]{-1, 1}` allocation and `Character.toLowerCase` from `AttackDetector`.
- **Measured (102-case corpus, vs M1):** **`1.358×` geomean speedup**, **`33.7%` lower allocation** (`3.58 GB → 2.37 GB`), **`0` node mismatches**. `Board.toFen` & `Game.repetitionKey` completely eliminated from JFR. Remaining M2a JFR proved `Move`/`Object[]`/`ArrayList` = 73.5% of alloc and `AttackDetector` = 31.5% leaf CPU.

### M2b — 64-bit Bitboard Engine (`com.chessengine.engine`)
- `BitMove`: compact 32-bit `int` move encoding (0 B heap allocation).
- `BitAttacks`: precomputed knight/king/pawn masks + classical ray tables (~5 KB, L1-resident).
- `BitboardPosition`: `long[12]` bitboards + `int[64]` mailbox, incremental Zobrist (identical to `Zobrist`), fixed-size undo/repetition stacks, zero-alloc `generatePseudoLegal`/`generateLegal` into caller `int[]` buffers, reversible `makeMove`/`unmakeMove`, `makeNullMove`/`unmakeNullMove`.
- **Correctness (`BitboardDifferentialTest`):** Passed all 6 canonical perft counts (including `start` d5 = `4,865,609`, `kiwipete` d4 = `4,085,603`) + >2,000 randomized positions differential vs `Game` (FEN, incremental vs full Zobrist, normalized repetition hash, `isInCheck`, legal move sets, unmake round-trips, pinned EP, underpromotions, captures-only).
- **Measured (`docs/benchmarks/milestone-m2/bitboard_bench.csv`, solo M4, Temurin 25.0.1):**
  - `start` d4: `94.86 ms / 59.4 MB` (M1) → **`10.20 ms / 5,136 B` (`19.3M NPS`, `9.3×` faster)**
  - `start` d5 (4,865,609): **`191.37 ms / 6,160 B` (`25.4M NPS`)**
  - `kiwipete` d4 (4,085,603): `445.13 ms / 721 MB` (M1) → **`124.82 ms / 5,136 B` (`32.7M NPS`, `3.6×` faster, `>140,000×` less alloc)**
  - `rook-pawn` d4: `15.01 ms / 13.9 MB` (M1) → **`1.41 ms / 5,136 B` (`30.7M NPS`, `10.7×` faster)**
  - `pos6` d3: **`2.13 ms / 4,112 B` (`42.3M NPS`)**
  - `generateLegal`: `start` **`521.8 ns / 0.0 B`** (`7.1×` vs M1), `kiwipete` **`954.7 ns / 0.0 B`** (`3.8×` vs M1), `rook-pawn` **`298.7 ns / 0.0 B`** (`3.4×` vs M1).
- **Validation:** `mvn test`: **247/247 passed**.
- **Limitation:** `ChessAI` has not yet switched to `BitboardPosition` (happens in M3 so M2 isolates representation gains cleanly and keeps `TranspositionTest` reflection compatibility). `m2a_profile.jfr` omitted from Git staging.

## M3 Results — Bitboard Search, Lockless TT & Ablation Study
- Implemented thread-local zero-allocation search stack under `com.chessengine.engine`: `SearchConfig`, `SearchLimits` (fixed-depth, fixed-node, deadline, `AtomicBoolean` cancel), `TranspositionTable` (16 B/entry flat primitive arrays, lockless XOR key verification, mate-score normalization, depth/bound/age replacement, telemetry), `BitboardEvaluator` (`BASELINE` matches legacy `PositionEvaluator` identically), `StaticExchangeEvaluator` (with x-ray discovery), `BitboardSearch` (PV extraction, PVS, aspiration windows, killers, history, LMR, NMP with zugzwang guard, check extension, checked-evasion-safe Q-search with lazy SEE pruning, bounded `MAX_ABS_PLY=64`).
- **Fixed bug caught by tests:** Off-by-one `while (--d > 0)` in `StaticExchangeEvaluator` failed to propagate `d=1` recaptures; fixed to `while (d > 0) { ...; d--; }`.
- **Ablation (32-position corpus, depth 4 totals, `docs/benchmarks/milestone-m3/ablation.csv`):**
  - `plain_ab`: `101.74 ms`, `546,403` nodes, `93.4%` Q, EBF `5.79`
  - `conservative_tt_k` (Zobrist TT + killers): `42.33 ms`, `305,026` nodes, `91.3%` Q, EBF `4.34`, `6,304` TT hits
  - `plus_pvs`: `33.75 ms`, `251,592` nodes, **`4,099` TT cutoffs** (vs `0` in M1!), `32/32` exact score+move match
  - `plus_hist`: `27.17 ms`, `225,918` nodes, EBF `3.88`
  - `plus_see` (**negative result, rejected**): eager SEE in `scoreMoves()` cut nodes by only `4.1%` (`225,918 → 216,576`) while **slowing time by `+68.8%` (`27.17 → 45.87 ms`)** due to computing SEE on unsearched captures.
  - `plus_nmp`: `30.42 ms`, `163,732` nodes, EBF `2.86`
  - `full_lazy_qsee` (**selected `SearchConfig.FULL`**, MVV-LVA ordering + lazy SEE in Q-search only): **`18.49 ms`**, **`119,026` nodes**, **`80.1%` Q**, EBF **`2.62`**, **`3,528` TT cutoffs** (`16.7%` faster than `eager_see_qsee` `22.21 ms`!).
- **Fixed-time 30 ms tactical check:** `CONSERVATIVE` avg depth `5.63` vs `FULL` avg depth **`10.75`** (`8/8` forced mates/best tactics found; `b1b7` is also mate-in-2 alongside `b1b8`).
- **Validation:** `mvn test`: **252/252 passed** (`BitboardSearchTest` verifies legacy parity, mate normalization, SEE, fixed-node & cancellation limits).
- **Limitation:** Search node reductions do not guarantee higher Elo until verified in M6 tournament matches. Legacy `ChessAI` retained for `TranspositionTest` reflection compatibility.

## M4 Results — JFR Allocation Profiling, Zero-Alloc SEE & TT Sizing
- **Methodology:** JFR (`settings=profile`) on 7.27M-node sustained search (8 passes × 6 positions × 150K nodes), bounded TT memory sweep (`1–64 MiB`, 909K nodes), and 3 independent JVM forks × 5 warmups × 10 trials at depth 6 (`-Xmx2g`, Temurin 25.0.1, Apple M4). Note: JMH not downloaded offline; multi-fork runner provides explicit min/p50/max/mean/sd distributions.
- **Top JFR hotspot eliminated:** `int[] gain = new int[32]` inside `StaticExchangeEvaluator.see()` caused **92.6% (`432.7 MB`) of all search allocations**. Added zero-allocation `see(pos, move, int[] gain)` reusing a thread-local buffer in `BitboardSearch`.
- **Before → After (7.27M nodes):**
  - Search allocation: `428.95 MB` (`58.97 B/node`) → **`1.11 MB` (`0.15 B/node`, `99.74%` reduction; root FEN parsing only)**.
  - GC pauses: `4 pauses / 5.12 ms` → **`0 pauses / 0.00 ms`**.
  - Sustained throughput: `5.28M NPS` (`1,378 ms`) → **`6.34M NPS` (`1,147 ms`, `+20.2%` NPS)**.
  - JFR search-loop allocations: **0 `com.chessengine` samples** after fix (only `TranspositionTable.<init>` at startup).
- **TT memory-budget sweep (`tt_sizes_after.csv`, 909K nodes):** `1 MiB` (`84.9%` fill, `73K` collisions, `218.5 ms`) → `2–4 MiB` (`61–38%` fill, `33.2–33.6%` hit rate, **`133.8–134.0 ms`, `6.79M NPS`**) → `8–64 MiB` (`33.9–34.1%` hit rate, flat `137.6–142.4 ms`).
- **3-fork depth-6 trials (`fork_1..3.csv`, 466K nodes):** median p50 `73.43 ms` (`71.98–74.26 ms`), `6.35M NPS`, **`0` GC pauses**.
- **Validation:** `mvn test`: **252/252 passed**. Binary `*.jfr` recordings excluded from Git staging; summaries saved in `jfr_before.txt` and `jfr_after.txt`.

## M5 Results — Bounded Lazy SMP Parallel Search
- Preserved prior rejected parallel result: Phase 04B browser 2-worker Stockfish WASM replay altered 294/1,074 results and remains rejected.
- Implemented `ParallelSearch` (`AutoCloseable`, capped `1..8` threads, thread-local `BitboardSearch` + `BitboardPosition.copy()`, shared lockless XOR-verified `TranspositionTable`, cooperative `AtomicBoolean` cancellation watcher, single `tt.newSearch()` aging advance).
- **Scaling (`docs/benchmarks/milestone-m5/parallel_scaling.csv`, depth 8, 4 positions, median of 3 runs, Apple M4 4P+6E):**
  - 1 thread: `320.0 ms` (`1.000×` TTD), `6.16M NPS` (`1.000` eff), cancel `0.08 ms`
  - 2 threads: `307.4 ms` (`1.041×` TTD), `12.09M NPS` (`0.982` eff), cancel `1.36 ms`
  - 4 threads: `304.8 ms` (`1.050×` TTD), `21.76M NPS` (`0.883` eff), cancel `0.72 ms`
  - 8 threads: `278.0 ms` (`1.151×` TTD), `30.34M NPS` (`0.616` eff), cancel `1.66 ms`
- **Decision (evidence-driven):** Keep default `threads=1` in the REST service (concurrent HTTP requests already saturate cores, and 1.04–1.15× TTD does not justify multi-thread waste at shallow depths). Keep `ParallelSearch` opt-in for UCI `Threads` (M6). Root-level diversity is limited at d8 because identical workers traverse overlapping subtrees.
- **Validation:** `mvn test`: **255/255 passed** (`ParallelSearchTest` covers root integrity, legal moves, prompt cancellation, bounds validation).

## M6 Results — UCI Engine & Paired-Opening Ablation Tournaments
- Implemented `com.chessengine.uci.UciEngine` supporting `uci`, `isready`, `setoption` (`Hash`, `Threads`, `UseLMR`, `UseNMP`, `UseCheckExtension`, `UseQSeePruning`), `ucinewgame`, `position startpos/fen ... moves ...`, `go depth/nodes/movetime/wtime/btime/infinite`, `stop`, and `quit`. Async search thread enables immediate cooperative cancellation.
- Built `scripts/bench/TournamentHarness.java`: 20 paired classical openings with reversed colors (40 games/match), raw PGN + JSON output, explicit adjudication, illegal/crash/forfeit tracking, relative Elo + asymmetric logistic 95% CI.
- **Note:** Native `stockfish`, `cutechess-cli`, `fastchess` are not installed locally, so matches run self-play between PlySense configurations. Relative Elo is NOT a FIDE or Chess.com rating.
- **Ablation match results (`docs/benchmarks/milestone-m6/matches.json`, 160 games, `0` illegal moves, `0` crashes):**
  - `FULL` vs `CONSERVATIVE` (15 ms/move): **W/D/L `34/4/2` (`90.0%`)**, rel. Elo **`+381.7`** (`A_STRONGER_SIG`, asymmetric logistic 95% CI lower bound `> 0`; half-width `305.7`).
  - `FULL` vs `NO_LMR_NMP` (15 ms/move): **W/D/L `21/10/9` (`65.0%`)**, rel. Elo **`+107.5`** (`A_STRONGER_SIG`; half-width `118.5` due to asymmetric logistic transform — 40-game sample yields wide intervals).
  - `FULL` vs `CONSERVATIVE` (20K nodes/move): **W/D/L `23/12/5` (`72.5%`)**, rel. Elo **`+168.4`** (`A_STRONGER_SIG`, proving search-tree quality improved beyond raw speed).
  - `FULL` vs `PLAIN_AB` (10 ms/move): **W/D/L `33/5/2` (`88.8%`)**, rel. Elo **`+358.8`** (`A_STRONGER_SIG`).
- **Validation:** `UciEngineTest` passed (`2/2`); raw PGNs saved under `docs/benchmarks/milestone-m6/`.

## M7 Results — Tapered Evaluation & Match Validation
- Implemented zero-allocation `TaperedEvaluator` (`MG/EG` phase interpolation max 24, PeSTO-style PSTs, bitboard passed/isolated/doubled pawns, bishop pair, rook open/semi-open files, MG king pawn shield, knight/bishop/rook mobility, opposite-colored bishop endgame scaling). Wired as default `EvalMode=tapered` in `UciEngine` (`baseline` retained for comparison).
- **Eval microbenchmark (`kiwipete`, 100K iters):** `BASELINE` `98.9 ns` (`0.0 B/op`) vs `TAPERED` `156.0 ns` (`0.0 B/op`).
- **Head-to-head paired-opening matches (`docs/benchmarks/milestone-m7/matches.json`, 80 games, `0` illegal, `0` crashes):**
  - `TAPERED` vs `BASELINE` (15 ms/move): **W/D/L `35/4/1` (`92.5%`)**, rel. Elo **`+436.4`** (`A_STRONGER_SIG`, asymmetric logistic 95% CI lower bound `> 0`; half-width `453.7`).
  - `TAPERED` vs `BASELINE` (20K nodes/move): **W/D/L `30/4/6` (`80.0%`)**, rel. Elo **`+240.8`** (`A_STRONGER_SIG`, half-width `153.0`).
- **Why no NNUE / ML tuning:** No appropriately licensed, labeled quiet-position corpus or training pipeline exists in this repo; deterministic handcrafted evaluation avoids unvalidated portfolio keywords and delivered a verified `80–92.5%` match score.
- **Validation:** `mvn test`: **260/260 passed** (`TaperedEvaluatorTest` checks symmetry, passed pawns, bishop pair, open-file rooks, opposite-colored bishop scaling).

## M8 Results — Production Search Infrastructure & Saturation Benchmarks
- Added `SearchAdmissionService` (`ThreadPoolExecutor` bounded pool, `ArrayBlockingQueue` admission control, pre-allocated per-worker `TranspositionTable` pool, per-request timeout + node budgets, cooperative `AtomicBoolean` cancellation, `@PreDestroy` graceful shutdown, lock-free `LongAdder` metrics, structured warning logs).
- Added `SearchCapacityException` → HTTP `503` with `Retry-After: 1` in `ApiExceptionHandler`.
- Updated `ChessGameService` to execute AI moves on the bitboard engine (`BitboardSearch` + `TaperedEvaluator`) **outside** the session monitor with state-version re-verification and bounded `maxSessions`. Backward-compatible no-arg constructor preserved.
- Kept `GET /healthz` unchanged; added `GET /readyz` (503 when shutting down) and `GET /api/metrics`. Fixed duplicate `server.port` in `application.properties`; enabled graceful shutdown and bounded Tomcat threads (`64`).
- **Explicit workload-specific local SLOs (loopback Apple M4, `-Xmx512m`; NOT Render Free capacity):**
  - Default depth-2/3 AI latency (serial): p99 `< 10 ms`.
  - Overload behavior (64 concurrent d3 bursts): `0%` unexpected 5xx/timeouts, bounded tail latency via HTTP `503` shedding, full recovery to `0%` 503 within 1 s post-burst.
- **Mixed 5-endpoint comparison (`api_bench_m8.json`, 16 clients, 3,200 reqs):**
  - M1 → M8: `11,303 → 16,941 req/s` (**`+49.9%`**, implied AI searches/s `2,261 → 3,388`), mixed p99 `6.45 → 2.90 ms` (**`-55.1%`**), d3 AI p50 `4.54 → 1.29 ms` (**`3.5×` faster**), d3 AI p99 `10.33 → 3.28 ms` (**`3.1×` lower**), `0` errors.
  - Serial d3 AI p50: `3.19 → 0.48 ms` (**`6.7×` faster**).
- **Pure d3 AI saturation/overload/recovery (`saturation_bench.json`, `max-concurrent=2`, `max-queue=4`, `4 MiB` TT pool, peak heap used `39 MiB`):**
  - Baseline (1w): `791.6 AI/s`, p50 `1.10 ms`, p99 `2.66 ms`, `0` 503s.
  - Concurrent (4w): `2,769.6 AI/s`, p50 `1.31 ms`, p99 `2.37 ms`, `0` 503s.
  - Overload (64w): `23` completed (`200`), **`41` cleanly rejected (`503`)**, `2,194.2 AI/s` goodput, bounded p99 `10.30 ms`, `0` timeouts/errors.
  - Recovery (1w): `40/40` (`200`), `0` 503s, p50 `0.69 ms`, `queueDepth=0`, `activeSessions=0`.
- **Validation:** `mvn test`: **262/262 passed** (`SearchAdmissionServiceTest` tests overload rejection, cancellation, shutdown readiness, and metrics).

## M9 Results — Engineering Case Study, Lab Dataset & Release Audit
- Published [`docs/ENGINEERING_CASE_STUDY.md`](ENGINEERING_CASE_STUDY.md), [`docs/REPRODUCIBILITY.md`](REPRODUCIBILITY.md), and frontend-consumable [`docs/benchmarks/lab_datasets.json`](benchmarks/lab_datasets.json) (generated by `scripts/bench/build_lab_datasets.py` strictly from committed M1–M8 raw artifacts).

---

## Frappe UI Migration & Engineering Showcase (`feat/frappe-ui-showcase`, branched from `e48588c`)

### Migration Milestone Status

| Milestone | Scope | Status |
|---|---|---|
| F1 | React audit, untracked file resolution & Vue 3 + Frappe UI foundation | **Complete** |
| F2 | Product identity, landing page & canonical evidence strip | **Complete** |
| F3 | Interactive gameplay experience (Java engine authoritative) | **Complete** |
| F4 | Stockfish analysis, game review, library & Decision Lab practice | **Complete** |
| F5 | Search algorithms & 64-bit bitboard engineering lab | **Complete** |
| F6 | JVM allocation, JFR & transposition table concurrency lab | **Complete** |
| F7 | Playing strength tournaments & parallel search scaling lab | **Complete** |
| F8 | Serving infrastructure, architecture explorer & admission-control sim | **Complete** |
| F9 | Full release audit, parity/perf comparison, screenshots, docs & CI | **Complete** |
| F10 | Final production-readiness audit (CSS opt, parity/a11y, clean ci, React vs Vue bench, Docker/SPA fallback) | **Complete** |

### F1 — React Baseline Audit & Foundation

**Existing React Frontend (`web/`, preserved as rollback option):**
- **Stack:** React 19.2.0, Vite 7.2.2, TypeScript 5.9.3, `chess.js` 1.4.0, `stockfish` 19.0.1, Vitest 4.0.7, Playwright 1.56.1.
- **Navigation model:** Query-parameter pseudo-routes (`?review=<id>`, `?games=1`, `?lab=1`, `?insights=1`).
- **Pure domain modules (framework-agnostic, migrated verbatim to `web-vue/src/lib/`):** `chess.ts`, `captures.ts`, `archive.ts`, `pgnImport.ts`, `gameLibrary.ts`, `analysisCache.ts`, `analysis.ts`, `review.ts`, `practice.ts`, `mistakePatterns.ts` (11 test files, 78 tests).
- **UI views (6,627 total lines across `web/src/`):** `App.tsx` (1,149 lines — board, drag/click, play controls, promotion, history), `GameReviewPage.tsx` (279), `DecisionLabPage.tsx` (437), `SavedGamesPage.tsx` (169), `PgnImportPanel.tsx` (189), `MistakePatternsPage.tsx` (153), `PlayerStrip.tsx` (48), `styles.css` (653).
- **Backend API contract:** `/api/games`, `/api/games/{id}`, `/moves`, `/ai`, `/undo`, `/claims`, `/resign`, `/offers/draw`, `DELETE`, plus `/healthz`, `/readyz`, `/api/metrics`. Authoritative Java rules and HTTP 503 admission shedding (`Retry-After: 1`).
- **Browser Stockfish asset:** `web/scripts/copy-stockfish.mjs` stages `stockfish-19-lite-single.{js,wasm}` (28 KB + 1.8 MB) into gitignored `public/engine/`.
- **Persistence:** IndexedDB game library (up to 2,000 games), versioned analysis cache (up to 2,400 positions), `localStorage` Decision Lab cards + additive JSON backup/restore (50 MB cap).
- **Deployment:** Single-origin multi-stage `Dockerfile` (`node:22-alpine` → `maven:3.9-eclipse-temurin-25` → `eclipse-temurin:25-jre-noble`, `-XX:MaxRAMPercentage=60.0`), `render.yaml` Free plan, `.github/workflows/tests.yml`.
- **Baseline React production bundle (`web/dist/assets/`):**
  - `index-DKEv07Sv.js`: `334,041 B` raw / **`104,355 B` gzip**
  - `index-DtGglWlk.css`: `33,556 B` raw / **`7,858 B` gzip**
  - Total initial transfer (excl. lazy Stockfish WASM): **`112,213 B` gzip** (single JS chunk, no route splitting).

**Untracked File Resolution:**
- `*.jfr` recordings (`m1_profile.jfr`, `m2a_profile.jfr`, `m4_before.jfr`, `m4_after.jfr`): excluded locally via `.git/info/exclude`.
- `docs/performance/03_SEARCH.md` & `04_BROWSER.md`: verified accurate roadmap documents referenced by `00_ROADMAP.md`; preserved untouched per user-file rule.
- `web/package-lock.json`: verified `dependencies` and `devDependencies` match `web/package.json` exactly (key order only differed); preserved untouched per user-file rule.

**Parallel Vue 3 + Frappe UI Foundation (`web-vue/`):**
- Installed real `vue@3.5`, `vue-router@4.5`, `frappe-ui@1.3.0`, `tailwindcss@3.4`, `lucide-vue-next`, `chess.js@1.4.0`, `stockfish@19.0.1`, `vite@6.2`, `vitest@3`, `vue-tsc@2.2`, `@playwright/test@1.56` with reproducible `web-vue/package-lock.json`.
- Built `FrappeUIProvider` root, `AppShell.vue` (responsive desktop/mobile nav, theme toggle, offline banner), `ErrorBoundary.vue`, `StatusCard.vue`, `useTheme.ts` (light/dark persistence synced to `data-theme`), enhanced `api.ts` (`ApiError`, HTTP 503 `retryAfterSeconds`, timeout, `AbortSignal`, `/readyz` & `/api/metrics`), lazy-loaded `vue-router` routes (`/`, `/play`, `/review/:id?`, `/games`, `/practice`, `/patterns`, `/lab/*`), and canonical `labData.ts` importing `docs/benchmarks/lab_datasets.json` directly.
- **Verification:** `npm test` (`80/80` passed in 649 ms, incl. 2 new canonical dataset integrity tests), `vue-tsc --noEmit` (0 errors), `vite build` (2.80 s; initial JS ~`98.8 kB` gzip, CSS `40.45 kB` gzip incl. Frappe UI + Tailwind preset, `Inter.var` woff2 bundled).
- **Known limitation (F1):** Circular chunk warning `vue-router -> frappe-ui -> vue-router` from manualChunks; CSS bundle carries full Frappe UI preset scan (`345.8 kB` raw / `36.3 kB` gzip) — to review during F9 perf tuning. Upstream `frappe-ui@1.3.0` ships raw `.ts`/`.vue` with internal unused locals, so `noUnusedLocals`/`noUnusedParameters` are disabled in `tsconfig.json`.

### F2 — Product Identity & Landing Page
- Built distinctive, restrained chess product landing page (`LandingPage.vue`) with warm parchment & forest sage tokens, `MiniBoardPreview.vue` (Italian Game Giuoco Pianissimo), and `ProvenanceTag.vue` (Recorded / Simulation / Live / Unmeasured badges).
- Added compact Engineering Evidence Strip derived strictly from `docs/benchmarks/lab_datasets.json` via `computeHeadlineEvidence()`: `38.5×` median depth-4 speedup (`14.88 → 0.39 ms`, total sum `60.7×`), `99.75%` M4 JFR allocation reduction (`58.97 → 0.15 B/n`), `1,310` `python-chess 1.11.2` differential checks (`0` mismatches), and `22–1–1` holdout tournament at `100 ms/move` (paired self-play, not FIDE Elo). Each links directly to its `/lab/*` deep link.
- Clearly documented the Java engine vs browser Stockfish 19 Lite boundary.
- Removed the circular manualChunk warning in `vite.config.ts`.
- **Verification:** `npm test` (`80/80` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`2.61 s`, zero warnings; `index.js` **`85.00 kB` gzip**, lazy `LandingPage.js` **`8.72 kB` gzip**).

### F3 — Gameplay Experience (Java Engine Authoritative)
- Built reusable `ChessBoard.vue` supporting click-to-move, pointer drag-and-drop with ghost piece, legal destination dots/capture rings, selected/last-move/check highlights, promotion `Dialog` (Frappe UI), flip orientation, piece flight animation (`prefers-reduced-motion` safe), read-only & bitboard highlight modes, and square-level ARIA labels.
- Built `PlayerStrip.vue` displaying side, captured pieces (`captures.ts`), material delta, turn badge, and thinking spinner.
- Built `useGameSession.ts` preserving authoritative Java API rules, session persistence across refresh (`sessionStorage` + IndexedDB snapshot auto-save), monotonic request-sequence & `AbortController` stale-response guards, explicit HTTP `503` admission rejection banner with `Retry-After`, request cancellation, undo, resign, draw offer, threefold/50-move draw claims, and PGN export.
- Built `PlayPage.vue` with explicit **PlySense Java Engine** badge, live `aiStats` telemetry (depth, score, nodes, TT hits, cutoffs, Q-nodes), move history navigation (`←`/`→`/`Home`/`End`), FEN copy, and Frappe UI `Dialog`s for New Game & Resign.
- **Verification:** `npm test` (`80/80` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`2.75 s`, zero warnings; `index.js` `86.88 kB` gzip, lazy `PlayPage.js` `40.46 kB` gzip, lazy `chess-js` `12.82 kB` gzip). Live browser verification against running Spring Boot API deferred to F9 E2E suite.

### F4 — Analysis, Library & Personalized Practice
- Built `EvalBar.vue` (responsive vertical/horizontal Stockfish evaluation bar with smooth `atan` scaling and mate display).
- Migrated `ReviewPage.vue` with explicit **Stockfish 19 Lite · Browser WASM** badge, progressive d10 → d16 analysis with Stop/Resume/Continue, clickable evaluation SVG graph, blunder/mistake/inaccuracy summary, move-by-move grading + suggested continuation, keyboard navigation (`←`/`→`/`Home`/`End`), PGN download, `AbortController` cleanup, and Decision Lab deck generation.
- Migrated `SavedGamesPage.vue` with IndexedDB library (up to 2,000 games), batch PGN preview/import, additive JSON backup/restore (50 MB cap), and Frappe UI delete confirmation `Dialog`.
- Migrated `PracticePage.vue` (Decision Lab) with spaced-repetition scheduling, legal checkmate verification for mate-in-one cards, local Stockfish depth-10 move check, notes/plan input, and 30-day progress stats.
- Migrated `PatternsPage.vue` scanning only cached IndexedDB evaluations (never launches Stockfish automatically), grouping recurring vs single-game evidence with direct links to Review.
- **Verification:** `npm test` (`80/80` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`3.01 s`, zero warnings; `ReviewPage` `7.36 kB` gzip, `SavedGamesPage` `3.98 kB` gzip, `PracticePage` `4.06 kB` gzip, `PatternsPage` `2.59 kB` gzip, `analysis` `1.85 kB` gzip). Browser WASM worker verification scheduled in F9.

### F5 — Search Algorithms & Bitboard Engineering Lab
- Built `LabHubPage.vue` (`/lab`) summarizing all five engineering modules with provenance tags, headline metrics from `lab_datasets.json`, and preserved negative results.
- Built `searchSim.ts` (+ unit tests) with deterministic bounded educational trees covering all nine algorithms (Minimax/Negamax, Alpha-Beta, PVS, Move Ordering sensitivity, Iterative Deepening, Aspiration Windows, LMR, NMP, Quiescence Search).
- Built `bitboard.ts` (+ unit tests) mirroring Java's exact `BitboardPosition` (`sq = (row << 3) | col`, `0 = a8`, `63 = h1`), `BitMove` 32-bit packing, attack masks with blockers, bitwise operations, and `SplitMix64` `Zobrist` keys (`SEED = 0x506C7953656E7365`).
- Built `SearchBitboardLabPage.vue` with deep links `/lab/search` & `/lab/bitboards`, strictly separating toy educational trees from recorded M3 ablation (highlighting rejected eager `plus_see`), M10 3-fork comparison, M1/M3 median-vs-sum correction, perft table, and `python-chess 1.11.2` differential results (`1,310/1,310`, `0` mismatches).
- **Verification:** `npm test` (`86/86` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`2.86 s`, zero warnings; lazy `SearchBitboardLabPage` `20.22 kB` gzip).

### F6 — JVM Memory Engineering & Transposition Table Lab
- Built `JvmTtLabPage.vue` (`/lab/jvm`) exposing M4 JFR allocation/GC findings (`58.97 → 0.15 B/n`, `99.75%` drop, `4 → 0` GC pauses, `5.28M → 6.34M` NPS; `92.6%` hotspot from `int[32]` inside `StaticExchangeEvaluator.see()`), M10 3-fork d4 comparison (`7,334 → 0.07 B/n`), rejected eager SEE (`+68.8%` slowdown), and 16-byte `TranspositionTable` bit layout matching exact Java source.
- Built deterministic interactive concurrency interleaving visualizer contrasting the rejected two-word lockless XOR permanent corruption (`(key_W2 ^ d_W2, d_W1)` false colliding hit) with the final 1,024-stripe `StampedLock` + wait-free optimistic reads (explicitly labeled **not fully lock-free**).
- Included recorded XOR vs `StampedLock` throughput trade-off table (`tt_xor_before_scaling.csv` vs `tt_stamped_after_scaling.csv`; `-6.4%` at 8t d8 accepted for zero corruption) and M4 TT memory-budget sweep (`1–64 MiB`).
- **Verification:** `npm test` (`86/86` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`2.88 s`, zero warnings; lazy `JvmTtLabPage` `6.74 kB` gzip).

### F7 — Playing Strength & Parallel Search Lab
- Built `StrengthParallelLabPage.vue` (`/lab/strength`) displaying M10 unseen holdout tournament (`22–1–1`, `93.8%`, `100 ms/move`, paired SE `0.0449`, rel. Elo `+470.4 [+300.8, +919.5]`), M7 tapered eval matches (fixed-time vs fixed-node), M6 search ablation matches, explicit non-FIDE & small-sample disclaimers, and W/D/L stacked bars.
- Built interactive recorded tournament game replay loading real games from `docs/benchmarks/milestone-m7/tapered_vs_baseline_15ms.pgn` onto `ChessBoard.vue` with playback & move-jump controls.
- Built Lazy SMP thread-scaling view (`parallel_scaling_m5`: 1/2/4/8 threads, d8) contrasting aggregate NPS (`6.16M → 30.34M`, `4.9×`) vs TTD speedup (`1.00× → 1.15×`), efficiency, cancel latency, and why the REST API retains single-threaded search by default.
- **Verification:** `npm test` (`86/86` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`2.90 s`, zero warnings; lazy `StrengthParallelLabPage` `15.73 kB` gzip incl. embedded PGNs).

### F8 — Serving Infrastructure & Architecture Lab
- Built `ArchitectureLabPage.vue` (`/lab/architecture`) with a 10-component interactive system explorer (Vue 3 + Frappe UI, Stockfish WASM, Spring Boot API, Session Isolation, Search Admission Control, Bounded Queue, Bitboard Search, Striped `StampedLock` TT, Tapered Eval, Metrics/Readiness) linking straight to source files.
- Displayed recorded open-loop 100% pure `/ai` d3 middlegame saturation (`open_loop_middlegame_saturation_m10`: `502.9 → 3,310.2 RPS`, `1,229.2` SLO goodput, `30.8% / 64.3%` HTTP 503 shedding, clean recovery to `0%` 503) strictly separated from pure opening/midgame and mixed 5-endpoint lifecycle (`20%` AI / `80%` CRUD) benchmarks, with explicit unmeasured Render Free warning.
- Built client-side deterministic admission-control simulator (Frappe UI `Slider` controls for `maxConcurrent` and `queueCapacity`) showing queueing, HTTP 503 shedding, and recovery without generating any backend traffic.
- Added concise Engineering Case Study summary (M10 bugs caught + copyable local reproduction steps).
- **Verification:** `npm test` (`86/86` passed), `vue-tsc --noEmit` (`0` errors), `vite build` (`3.15 s`, zero warnings; lazy `ArchitectureLabPage` `12.35 kB` gzip).

### F9 — Release Audit & Verification
- **Real bugs caught & fixed during F9 verification:**
  1. **Vue 3 reactive `Proxy` → IndexedDB cloning error** (`Failed to execute 'put' on 'IDBObjectStore': [object Object] could not be cloned`) in `SavedGamesPage.vue` PGN import and `useGameSession.ts` auto-save — fixed by serializing plain snapshots before passing to `gameLibrary.ts`.
  2. **Dark-mode transition mid-fade on evidence cards** (`LandingPage.vue`) — switched `transition-colors` to `transition-[border-color]` so theme toggle renders instantaneously with crisp contrast.
  3. **Move history highlight cross-fade** (`PlayPage.vue`), **literal backticks** on `/ai` headings, and **source-link horizontal overflow** (`ArchitectureLabPage.vue`).
- **Bundle & Route-Splitting Comparison (React `web/` vs Vue 3 + Frappe UI `web-vue/`):**
  | Metric | React 19 (`web/`) | Vue 3 + Frappe UI (`web-vue/`) | Delta |
  |---|---:|---:|---:|
  | Initial JS (`/` gzip) | `104.35 kB` (single chunk) | **`93.84 kB`** (`88.60` core + `5.24` Landing) | **`-10.1%` smaller** |
  | Initial CSS (`/` gzip) | `7.86 kB` | `41.14 kB` (Frappe UI + Tailwind preset) | **`+33.28 kB` (regression noted)** |
  | Total initial transfer (excl. fonts/WASM) | `112.21 kB` | `134.98 kB` | `+22.77 kB` |
  | Lazy-loaded chunks | 1 monolithic JS bundle | **55 split chunks** (`Play` `7.92`, `Review` `7.46`, `SavedGames` `4.08`, `Practice` `4.15`, `Patterns` `2.59`, `Search/Bitboard` `12.39`, `JVM/TT` `6.82`, `Strength` `15.81`, `Arch` `12.40` kB gzip; `chess.js` `12.82` kB gzip) | Heavy labs & engine never loaded on `/` |
  | Stockfish 19 Lite WASM | Lazy (`1.8 MB`) | Lazy (`1.8 MB`) | Parity preserved |
- **Test & Audit Gates:**
  - `web-vue` Vitest: **`86/86` passed** (14 test files: domain parity, `bitboard.ts`, `searchSim.ts`, canonical `labData.ts` integrity).
  - `web-vue` `vue-tsc --noEmit` + `vite build`: **`0` errors, `0` warnings**.
  - `web-vue` `npm ci --dry-run`: **passed** (reproducible lockfile).
  - `web-vue` `npm audit --omit=dev`: **`0` high/critical**; 3 moderate build-time advisories in `postcss-selector-parser` via `@tailwindcss/typography` pinned by `frappe-ui@1.3.0` (fix requires breaking downgrade to `frappe-ui@0.1.109` — intentionally not forced).
  - Playwright E2E (`web-vue/e2e/showcase.e2e.ts` vs live Spring Boot `:8080` + Vite `:5174`): **`4/4` passed** (`12.2 s`) covering landing (1440/768/375, light/dark, zero overflow), real Java engine gameplay (`e2→e4`, AI move, live telemetry, history nav, undo), PGN import + IndexedDB + real Stockfish 19 Lite WASM review worker, and all 6 Engineering Lab deep links.
  - Java `mvn --batch-mode clean verify`: **`268/268` passed** (`6.4 s`).
  - Docker build & smoke test (`plysense:f9-check`, existing React rollback Dockerfile): **`HEALTHZ=ok`, `READYZ=ok`, `CREATE_GAME=ok`**.
  - CI updated (`.github/workflows/tests.yml`) to validate `web-vue/` while preserving `web/` rollback checks.
  - Docs updated: `README.md`, `docs/ENGINEERING_CASE_STUDY.md` (updated TT description to striped `StampedLock`), `docs/REPRODUCIBILITY.md`, `docs/ENGINEERING_BACKLOG.md`.
  - Screenshots captured & visually inspected: `docs/screenshots/frappe-ui/` (11 PNGs, ~1.4 MB total).
  - Secret/private-path scan: clean.
- **Deployment switch & rollback instructions (not applied):**
  - To switch production: update `Dockerfile` stage 1 (`COPY web-vue/package*.json` / `COPY web-vue/`), and add a Spring Boot SPA view controller forwarding non-`/api`/non-`/healthz`/non-`/readyz` deep links (`/play`, `/review/**`, `/games`, `/practice`, `/patterns`, `/lab/**`) to `index.html` so direct browser refresh on deep links serves the Vue router cleanly.
  - To roll back: revert `Dockerfile` stage 1 to `web/`.

### F10 — Final Production-Readiness Audit
- **F10.1 (`ba82967`) — Frappe UI CSS bundle optimization:** Removed unused `@tailwindcss/typography` prose plugin/safelist (`428 → 1` `.prose` selector) and scoped Tailwind `content` scanning strictly to imported Frappe UI components while preserving all `1,556` Frappe UI tokens and `51` dark-mode rules. CSS dropped **`374,155 → 144,203 B` raw (`-61.5%`)** / **`41,163 → 25,458 B` gzip (`-38.2%`)**. Total initial `/` transfer: **`119.30 kB` gzip** (vs React `112.21 kB` gzip, `+7.1 kB`).
- **F10.2 (`d9fe866`) — Expanded parity & accessibility suite:** Added `api.test.ts` (`90/90` Vitest total) and `parity-a11y.e2e.ts` (**`11/11` Playwright E2E** total: HTTP `503` recovery, cancellation + keyboard nav, castling/en passant/promotion + reload persistence, JSON backup/restore round-trip, Stockfish WASM cancellation, Decision Lab mate-in-one, and light/dark accessibility audit across all 12 routes + reduced motion). Fixed missing `aria-label` on icon-only buttons across all four Lab pages.
- **F10.3 (`4695aa0`) — Clean isolated `npm ci` & React vs Vue benchmark (`docs/benchmarks/milestone-f10/frontend_comparison.json`, 5 trials + 1 warmup, Apple M4 loopback):**
  - Clean isolated `/tmp/plysense-f10-clean/web-vue`: `npm ci` (320 pkgs, 3 s), `vue-tsc --noEmit` (0 errors), `vitest run` (`90/90`), `vite build` (`2.60 s`).
  - Initial render (`/`): React `561.3 ms` vs Vue **`567.7 ms`** (`+6.4 ms`).
  - Initial HTTP requests (`/`): React `4` vs Vue **`13`** (code-split chunks + self-hosted `Inter.var` woff2; honest regression on HTTP/1.1).
  - Board move → Java engine reply (`e2→e4`): React `1,633.4 ms` (includes intentional `700 ms + 420 ms` UX delays) vs Vue **`93.9 ms`** (immediate API response + non-blocking CSS animation).
  - Play API requests: React `2` (session created on `/`) vs Vue `3` (`POST /api/games` deferred to `/play`).
  - Vue Stockfish 19 Lite WASM init + 7-ply Scholar's Mate analysis: **`215.8 ms`** (`[212.7, 217.3]`).
- **F10.4 (`fba27f4`) — Production Dockerfile & scoped SPA fallback:** Updated `Dockerfile` to default `ARG FRONTEND_DIR=web-vue` (`npm ci` + `docs/benchmarks` copy) with documented rollback (`--build-arg FRONTEND_DIR=web`). Added `SpaFallbackController` forwarding ONLY the 12 explicit Vue routes (+ `SpaFallbackControllerTest`, **`270/270` Maven tests passed**). Live Docker container (`plysense:f10-vue`) verified: `healthz=200`, `readyz=200`, `metrics=200`, all 13 deep-link refreshes `200 HTML`, Stockfish `.js` (`28,230 B`) & `.wasm` (`1,845,971 B`) `200`, missing `/api/nonexistent`, `/assets/missing.js`, `/engine/missing.wasm`, `/review/file.js`, and `/unknown-page` all returned **`404`**, live container Java gameplay & Stockfish WASM + IndexedDB reload passed with `0` page errors.
- **F10.5 — CI, link audit & final docs:** All `15/15` static source links in `web-vue/src/pages/` verified on disk; `docs/benchmarks/lab_datasets.json` verified untouched; `.github/workflows/tests.yml` upgraded to smoke-test deep-link refresh, WASM asset paths, and negative `404` routes on the production container.
- **Remaining advisories & limitations:** `3` moderate build-time advisories in `postcss-selector-parser` via `@tailwindcss/typography` pinned by `frappe-ui@1.3.0` (no runtime exposure; fix requires breaking downgrade to `frappe-ui@0.1.109` — not forced); React Stockfish review timing was not directly exercised by the shared PGN selector in `compare_frontends.mjs` (`null`); Render Free capacity remains unmeasured.
- Updated `README.md` with links and bounded local-only summary.
- **Full audit:** Java `mvn clean verify` (`262/262` passed), web Vitest (`78/78` passed), TypeScript + Vite production build passed, zero frontend source edits, zero oversized committed binaries (`*.jfr` kept local), zero credential matches.

## Prioritized Bottlenecks & Engineering Plan (Evidence-Driven)

1. **P0 — Eliminate string-based repetition/search keys & stateless generator churn (M2):** `Board.toFen` + `Game.repetitionKey` consume 34.6% of allocations and 12.6% of leaf CPU; incremental Zobrist hashing + primitive repetition stack eliminates string formatting, `String.split`, and `HashMap.putAll` copies. Static/shared stateless generators cut ~5% allocations trivially.
2. **P0 — Bitboard / compact move encoding / allocation-free make-unmake (M2):** Legal move gen + `Move` objects + `ArrayList` + `AttackDetector` consume ~55% CPU and >40% allocations. Evaluate 64-bit bitboards (or hybrid) with compact `int` move encoding and reversible make/unmake against verified perft + differential tests.
3. **P1 — Make TT actually cut off & modernize search (M3):** 0/4,996 TT hits achieved adequate depth today because keys include full history & move clocks. With Zobrist keys (plus proper repetition-sensitive guards and mate-score normalization), add configurable search policies for ablation: PVS, aspiration windows, killer/history, SEE, LMR, NMP, improved Q-search, fixed-node & deadline budgets.
4. **P1 — Bounded collision-aware TT & JMH profiling (M4):** Primitive flat-array TT with replacement policy, aging, depth/bound packing; JMH harness and JFR validation under fixed memory budgets.
5. **P2 — Parallel search (Lazy SMP) (M5):** Thread-local search state, lockless/safe shared TT, cancellation, 1/2/4/8 thread scaling benchmarks.
6. **P2 — UCI + tournament harness (M6):** Complete UCI protocol; paired-opening matches with reversed colors, Elo + CIs, ablation matches (requires installing Stockfish/fastchess or self-play tournament runner).
7. **P3 — Position evaluation (M7):** Tapered MG/EG, pawn structure, mobility, king safety, PSTs, endgame scaling; tuning on separate train/holdout sets.
8. **P3 — Production search service hardening (M8):** Bounded executor, admission control/backpressure, per-request time/node/memory budgets, cancellation propagation, metrics, saturation/overload/recovery benchmarks with explicit SLOs. Fix duplicate `server.port` property in `application.properties`.
9. **P3 — Engineering case study & release audit (M9):** Architecture diagrams, complete evidence pack, frontend-consumable JSON datasets, full regression/CI/security audit.

## Known Limitations (M1)
- No fixed-node or time-bounded search exists yet.
- Countercheck quiescence has no explicit depth/stack/time cap beyond 5-fold/75-move rules.
- `ChessGameService` runs search on servlet threads with no admission control or cancellation.
- Native `stockfish`, `cutechess-cli`, `fastchess` are absent locally.
- Loopback API numbers reflect mixed 5-endpoint traffic (20% shallow opening AI calls) on local Apple M4, not deployed Render Free tier (512 MiB).
- `README.md` was verified unchanged in M1 (no edit required yet; updated in M9).
- `m1_profile.jfr` (1.2 MB) is kept locally under `docs/benchmarks/baseline-m1/` and excluded from Git staging; `jfr_summary.txt` holds the committed summary.
- Full Java test suite passed (`243/243`) via Temurin 25; Mockito inline mock-maker requires non-sandboxed JVM attach (`ByteBuddy` dynamic agent).

## Autonomous Execution Policy (approved 2026-12-22)
- Local Conventional Commits authorized on `perf/engine-infrastructure` for Milestones 1–9.
- Never push, merge, rebase, force-push, reset destructively, tag, deploy, or modify `main`.
- Explicit file-path staging only; inspect staged diff before each commit; preserve unrelated untracked files (`docs/performance/03_SEARCH.md`, `docs/performance/04_BROWSER.md`, `web/package-lock.json`).

## Frontend restoration (R1–R11)

- **R1–R2 (`92577f7`, `c220c4a`):** React baseline recorded at `e48588c`; bundled all 12 Cburnett SVG pieces (`web-vue/public/pieces/`, GPLv2+ `COPYING` & `NOTICE.md`) and restored uniform square geometry (`aspect-square grid-cols-8 grid-rows-8`) across `ChessBoard.vue`, `MiniBoardPreview.vue`, `PlayerStrip.vue`, and `style.css`.
- **R3–R8 (completed & committed below):**
  - `/` renders `PlayPage.vue` directly matching React; removed dominant landing hero/evidence cards; moved Inside the Engine (`/lab`) to footer.
  - Restored Frappe UI `Dialog` (`title`, `#default`, `#actions`) and `TabButtons` (`:options`) APIs; added `aria-label`s to all `Select` controls.
  - Gameplay (`PlayPage.vue`): collapsed Position details & Engine search details; moved New game into Status card; sized board column (`max-w-[540px]`) so board, both player strips, and playback bar fit above the fold at 1440×900.
  - Analysis (`ReviewPage.vue`): SVG CTM graph click mapping, alternative-move preview with single `Return to game` control and status banner, instant active-move highlighting (removed `transition-colors`), `EvalBar.vue` orientation fix.
  - Library (`SavedGamesPage.vue`): collapsed `Import PGN` disclosure, analyzed-final-position marker, delete confirmation with player context, pagination verified (26 games → 24 + Show more).
  - Practice & Patterns (`PracticePage.vue`, `PatternsPage.vue`): renamed `Decision Lab` → `Practice` and `Personal Mistake Patterns` → `Mistake Patterns`, collapsed optional plan & analysis coverage disclosures, fixed `Practice board` aria-label.
  - Inside the Engine (`LabHubPage.vue`, 4 lab pages): reordered player-friendly headings, replaced `Engineering Lab · F5..F8` badges with `Inside the Engine` section labels, scoped mobile wrapping (`engine-pages`), fixed `undefined ms/move` (`m.budget ?? m.movetime_ms`) in `StrengthParallelLabPage.vue`, and fixed dark-mode `--accent-text` contrast on active SVG/bitboard/move nodes.
- **R9–R11 Verification (all passing):**
  - Theme toggle: added instant `theme-switching` class in `useTheme.ts` + `style.css` (zero white-on-white flash); switched `html, body` from `overflow-x: hidden` to `overflow-x: clip` to prevent hidden horizontal scroll.
  - `web-vue` `vue-tsc --noEmit`: `0` errors.
  - `web-vue` Vitest: `90/90` passed (`15` files).
  - `web-vue` Vite build: passed in `2.93 s`, `0` warnings.
  - Java `mvn --batch-mode -q test`: passed (`MAVEN_TESTS=PASS`).
  - Playwright E2E (`showcase.e2e.ts`, `parity-a11y.e2e.ts`, `restoration.e2e.ts` vs live `:8080` + `:5174`, Chrome): **`17/17` passed** (full run before final 3 visual-polish edits; `restoration.e2e.ts` **`6/6` passed** after), covering 64-square geometry at `320/375/768/1024/1440 px` × 4 positions × 2 orientations, all 4 promotion choices, New Game/Resign/Promotion dialog opacity `> 0.95`, 768px `/lab/architecture` theme toggle zero scroll shift, alternative-move preview, 26-game library pagination, Search/Bitboard & XOR/Striped-lock switchers, HTTP 503 recovery, cancellation, Stockfish WASM review, and light/dark a11y audit.
  - Screenshots: `39` PNGs saved & inspected at `~/Desktop/PlySense-Visual-Restoration/`.
  - Limits: Docker daemon not running locally (production `Dockerfile` & `SpaFallbackController` untouched from F10.4); `web/` React rollback preserved untouched; unrelated untracked files (`docs/performance/03_SEARCH.md`, `docs/performance/04_BROWSER.md`, `web/package-lock.json`) preserved.
