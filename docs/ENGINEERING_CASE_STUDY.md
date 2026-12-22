# PlySense Engine & Systems Engineering Case Study

> **Scope & honesty note:** Every measurement in this document was collected locally on branch `perf/engine-infrastructure` (Apple M4 MacBook Air, 10 cores [4P+6E], 16 GB unified memory, passive cooling, macOS 27.2.1 arm64, Temurin OpenJDK 25.0.1+8-LTS). No numbers represent deployed Render Free-tier (512 MiB) capacity, and no Elo figure represents a FIDE or Chess.com rating. External Stockfish 19 Lite WASM runs strictly inside the browser for Game Review and Decision Lab; it never powers the Java server opponent.

## 1. Architecture

```mermaid
flowchart LR
  UI["React 19 UI + Stockfish WASM (Browser Only)"] --> API["Spring Boot REST API"]
  API --> HC["/healthz, /readyz, /api/metrics"]
  API --> SVC["ChessGameService (bounded sessions)"]
  SVC --> ADM["SearchAdmissionService (bounded pool + queue + 503)"]
  ADM --> TTPOOL["Pre-allocated TT Pool (lockless XOR, 16 B/entry)"]
  ADM --> BB["BitboardSearch (PVS, LMR, NMP, Q-SEE, zero-alloc)"]
  BB --> POS["BitboardPosition (64-bit, Zobrist, make/unmake)"]
  BB --> EV["TaperedEvaluator (MG/EG PST, pawns, mobility)"]
  UCI["UciEngine (stdin/stdout)"] --> SMP["ParallelSearch (Lazy SMP, opt-in 1..8t)"]
  SMP --> BB
  SMP --> TTPOOL
  REF["Game / Board (char[8][8] oracle + SAN + REST rules)"] -. differential tests .-> POS
```

### Key Architectural Decisions
- **Preserve the authoritative REST layer:** `Board`/`Game` (`char[8][8]`) continues to drive REST legality checks, SAN notation, undo snapshots, and draw claims — preserving 100% API compatibility while acting as a live **differential test oracle** for the bitboard engine.
- **Bitboard search core (`com.chessengine.engine`):** 64-bit piece bitboards + `int[64]` mailbox, precomputed knight/king/pawn masks and classical ray sliding tables (~5 KB, L1-resident), 32-bit `BitMove` encoding, reversible make/unmake with fixed-size undo/repetition stacks, and caller-provided `int[]` move buffers.
- **Striped `StampedLock` transposition table (not fully lock-free):** Flat power-of-two primitive `long[]` arrays (16 bytes/entry) using 1,024-stripe `StampedLock` (`writeLock` on `store()`, wait-free `tryOptimisticRead()` + `validate(stamp)` + `VarHandle.getOpaque`/`setOpaque` on `probe()`, full 64-bit key stored directly). Earlier two-word lockless XOR was rejected during the M10 JMM audit because competing writers could leave permanently mismatched `(key_W2 ^ d_W2, d_W1)` pairs enabling false colliding hits.

## 2. Measured Progression (M1 → M8)

### Board Representation & Move Generation (M1 → M2)
| Benchmark | M1 Baseline | M2b Bitboard | Change |
|---|---:|---:|---:|
| `start` perft(4) (197,281) | `94.86 ms` / `59.4 MB` (`2.08M NPS`) | **`10.20 ms` / `5,136 B` (`19.3M NPS`)** | **`9.3×` faster** |
| `start` perft(5) (4,865,609) | *(not practical)* | **`191.37 ms` / `6,160 B` (`25.4M NPS`)** | Verified exact |
| `kiwipete` perft(4) (4,085,603) | `445.13 ms` / `721 MB` (`9.18M NPS`) | **`124.82 ms` / `5,136 B` (`32.7M NPS`)** | **`3.6×` faster, `>140,000×` less alloc** |
| `rook-pawn` perft(4) (43,238) | `15.01 ms` / `13.9 MB` (`2.88M NPS`) | **`1.41 ms` / `5,136 B` (`30.7M NPS`)** | **`10.7×` faster** |
| `generateLegal` (`start`) | `3,722 ns` / `3,294 B` | **`521.8 ns` / `0.0 B`** | **`7.1×` faster, 0 alloc** |

