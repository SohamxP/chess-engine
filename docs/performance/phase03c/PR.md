# Java Engine Performance Optimization

## Summary

Phase 01 profiling attributed 35.3% of search execution samples and 90.6% of sampled allocation weight to Board.copy. The engine rebuilt boards through arrays and strings, revalidated already legal moves and copied a board for each candidate. This branch copies rows and state directly, binds legal moves to independent search snapshots, reuses a private scratch board within a fixed-source legality scan, and compares attack piece symbols directly.

Quiescence now searches legal evasions beyond its optional tactical limit until check is resolved or play ends. The old limit incorrectly treated a checked player as free to stand still. The fix changes the countercheck depth-3 evaluation from −354 to −425 cp, retaining c4c5. Internal negamax remembers two quiet cutoff moves per ply, local to the search, after TT and tactical priorities. It sorts current legal objects only. No API depth, browser code, evaluation weights or draw policies changed.

## Production policy

Keep the simpler existing all-depth behavior from 6c4a14a. ChessGameService defaults to depth 2 and accepts 1–3. The proposed depth-4 activation would disable killers for every HTTP search. Three independent JVMs per policy ran the same 12 positions. The [policy measurements](policy.csv) include both worker counts, ranges and allocation. Rates include checks outside the timed search.

| Workers at depth 2 | Policy | p50 / p95 ms | Mean bytes | Mean nodes | Searches/s |
|---|---|---:|---:|---:|---:|
| 1 | Off | 0.904 / 8.683 | 2,930,545 | 390.25 | 558 |
| 1 | All | 0.772 / 6.121 | 2,348,289 | 314.50 | 675 |
| 1 | 4+ | 0.873 / 8.792 | 2,928,566 | 390.25 | 550 |
| 4 | Off | 0.900 / 8.833 | 2,908,503 | 390.25 | 2,175 |
| 4 | All | 0.834 / 6.102 | 2,330,722 | 314.50 | 2,789 |
| 4 | 4+ | 1.009 / 8.897 | 2,908,549 | 390.25 | 2,145 |

At depth 3, enabling killers raised four-worker throughput from 335 to 433 searches/s and reduced p95 from 39.48 to 28.40 ms. Depth 1 cannot benefit from internal ordering. Its four-worker throughput varied substantially and the enabled median was lower (18,537 vs 28,298/s), with identical nodes and similar individual search latencies. The depth-2 geometric mean case speedup was only 1.032× serially. The larger throughput difference reflects expensive positions. The Phase 03B warmed six-call mix was 2.53% slower with killers. Results depend on workload.

## Engine performance

[Raw per-case results](cases.csv), [aggregate results](cumulative.csv) and [regressions](deltas.txt) cover all 102 cases in every build without timeout. The [protocol](README.md) uses three JVMs per version on an Apple M4 with Temurin 25.0.1, default G1 and a 4 GiB maximum heap. Each search includes iterative deepening. Percentages below are direct comparisons. A positive reduction is favorable. Ranges are geometric means for corresponding JVM indices. The off runs came last, so their comparison is more exposed to time drift.

| Change | Speedup and range | Median case latency reduction | Median case p95 ms | Allocated GB per pass | Nodes | Slower p50 cases |
|---|---:|---:|---:|---:|---:|---:|
| Quiescence only on original | 1.004× (1.003–1.015) | −0.02% | 14.277 → 13.466 | 37.933 → 37.413 | 588,569 → 581,670 | 52 |
| Low-level changes with corrected quiescence | 4.886× (4.869–4.908) | 79.61% | 13.466 → 2.725 | 37.413 → 4.237 | 581,670 → 581,670 | 0 |
| Killer ordering on corrected engine | 1.107× (1.099–1.111) | 3.54% | 2.725 → 2.363 | 4.237 → 3.578 | 581,670 → 490,658 | 30 |
| Corrected original → final | 5.406× (5.393–5.431) | 81.29% | 13.466 → 2.363 | 37.413 → 3.578 | 581,670 → 490,658 | 0 |
| Original → final | 5.428× (5.407–5.487) | 81.41% | 14.277 → 2.363 | 37.933 → 3.578 | 588,569 → 490,658 | 0 |

Quiescence alone added nodes in 20 cases. Kiwipete depth 3 cost 5.55% more nodes and 4.96% more time. Treat its small aggregate timing difference as inconclusive. Killer ordering regressed most on poisoned-rook depth 4 (+6.39% p50), with the largest p95 increase on knight-race depth 2 (+37.53%). Across the entire branch all 102 cases improved p50, p95 and allocation. Nodes increased in 21 cases, most on promotion depth 2 (+13.70%). Final and corrected-original moves and scores agreed everywhere. All implementations reproduced their corresponding archived search counters.

| Original → final | Cases | Speedup | Median per-case reduction | Median p50 ms | Median p95 ms | Allocation reduction | Node reduction |
|---|---:|---:|---:|---:|---:|---:|---:|
| Depth 2 | 32 | 5.229× | 80.70% | 2.791 → 0.411 | 2.863 → 0.559 | 89.84% | 6.50% |
| Depth 3 | 32 | 5.396× | 81.67% | 14.699 → 2.547 | 14.998 → 2.579 | 90.10% | 9.03% |
| Depth 4 | 32 | 5.699× | 82.04% | 73.680 → 13.521 | 74.842 → 13.980 | 90.74% | 18.67% |
| Selected depth 5 | 6 | 5.265× | 81.86% | 11.739 → 2.293 | 12.054 → 2.333 | 88.05% | 17.54% |

