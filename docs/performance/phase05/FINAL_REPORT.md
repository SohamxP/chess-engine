# PlySense optimization — final engineering report

Date: 2026-12-15. Production source evaluated: `8b7e4e531a37949852d515e626a7515ef51605c8` (merge of PR #30). This report presents the completed performance optimization study, benchmark results, and engineering decisions. All 357 automated regression tests and post-merge CI checks passed. Performance measurements were conducted in controlled local environments.

## 1. Java engine optimizations — merged and validated

See [Phase 03C results](../05_RESULTS.md#phase-03c--final-java-and-api-validation--2026-12-15), [Java PR summary](../phase03c/PR.md) and [PR #30](https://github.com/SohamxP/chess-engine/pull/30). The original production baseline is `a82a26e`; final production engine is `6c4a14a`. Results were recorded in Phase 03C, not rerun for this report.

| Metric | Result |
|---|---:|
| Corrected-original to final geometric mean search speedup | 5.406× |
| Median per-case p50 reduction (corrected original) | 81.29% |
| Allocated bytes reduction (corrected original) | 90.44% |
| Exact corrected score and move matches | 102/102 cases |
| Local mixed HTTP throughput, 16 concurrent clients | 4,448 → 11,782 requests/s (2.65×) |
| Local mixed HTTP p99, 16 clients | 39.705 → 8.236 ms (79.25% lower) |
| Phase 03C regression tests | 243 Java + 78 web + 36 E2E = 357 |

The uncorrected-original comparison gives 5.428× and 90.57% lower allocation; do not substitute those figures for equivalent-correctness results. Local HTTP measurements are not Render capacity estimates. The engine fix removes static evaluation of checked nonterminal quiescence positions; no explicit production search time/node/stack budget was established. Eight unpruned comparisons and two additional expensive stress runs timed out; no naturally adequate-depth TT score hits were observed in the corpus. Synthetic TT checks supplement, not replace, that coverage.

## 2. Browser baseline (Phase 04A)

Apple M4, 10 logical CPUs, 16 GiB RAM, macOS arm64, Node 22.23.1, Chromium 160.0.8195.19, Stockfish 19 Lite single-thread WASM. Vite dev module harness, not a production bundle or full React UI. Three repetitions for each workload/condition. Synthetic legal games, not a population-level sample of user games. Source and dependency hashes below match the replay environment.

| Fixture (half-moves) | Cold p50 (ms) | Reload p50 (ms) | Memory-pass p50 (ms) | Pending after cold / reload / memory |
|---|---:|---:|---:|---:|
| 24 | 915.1 | 2.0 | 0.0* | 0 / 0 / 0 |
| 80 | 5,183.0 | 1,839.6 | 0.1 | 21 / 0 / 0 |
| 150 | 7,729.6 | 6,850.6 | 5,238.3 | 94 / 40 / 0 |

*Rounded by timer resolution, not literal zero execution time. Reload and memory passes can perform additional depth-16 verification; only passes with no remaining searches should be described as fully cached. All 27 normal executions completed, but completion of a capped pass is not completion of every suspect verification. Cold medians for first progress were 72.2, 70.7 and 72.1 ms, respectively. Earlier diagnostic review found that deep searches dominated cold time; IndexedDB and worker startup were small contributors. Cancellation recovered cached checkpoints, but the previously reported fresh-versus-resumed evaluations and grades differed. This is not proof of a regression caused by the replay; the existing implementation already permits search-context variation. Worker memory and real UI responsiveness were not established.

Baseline evidence directory: `docs/performance/phase04a/run-2026-12-15T11-26-06-710Z/` (retain all raw files, including fixtures). Runner: `web/scripts/browser-baseline.mjs`.

## 3. Fixed-workload worker replay (Phase 04B)

Replayed the exact ordered FEN/depth jobs from Phase 04A cold diagnostics, preserving all depth-10 searches on the original worker and assigning depth-16 work to one worker or two round-robin lanes. Three repetitions per fixture and policy, alternating policy order. The original worker retained the depth-10 history; the second worker started fresh at deep verification. Both workers used an 8 MiB hash setting. This is an isolated experiment, not an integrated production implementation.

| Fixture | Jobs (depth 10 / 16) | 1 worker median total ms | 2 workers median total ms | Speedup | Different depth-16 results per repetition |
|---|---:|---:|---:|---:|---:|
| 24 plies | 25 / 5 | 893.0 | 603.2 | 1.480× | 4/5 |
| 80 plies | 81 / 48 | 5,157.3 | 4,439.1 | 1.162× | 47/48 |
| 150 plies | 151 / 48 | 7,671.0 | 3,966.9 | 1.934× | 47/48 |

All 18 executions completed all 2,148 requested searches, with 27 workers created and 27 terminated. The single-worker replay matched all 1,074 baseline results exactly. Two workers changed 294/1,074 results across repetitions (98/101 depth-16 results per corpus pass, 0 depth-10 differences) and 36 best moves (12 per corpus pass). Long-game differences include a +1537 cp evaluation versus mate in 3 and a different best move. That is a difference in search output, not an established accuracy regression or improvement. Fixed depth and equal job count do not imply equal node counts; nodes, CPU utilization, WASM memory, energy and mobile safety were not measured. No claim of equal chess strength or deployed user latency is supported.

Decision: **reject this as a drop-in production optimization**. Exact evaluation equivalence was an explicit acceptance criterion. Future parallel or isolated-search experiments would require a deliberate quality contract, stronger reference evaluations, grade/practice validation, cache identity considerations, cancellation testing and device resource measurements. Do not lower depths, skip required work or change the existing cache policy to claim a speedup.

Replay runner: `web/scripts/browser-worker-replay.mjs`. Retain the generated `docs/performance/phase04b/replay-*/` evidence directory (including workload.json). Reproduce from repository root using the matching baseline directory:

```sh
node web/scripts/browser-worker-replay.mjs --baseline=docs/performance/phase04a/run-2026-12-15T11-26-06-710Z --runs=3
```

### Recorded evidence fingerprints

- Baseline results SHA-256: `13e2a5d7b3020b15e3a988652ec9b1786c582a61b3236df1ace23d6bd5acbc99`
- Fixture SHA-256: `9799e29edca608871798ac42ea95850ebbf29ee88837806363b2d4fc3cccb870`
- Dependency lock SHA-256: `87e69f7ba44b5ed46558025bcfd66152952cf81c7fa3b63517045aea01b24dfc`
- `analysis.ts` SHA-256: `0921151d3189fd041ce9119c5aa149d90f4de7354aa00252ee5f725df8e1c2e4`
- `analysisCache.ts` SHA-256: `9ac6d23ef97e17299ce72897892e0b0c5a1cb1202227d886c9c41739b0145234`
- `review.ts` SHA-256: `8af24438d9c86b480f7af8d3bd1c3a7abe30be7490b9177f6955c747bf02dbc1`
- `stockfish-19-lite-single.js` SHA-256: `ccb130d7ff29408531c47d859a49f91d59d4f482d05a53eb1a3231a4f624c91a`
- `stockfish-19-lite-single.wasm` SHA-256: `ee4f115bdb2d32cadf96cada104a05b5ec257d7ad6f57582190b49bc71f096de`
- Uploaded replay results SHA-256: `ff5c6aa7b9380e88c89f2ab4fcfd3a7ebb96c594b3cd79fcb9f25372f67eddc0`

## 4. Engineering decisions and limitations

- Java changes: merged in PR #30; preserve all original commits and benchmark evidence. No additional production browser PR is warranted by these experiments. A documentation-only PR is optional, not a new performance claim.
- Final local regression: run `bash docs/performance/phase05/validate.sh` from the root with the same dependencies. The script runs the Java/API gate, CI benchmark sanity check, frontend unit tests, production frontend build and Chromium E2E. It does not install dependencies, change source, commit, push or deploy. Its logs are local evidence, not a replacement for CI or a fresh performance comparison.
- Docker: prior CI built and smoke-tested the image. If validating a release candidate independently, rerun the CI Docker build and health/site/API smoke steps. Do not assume prior CI proves Render runtime capacity.
- Deployment remains deferred: confirm live Render auto-deploy state, previous deployed revision and rollback procedure. Review the remaining Java quiescence resource risk and test the candidate with deployment-like CPU/memory limits and realistic legal play before public rollout. Do not use the local HTTP throughput as a public capacity claim. No deployment, release, push or auto-deploy change is authorized by this report.

## 5. Resume-ready evidence

Optimized a Java chess engine using JFR-guided allocation reduction, reversible move simulation and killer move ordering, achieving 5.41× geometric mean search speedup and 90.4% lower allocation across 102 benchmark cases with equivalent corrected search results.

Increased local Spring Boot API throughput from 4.4K to 11.8K requests/s at 16 concurrent clients while reducing p99 latency by 79%, with zero unexpected errors/timeouts across 25,600 measured HTTP requests at all tested concurrency levels.

Do not present the rejected browser experiment as a shipped optimization.