Incremental M2a optimizations on `char[8][8]` (incremental Zobrist hashing, primitive `long[]` repetition history, cached king coordinates, shared stateless generators) delivered **`1.358×` geomean speedup** and **`33.7%` lower allocation** before introducing bitboards.

### Search Algorithm Ablation (M3, 32-position frozen corpus, depth 4)
M1's legacy string-keyed TT produced **`0` adequate-depth cutoffs** across `4,996` hits (avg key `332.5` chars). Switching to 64-bit Zobrist keys + PVS unlocked **`4,099` TT cutoffs** at depth 4 with exact `32/32` score & move parity.

| Configuration | Depth-4 Total (ms) | Nodes | Q-Node Share | TT Cutoffs | EBF (`n_4/n_3`) |
|---|---:|---:|---:|---:|---:|
| `plain_ab` | `101.74` | `546,403` | `93.4%` | `0` | `5.79` |
| `conservative_tt_k` | `42.33` | `305,026` | `91.3%` | `5` | `4.34` |
| `plus_pvs` | `33.75` | `251,592` | `89.3%` | `4,099` | `3.89` |
| `plus_hist` | `27.17` | `225,918` | `88.3%` | `4,059` | `3.88` |
| `plus_nmp` (with LMR+SEE) | `30.42` | `163,732` | `88.3%` | `2,805` | `2.86` |
| **`full_lazy_qsee`** (selected) | **`18.49`** | **`119,026`** | **`80.1%`** | **`3,528`** | **`2.62`** |

### JVM Allocation & TT Memory Engineering (M4)
JFR profiling of a 7.27M-node search uncovered a single culprit accounting for **`92.6%` (`432.7 MB`)** of all allocations: `new int[32]` inside `StaticExchangeEvaluator.see()`. Passing a thread-local buffer eliminated **all** search-loop allocations:
- Allocation: `58.97 B/node` (`428.95 MB`) → **`0.15 B/node` (`1.11 MB`, root FEN parsing only; `-99.74%`)**
- GC pauses: `4 pauses / 5.12 ms` → **`0 pauses / 0.00 ms`**
- Throughput: `5.28M NPS` → **`6.34M NPS` (`+20.2%`)**
- Bounded TT sweep (909K nodes, 1–64 MiB): `2–4 MiB` hit peak throughput (`6.79M NPS`, `33.2–33.6%` hit rate).
- 3 JVM forks × 10 trials at depth 6: median p50 `73.43 ms` (`71.98–74.26 ms`), `0` GC pauses.

### Parallel Search — Lazy SMP (M5)
| Threads | Depth-8 Total (ms) | TTD Speedup | Aggregate NPS | NPS Efficiency | Cancel Latency (ms) |
|---:|---:|---:|---:|---:|---:|
| 1 | `320.0` | `1.000×` | `6.16M` | `1.000` | `0.08` |
| 2 | `307.4` | `1.041×` | `12.09M` | `0.982` | `1.36` |
| 4 | `304.8` | `1.050×` | `21.76M` | `0.883` | `0.72` |
| 8 | `278.0` | `1.151×` | `30.34M` | `0.616` | `1.66` |

**Decision:** Keep default `threads=1` in the REST API (concurrent requests already fill cores; shallow TTD gain does not justify CPU waste). Expose opt-in `Threads` (1–8) in `UciEngine`.

### Playing-Strength Tournaments (M6 & M7, 20 paired openings × 2 colors = 40 games/match)
Native `stockfish`, `cutechess-cli`, and `fastchess` are absent locally; matches are controlled self-play via `TournamentHarness.java` (`0` illegal moves, `0` crashes across all 240 games).

| Match | Budget | W / D / L | Score | Rel. Elo | Verdict |
|---|---|---:|---:|---:|---|
| `FULL` vs `CONSERVATIVE` | 15 ms/move | `34 / 4 / 2` | `90.0%` | `+381.7` | `A_STRONGER_SIG` |
| `FULL` vs `NO_LMR_NMP` | 15 ms/move | `21 / 10 / 9` | `65.0%` | `+107.5` | `A_STRONGER_SIG` |
| `FULL` vs `CONSERVATIVE` | 20K nodes | `23 / 12 / 5` | `72.5%` | `+168.4` | `A_STRONGER_SIG` |
| `FULL` vs `PLAIN_AB` | 10 ms/move | `33 / 5 / 2` | `88.8%` | `+358.8` | `A_STRONGER_SIG` |
| **`TAPERED` vs `BASELINE`** | 15 ms/move | **`35 / 4 / 1`** | **`92.5%`** | **`+436.4`** | `A_STRONGER_SIG` |
| **`TAPERED` vs `BASELINE`** | 20K nodes | **`30 / 4 / 6`** | **`80.0%`** | **`+240.8`** | `A_STRONGER_SIG` |

