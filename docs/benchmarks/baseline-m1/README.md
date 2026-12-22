# Milestone 1 Reproducible Baseline

Captured on branch `perf/engine-infrastructure` at `c8ee578e84781f420a476db899dba3f82698c918` with **zero production code changes**.

## Environment
See [`environment.json`](environment.json): Apple M4 MacBook Air (10 cores, 16 GB RAM, passive cooling), macOS 27.2.1 arm64, Temurin OpenJDK 25.0.1+8-LTS, Maven 3.9.12.

## Artifacts
| File | Contents |
|---|---|
| `environment.json` | Hardware, OS, JDK, Git revision, custom vs. Stockfish boundary |
| `perft.csv` | 21 canonical perft checks (6 positions, public API & `SearchNode`) with NPS & allocations |
| `microbench.csv` | `generateAllLegalMoves`, `boardCopy`, `getSearchKey`, `evaluate`, `isKingInCheck` on 12 positions |
| `search_corpus.csv` | Raw 102-case corpus measurements (`docs/performance/phase03a/corpus.tsv`, 2 warmups, 7 runs) |
| `summary.json` | Per-depth medians, EBF (`n_d/n_{d-1}` and `n^(1/d)`), Phase 03C parity, TT summary |
| `tt_diagnostics.csv` | Exact TT lookups, hits, adequate-depth hits, stores, overwrites, peak entries, key lengths |
| `jfr_summary.txt` | CPU leaf/inclusive frames, allocation classes/sites, GC pause summary |
| `engine_benchmark_d2.csv`, `engine_benchmark_d3.csv` | Standard `EngineBenchmark` (15 runs each) |
| `api_bench.json` | Loopback mixed HTTP search workload (1/4/8/16 clients, 160 games/level, `-Xmx512m`) |

## Reproduce
```sh
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home
OUT=docs/benchmarks/baseline-m1
CP=target/m1-bench/classes:target/classes:target/test-classes

mvn --batch-mode -o test-compile
shasum -a 256 -c docs/performance/phase03a/corpus.sha256

mkdir -p target/m1-bench/classes "$OUT"
"$JAVA_HOME/bin/javac" -cp target/classes:target/test-classes \
  -d target/m1-bench/classes scripts/bench/M1BaselineRunner.java scripts/bench/JfrSummary.java

"$JAVA_HOME/bin/java" -cp "$CP" M1BaselineRunner perft docs/performance/phase03a/corpus.tsv "$OUT"
"$JAVA_HOME/bin/java" -cp "$CP" M1BaselineRunner micro docs/performance/phase03a/corpus.tsv "$OUT"
"$JAVA_HOME/bin/java" -Xmx4g -cp "$CP" M1BaselineRunner search docs/performance/phase03a/corpus.tsv "$OUT" 2 7
"$JAVA_HOME/bin/java" -Xmx4g -XX:StartFlightRecording=filename="$OUT/m1_profile.jfr",settings=profile,dumponexit=true \
  -cp "$CP" M1BaselineRunner profile docs/performance/phase03a/corpus.tsv "$OUT"
"$JAVA_HOME/bin/java" -cp "$CP" JfrSummary "$OUT/m1_profile.jfr" > "$OUT/jfr_summary.txt"
python3 scripts/bench/tt_probe.py
python3 scripts/bench/analyze_m1.py

"$JAVA_HOME/bin/java" -Xmx4g -cp target/classes:target/test-classes \
  com.chessengine.benchmark.EngineBenchmark --depth=2 --warmup=3 --runs=15 > "$OUT/engine_benchmark_d2.csv"
"$JAVA_HOME/bin/java" -Xmx4g -cp target/classes:target/test-classes \
  com.chessengine.benchmark.EngineBenchmark --depth=3 --warmup=5 --runs=15 > "$OUT/engine_benchmark_d3.csv"

# Loopback API benchmark (separate terminal or backgrounded jar on 127.0.0.1:18080):
"$JAVA_HOME/bin/java" -Xmx512m -Dserver.address=127.0.0.1 -Dserver.port=18080 \
  -jar target/chess-engine-1.0.0.jar &
node scripts/bench/api_bench.mjs 18080 "$OUT/api_bench.json" 160
```

Notes: `m1_profile.jfr` (1.2 MB binary) is generated locally and omitted from Git staging. Loopback API throughput is not deployed capacity; `/healthz` is excluded from search throughput.
