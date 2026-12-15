"""Validate the frozen workload and compute equal-weight JVM summaries."""
from pathlib import Path
from statistics import median
import csv
import sys

here = Path(__file__).parent
with (here / "corpus.tsv").open() as stream:
    fixtures = list(csv.DictReader(stream, delimiter="\t"))
cases = {(f["id"], depth): f["group"] for f in fixtures for depth in range(2, int(f["maxDepth"]) + 1)}
if len(fixtures) != 32 or len(cases) != 102:
    raise ValueError("Unexpected corpus")
stats = {}
metrics = {k: [] for k in cases}
for run in range(1, 4):
    samples = {k: [] for k in cases}
    with (here / f"baseline-{run}.csv").open() as stream:
        for row in csv.DictReader(stream):
            k = (row["id"], int(row["depth"]))
            signature = tuple(row[x] for x in ("nodes", "qnodes", "cutoffs", "tt", "cp", "uci"))
            if cases[k] != row["group"] or signature != stats.setdefault(k, signature):
                raise ValueError(f"Work or result mismatch {k}")
            if int(row["sample"]) != len(samples[k]) + 1:
                raise ValueError(f"Out-of-sequence sample {k}")
            samples[k].append((int(row["ns"]), int(row["bytes"])))
    for k, values in samples.items():
        if len(values) != 20 or min(min(pair) for pair in values) <= 0:
            raise ValueError(f"Incomplete measurement {k}")
        ns, allocated = zip(*values)
        metrics[k].append((sorted(ns)[9], sorted(ns)[18], sorted(allocated)[9]))

out = csv.writer(sys.stdout, lineterminator="\n")
out.writerow("id,group,depth,p50_ms,min_p50_ms,max_p50_ms,p95_ms,min_p95_ms,max_p95_ms,bytes,nodes_per_second,nodes,qnodes,cutoffs,tt,cp,uci".split(","))
for k, runs in metrics.items():
    p50, p95, allocated = zip(*runs)
    latencies = [median(p50), min(p50), max(p50), median(p95), min(p95), max(p95)]
    out.writerow([k[0], cases[k], k[1], *(x / 1e6 for x in latencies), median(allocated),
                  round(int(stats[k][0]) * 1e9 / median(p50)), *stats[k]])