### Production Search Service & Saturation (M8, loopback `-Xmx512m`)
- **Mixed 5-endpoint comparison (16 clients, 20% AI calls):** `11,303 → 16,941 req/s` (`+49.9%`), mixed p99 `6.45 → 2.90 ms` (`-55.1%`), **d3 AI p50 `4.54 → 1.29 ms` (`3.5×` faster)**, d3 AI p99 `10.33 → 3.28 ms` (`3.1×` lower), `0` errors.
- **Pure d3 AI saturation (`max-concurrent=2`, `max-queue=4`, `4 MiB` TT pool, heap used `39 MiB`):**
  - Baseline (1w): `791.6 AI/s`, p50 `1.10 ms`, p99 `2.66 ms`
  - Concurrent (4w): `2,769.6 AI/s`, p50 `1.31 ms`, p99 `2.37 ms`
  - Overload (64w): `23` served (`200`), **`41` shed (`503 Retry-After: 1`)**, bounded p99 `10.30 ms`, `0` timeouts/errors
  - Recovery (1w): `40/40` served (`200`), p50 `0.69 ms`, queue drained to `0`

## 3. Correctness Methodology
- **Canonical perft:** All 6 positions (`start` d1–5, `kiwipete` d1–4, `rook-pawn` d1–4, `pos4`/`pos5`/`pos6` d1–3) verified exact.
- **Differential testing:** >2,000 randomized positions cross-checked `BitboardPosition` vs `Game` on FEN, incremental vs full Zobrist hash, normalized repetition hash, check detection, legal move sets, and full unmake round-trips.
- **Search & API tests:** Mate-score normalization, SEE winning/losing/x-ray cases, fixed-node & cancellation limits, Lazy SMP root integrity, UCI protocol handshake/search, overload 503 backpressure, and session isolation.

## 4. Negative Results & Rejected Approaches
1. **Phase 04B 2-worker browser Stockfish WASM replay (preserved):** 1.16–1.93× speedup, but altered `294/1,074` evaluations and `36` best moves — rejected for drop-in production use.
2. **M3 eager SEE capture ordering:** Reduced nodes by only `4.1%` while slowing depth-4 time by **`+68.8%`** (`27.17 → 45.87 ms`) because SEE ran on unsearched captures. Replaced with fast MVV-LVA ordering + lazy SEE pruning in quiescence only (`18.49 ms`).
3. **M5 multi-threaded default API search:** High NPS efficiency (`0.88–0.98`) did not translate into shallow depth-8 TTD speedup (`1.04–1.15×`). Kept opt-in via UCI `Threads`.
4. **M7 NNUE / ML evaluation:** Deferred — no licensed labeled position corpus or training infrastructure in repository; handcrafted `TaperedEvaluator` delivered `80–92.5%` vs baseline at `156 ns` and `0 B/op`.

## 5. Known Limitations & Local vs. Deployed Distinction
- **Local vs. deployed:** All benchmarks ran on loopback Apple M4; Render Free (512 MiB shared CPU) capacity, cold-start latency, and network jitter are unmeasured.
- **No external Stockfish opponent matches:** Native `stockfish`/`fastchess` are absent locally; playing-strength numbers are internal paired-opening ablations with wide 40-game logistic CIs.
- **In-memory sessions:** Sessions are bounded (`1,000` default) and non-persistent across restarts.
- **JMH:** Offline environment prevented fetching JMH artifacts; M4 used 3 independent JVM forks × 5 warmups × 10 trials + JFR profiles.

