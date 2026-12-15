# Reproducing Phase 03C

Run from the repository root on a clean checkout of the validation commit. Use an empty output directory containing only the Phase 03C source helpers and this README. For example, copy the checkout to a fresh worktree and move the existing Phase 03C result files aside there. The scripts use target/validation for temporary builds. Run Maven clean only before creating that directory. No public hosts are used for the HTTP workloads.

```bash
export JAVA_HOME=$(/usr/libexec/java_home)
export PATH="$JAVA_HOME/bin:$PATH"
d=docs/performance/phase03c
t=target/validation
shasum -a 256 -c docs/performance/phase03a/corpus.sha256
mvn --batch-mode -Dtest=TranspositionTest test > "$d/tt.log" 2>&1
bash "$d/build.sh"
bash "$d/policy.sh"
python3 "$d/policy.py" > "$d/policy.csv"
python3 "$d/cumulative.py"
python3 "$d/summary.py" > "$d/deltas.txt"
bash "$d/gate.sh"
git archive HEAD web | tar -x -C "$t"
(cd "$t/web" && npm install --no-audit --no-fund --ignore-scripts --fetch-retries=1)
python3 "$d/httpbench.py"
python3 "$d/httpstats.py"
# Set LOCAL_CHROMIUM to an installed headless shell or use the Playwright default.
bash "$d/web.sh"
python3 "$d/review.py"
```

## Workloads

- **Policy.** Per configuration, three JVMs in rotated order. Twelve fixtures from the frozen corpus span six openings, poisoned-rook, closed-center, minor-pieces, pawns, rook-pawn and knight-repeat. Equal weight per fixture. Test one and four workers on a shared engine with independent game snapshots. Each worker computes expected results, warms four passes and waits at a barrier. There are 32 timed passes at depth 2, 16 each at depths 1 and 3 across workers. Each call measures search time and calling-thread allocation. Batch throughput includes result checks and row construction. The CSV reports medians of three JVM nearest-rank percentiles, per-search means of work and bytes, and throughput ranges. These are synthetic mixes without production traffic weights.
- **Cumulative.** The original and corrected-original classpaths use the extracted a82a26e build. The latter shadows only ChessAI with the checked-leaf block from 511ba02. The off classpath overlays 511ba02 search on the final low-level engine. The on build is 6c4a14a production code. No other production source changed afterward. Corpus.java, its three depth-2 preheat passes and all 102 cases are unchanged. To bound the slower historical runs, use two warmups and seven measurements per case in each of three independent JVMs per build. This differs from Phase 03B's five and twenty. Per case take the median JVM p50, pooled nearest-rank p95 (20th of 21) and median allocated bytes. Aggregate latency columns are medians of cases. Geometric means and median reductions weight cases equally. Nodes and allocation sum one representative search per case. Each process has a 600-second limit. Incomplete runs fail the summary. The original/final pairs alternate order. The three off runs are separate, after the other runs. Some setup work, including the isolated npm install, overlapped the first original run. Local background activity is uncontrolled.
- **Resource checks.** Use a diagnostic copy that asserts no checked static evaluation and counts checked expansions. Each stress fixture starts a separate JVM with 256 MiB heap, 512 KiB thread stacks, two reported processors and an eight-second wall limit. The monitor uses macOS wait4 peak RSS in bytes and CPU seconds for the whole process. Allocation and elapsed nanoseconds enclose just the search call. The first five synthetic fixtures enter unpruned quiescence at absolute ply 10 and qply 8. Two tactical corpus searches use depth 4 and two unpruned controls request depth 1. A timeout has no score or completed search statistics.
- **HTTP.** Two sequential Spring Boot jar launches bound to 127.0.0.1 with the same lightweight Java monitoring agent. Node uses a keep-alive connection pool and closed-loop clients. Warm up with 64 sessions then 32 more before each concurrency. Each level uses 640 independent sessions, with 160 at depth 1, 320 omitting depth and 160 at depth 3. Rotate eight human openings. Each timed cycle creates, plays, requests AI, undoes and deletes. Client latency in microseconds ends after the response body. Throughput includes parsing and checks. Each response must have the expected status, unique session identity and legal state transitions verified with chess.js, ignoring unreachable en passant notation. Unexpected errors and 15-second socket timeouts fail the run. Negative probes outside measurement cover depths 0/4, illegal play and retrieval after deletion. Server CPU, used heap and collector counters are sampled about every 50 ms. Deltas use the closest samples to each boundary. Peak sampled heap is neither retained memory nor peak RSS.
- **Longer HTTP games.** Game creation has no FEN import. The client plays deterministic legal moves that favor exchanges, with up to five seeds at depths 1/2 and one shorter trajectory at depth 3. For descriptive coverage, classify at most 12 pieces as endgame and other positions from turn 9 as middle. Keep these serial observations separate from opening throughput. They do not establish stage-specific tail performance.