## Correctness and resources

[Four synthetic tests](../../../src/test/java/com/chessengine/ai/TranspositionTest.java) inject exact, insufficient-depth, lower and upper entries into internal negamax. They verify equality cutoffs, tightening each side of the window, classification against the original window, and different histories at the same FEN. The start position has a quiet one-ply frontier, so exhaustive public play and leaf evaluation supply an independent score. A forced mate verifies the score at plies 3 and 7. Within a single root search, side and fullmove number determine ply. A cross-root table would require reconsidering mate normalization. The [actual corpus](probe.csv) still has no adequate-depth score reuse. This is unit coverage only. No TT redesign.

The [resource probes](stress.csv) use explicit process limits. Seven synthetic counterchecks reached q16 and absolute ply 18 before resolving. The seven-evasion fixture, 75-move boundary, claimable repetition and terminal fivefold fixture completed. Instrumented depth-4 Kiwipete reached q11 / absolute 15 with 4,183 checked expansions in 401 ms and 435 MB allocated cumulatively. Countercheck reached q9 / absolute 13 with 1,935 checked expansions in 256 ms and 219 MB allocated. These cold diagnostic costs include instrumentation. No checked nonterminal static returns were observed. Automatic draws and finite irreversible moves bound legal sequences, without a practical worst-case time or stack guarantee.

All [243 Maven tests](maven.log), [eight perft references](perft.csv), [12 checked witnesses](witnesses.csv), [draw and history probes](draws.txt), root identity, legal move and concurrency checks passed. All 68 completed [unpruned comparisons](reference.csv) agreed on score and move. Eight exceeded the four-second process cap. The two additional unpruned depth-1 probes on Kiwipete and countercheck exceeded eight seconds each. Neither produced a completed result. Resource use for longer adversarial sequences remains unresolved.

## Local Spring Boot HTTP results

These are end-to-end loopback requests with the unchanged API, separate from the engine timers. Each cell compares original → final. Every concurrency level used 640 new games and 3,200 measured requests per version. The workload issued equal numbers of creates, human moves, AI replies, undos and deletes. Half the games used default depth 2. Both servers passed all validations, with zero unexpected errors or timeouts across 25,600 measured requests. Independent chess.js replay verified legal responses. Session IDs were unique, undo restored each starting FEN and negative probes rejected illegal play, out-of-range depths and retrieval after deletion.

| Clients | Requests/s | p50 ms | p95 ms | p99 ms | Server CPU s | Sampled peak heap MiB | GC count / time ms |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 889 → 2,579 | 0.203 → 0.149 | 4.094 → 1.560 | 17.075 → 4.143 | 4.54 → 2.23 | 177 → 102 | 57 / 30 → 15 / 11 |
| 4 | 3,003 → 7,996 | 0.212 → 0.202 | 5.821 → 1.847 | 19.026 → 4.933 | 4.50 → 2.19 | 300 → 104 | 35 / 16 → 12 / 5 |
| 8 | 4,239 → 11,769 | 0.421 → 0.304 | 8.162 → 2.361 | 24.502 → 7.040 | 5.81 → 2.02 | 328 → 150 | 28 / 14 → 8 / 4 |
| 16 | 4,448 → 11,782 | 1.286 → 0.914 | 18.161 → 4.021 | 39.705 → 8.236 | 5.81 → 2.00 | 431 → 205 | 26 / 15 → 6 / 4 |

[Endpoint percentiles](tails.csv) show default-depth AI replies at one client dropping from 1.929 / 2.698 / 3.146 ms to 0.548 / 0.858 / 1.051 ms (p50 / p95 / p99). At 16 clients those percentiles changed from 4.898 / 12.774 / 27.591 to 1.562 / 3.407 / 4.171 ms. Some small tails varied in the other direction, including depth-1 serial AI p99 from 0.781 to 0.805 ms. Each server ran once, original first. The client shared the same machine. Throughput may be client-limited and these results do not estimate deployed capacity.

[Longer games](stages.csv) used actual moves because game creation does not accept FEN. Both builds produced the same human/AI sequences across 165 turns. At depth 2, median AI latency changed from 11.686 to 2.775 ms on 50 middlegame turns and 3.523 to 1.315 ms on 15 endgame turns. Depth 3 reached the middle game only. These small supplemental samples are descriptive.

## Reproduction and follow-up

See [commands and workloads](README.md), [environment](environment.txt), [HTTP aggregates](http.csv), [baseline requests](original-requests.csv) and [final requests](final-requests.csv). Browser optimizations, TT redesign, incremental hashing, bitboards, recursive make/unmake and additional ordering or pruning heuristics remain deferred. No playing-strength conclusion. No public infrastructure was tested.

## Integration and review

The [web suite](web-test.log) passed 78 tests, the [TypeScript and Vite build](web-build.log) passed, and [36 Playwright checks](web-e2e.log) passed with the final Spring Boot jar and local Chromium headless shell revision 1223. The isolated web checkout used [these versions](web-versions.txt). No browser source or workspace dependency file was edited.

Review against local main a82a26e covered the five Java engine files, regression tests and performance evidence. No API, web or unrelated tracked changes were found. [Review checks](review.py) found no common credential patterns or files over 1 MB. The largest profiling file was 473,920 bytes. The five earlier JFR recordings contained zero initial environment-variable or system-property events. The scan is heuristic. Earlier console logs contain machine paths and whitespace. No new binary profiles or build outputs are included.