## 7. Milestone 10 Final Audit Corrections & Verification
- **Aggregation correction:** An earlier note contrasted M1's **median** depth-4 latency (`13.923 ms`) against M3's **sum** (`18.49 ms`). Fresh 3-fork alternating runs (`c8ee578` vs `FINAL`, identical `-Xmx2g` corpus) establish a **`38.5×` median depth-4 speedup** (`14.884 → 0.387 ms`), **`60.7×` total sum** (`1,546.9 → 25.5 ms`), **`131.9×` p95** (`246.7 → 1.87 ms`), **`2.72 GB → 8.5 KB`** allocation, and **`85 → 0`** GC pauses.
- **JMM Transposition Table fix (two-word XOR rejected):** Formal interleaving review proved two competing writers on the same slot can leave a permanently mismatched `(key_W2 ^ d_W2, d_W1)` pair under lockless XOR — enabling false hits on a colliding key `K' = key_W2 ^ d_W2 ^ d_W1`. Replaced with **1,024-stripe `StampedLock`** (`writeLock` on `store`, wait-free `tryOptimisticRead` + `validate` + `VarHandle.getOpaque`/`setOpaque` on `probe`, full 64-bit key stored directly, 56-bit monotonic stamp prevents ABA, `0 B` allocation). Overhead vs XOR: single-thread d4 `0.449 → 0.388 ms` (`4.45M → 5.18M NPS`); 8t Lazy SMP `-6.4%` aggregate NPS (`28.33M → 26.53M`). Verified `0` torn entries under 8t × 100K forced collisions on ARM64.
- **Other bugs fixed:** `irreversiblePly` reset in `makeNullMove()`; `secondaryStopFlag` in `SearchLimits` so timeout/interrupt always stops workers when `externalCancel` is passed; default API `tt-mib` lowered `4 → 1` (`heapUsed 39 → 32 MiB`).
- **Independent external oracle (`python-chess 1.11.2`, temp venv cleaned up):** **`1,310/1,310`** seeded randomized positions checked (including en passant, pinned EP, promotions, castling, checkmate) — **`0` mismatches**.
- **Deeper canonical perft (all exact):** `start` d5 (`4,865,609`), `kiwipete` d4 (`4,085,603`), `rook-pawn` d5 (`674,624`), `pos4` d4 (`422,333`), `pos5` d4 (`2,103,487`), `pos6` d4 (`3,894,594`).
- **Internal 24-game holdout tournament (12 unseen openings × 2 colors, `100 ms/move`, NOT FIDE/Chess.com Elo):** `FULL+TAPERED` vs `CONSERVATIVE+BASELINE`: **W/D/L `22/1/1` (`93.8%`)**, paired-opening cluster SE `0.0449`, rel. Elo **`+470.4`** (asymmetric logistic 95% CI **`[+300.8, +919.5]`**), `0` illegal, `0` crashes.
- **Mixed-endpoint vs. pure chess-search throughput (loopback Apple M4 `-Xmx512m`; NOT Render Free capacity):**
  - Mixed 5-endpoint lifecycle (only 20% AI calls, 16 clients): `16,941 req/s` (~`3,388 AI/s` on shallow ply-2 openings).
  - **True open-loop 100% pure `/ai` d3 middlegame saturation** (`max-concurrent=1`, `max-queue=2`, `1 MiB` TT):
    - `502.9 RPS`: `502.9` completed, `0%` 503, p99 `2.12 ms`
    - `996.4 RPS`: `996.4` completed, `0%` 503, p99 `1.92 ms`
    - **`1,776.3 RPS` (saturation):** `1,229.2` completed / SLO goodput, **`77/250` (`30.8%`) shed (`503`)**, `0` errors, p99 **`4.29 ms`**
    - **`3,310.2 RPS` (overload):** `1,180.6` completed / SLO goodput, **`193/300` (`64.3%`) shed (`503`)**, `0` errors, p99 **`7.18 ms`**
    - **`201.7 RPS` (recovery):** `100/100` (`0%` 503), p99 **`2.06 ms`**, `queueDepth=0`.

## 6. Machine-Readable Datasets
Consolidated frontend-consumable evidence lives in [`docs/benchmarks/lab_datasets.json`](benchmarks/lab_datasets.json) (generated by `scripts/bench/build_lab_datasets.py`), with raw per-milestone CSV/JSON/PGN files under `docs/benchmarks/`.
