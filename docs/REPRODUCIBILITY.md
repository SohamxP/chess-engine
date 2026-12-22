# Reproducibility Guide (Milestones 1–9)

## Environment Pins
- **Hardware:** Apple M4 MacBook Air, 10 cores (4P + 6E), 16 GB unified memory, passive cooling
- **OS:** macOS 27.2.1 (26B131) arm64 (`Darwin 27.2.0`)
- **JDK:** Temurin OpenJDK 25.0.1+8-LTS (`JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home`)
- **Build:** Maven 3.9.12, Node.js 22
- **Corpus integrity:** `shasum -a 256 -c docs/performance/phase03a/corpus.sha256`

## Full Automated Verification
```sh
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home
mvn --batch-mode clean verify
cd web && npm test && npm run build
```

## Milestone Benchmarks
Compile benchmark helpers once:
```sh
mkdir -p target/m1-bench/classes
"$JAVA_HOME/bin/javac" -cp target/classes:target/test-classes -d target/m1-bench/classes \
  scripts/bench/M1BaselineRunner.java scripts/bench/JfrSummary.java \
  scripts/bench/M2BitboardBench.java scripts/bench/M3SearchAblation.java \
  scripts/bench/M4JvmAndTtBench.java scripts/bench/M5ParallelBench.java \
  scripts/bench/TournamentHarness.java scripts/bench/M7EvalMatch.java
```

| Milestone | Command | Raw Output |
|---|---|---|
| M1 | See [`docs/benchmarks/baseline-m1/README.md`](benchmarks/baseline-m1/README.md) | `docs/benchmarks/baseline-m1/` |
| M2b | `"$JAVA_HOME/bin/java" -Xmx4g -cp target/m1-bench/classes:target/classes:target/test-classes M2BitboardBench docs/benchmarks/milestone-m2/bitboard_bench.csv` | `bitboard_bench.csv` |
| M3 | `"$JAVA_HOME/bin/java" -Xmx4g -cp target/m1-bench/classes:target/classes:target/test-classes M3SearchAblation docs/performance/phase03a/corpus.tsv docs/benchmarks/milestone-m3/ablation.csv` | `ablation.csv` |
| M4 | `"$JAVA_HOME/bin/java" -Xmx2g -cp target/m1-bench/classes:target/classes:target/test-classes M4JvmAndTtBench tt_sizes docs/benchmarks/milestone-m4/tt_sizes_after.csv` | `tt_sizes_after.csv`, `fork_1..3.csv`, `jfr_*.txt` |
| M5 | `"$JAVA_HOME/bin/java" -Xmx2g -cp target/m1-bench/classes:target/classes:target/test-classes M5ParallelBench docs/benchmarks/milestone-m5/parallel_scaling.csv` | `parallel_scaling.csv` |
| M6 | `"$JAVA_HOME/bin/java" -Xmx2g -cp target/m1-bench/classes:target/classes:target/test-classes TournamentHarness docs/benchmarks/milestone-m6` | `matches.json`, `*.pgn` |
| M7 | `"$JAVA_HOME/bin/java" -Xmx2g -cp target/m1-bench/classes:target/classes:target/test-classes M7EvalMatch docs/benchmarks/milestone-m7` | `matches.json`, `*.pgn` |
| M8 | Start jar on `127.0.0.1:18082` with `-Xmx512m -Dplysense.search.max-concurrent=2 -Dplysense.search.max-queue=4 -Dplysense.search.tt-mib=2`, then `node scripts/bench/m8_saturation_bench.mjs 18082 docs/benchmarks/milestone-m8/saturation_bench.json` | `api_bench_m8.json`, `saturation_bench.json` |
| M9 | `python3 scripts/bench/build_lab_datasets.py` | `docs/benchmarks/lab_datasets.json` |

| M10 | 3-fork `c8ee578` vs `FINAL`, holdout 100 ms tournament, open-loop pure `/ai` benchmark | `docs/benchmarks/milestone-m10/` |

## Vue 3 + Frappe UI Showcase (`web-vue/`, Milestones F1–F9)
```sh
cd web-vue
npm ci --no-audit --no-fund
npm test          # 86 unit tests (domain logic, bitboard mirror, search sims, canonical lab datasets)
npm run build     # vue-tsc --noEmit && vite build (stages Stockfish 19 Lite WASM)
npm run test:e2e  # Playwright against live Spring Boot API on :8080 + Vite on :5174
```
If using a pre-installed Playwright Chromium binary locally:
```sh
PLAYWRIGHT_EXECUTABLE_PATH=/path/to/chrome-headless-shell npm --prefix web-vue run test:e2e
```
Note: `web/` (React 19) remains untouched as a rollback frontend.

## Production Container Verification (F10)
```sh
# Build & verify default Vue 3 + Frappe UI image
docker build --tag plysense:f10-vue .

# Rollback build (original React 19 frontend)
docker build --build-arg FRONTEND_DIR=web --tag plysense:rollback .

# Controlled React vs Vue Playwright comparison
node scripts/bench/compare_frontends.mjs
```
Results recorded in [`docs/benchmarks/milestone-f10/frontend_comparison.json`](benchmarks/milestone-f10/frontend_comparison.json).

Note: Binary `*.jfr` recordings are generated locally and intentionally excluded from Git commits; text summaries (`jfr_summary.txt`, `jfr_before.txt`, `jfr_after.txt`) are committed.
