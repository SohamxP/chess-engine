"""Validate all measurements, then give each case equal weight for latency ratios."""
import csv
from pathlib import Path
from statistics import geometric_mean, median

here = Path(__file__).parent
versions = ("base", "cand")


def read(path):
    with path.open() as stream:
        return list(csv.DictReader(line for line in stream if not line.startswith("#")))


def index(path):
    return {(r["id"], int(r["depth"])): r for r in read(path)}


def output(name, rows):
    with (here / name).open("w") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def same(a, b, fields):
    assert a.keys() == b.keys() and len(a) == 102
    for k in a:
        for f in fields.split():
            assert a[k][f] == b[k][f], (k, f, a[k][f], b[k][f])


base, cand = [index(here / f"{v}-summary.csv") for v in versions]
stats = "nodes qnodes cutoffs tt cp uci"
same(base, index(here.parent / "phase03q" / "summary.csv"), stats)
same(base, cand, "cp uci")
probe = {}
for v, data in zip(versions, (base, cand)):
    probe[v] = index(here / f"{v}-probe.csv")
    same(data, probe[v], stats)
    print(v, "checked", sum(int(r["checked"]) for r in probe[v].values()),
          "maxQ", max(int(r["maxQ"]) for r in probe[v].values()))
    for f in ("exact", "lower", "upper"):
        print(v, f, sum(int(r[f]) for r in probe[v].values()))
    assert len(read(here / f"{v}-witnesses.csv")) == 12

refs = read(here / "reference.csv")
ok = [r for r in refs if r["fast_cp"] != "timeout"]
assert all(r["fast_cp"] == r["plain_cp"] and r["fast_uci"] == r["plain_uci"] for r in ok)
print("reference matches", len(ok), "timeouts", [(r["id"], r["depth"]) for r in refs if r not in ok])

# Paired JVM p50 estimates, identical nearest-rank definition to Phase 03A.
p50 = {}
for v in versions:
    for run in range(1, 4):
        samples = {k: [] for k in base}
        for r in read(here / f"{v}-{run}.csv"):
            samples[r["id"], int(r["depth"])].append(int(r["ns"]))
        p50[v, run] = {k: sorted(ns)[9] for k, ns in samples.items()}


def reduction(x, y):
    return 100 * (1 - float(y) / float(x))


changes = []
for k in base:
    row = dict(id=k[0], depth=k[1])
    for f in ("p50_ms", "p95_ms", "nodes", "bytes"):
        row[f + "_reduction_pct"] = round(reduction(base[k][f], cand[k][f]), 4)
    row["pairs_faster"] = sum(p50["base", i][k] > p50["cand", i][k] for i in range(1, 4))
    changes.append(row)
output("changes.csv", changes)

aggregate = []
for depth in (2, 3, 4, 5, "all"):
    keys = [k for k in base if depth == "all" or k[1] == depth]
    ratios = [float(base[k]["p50_ms"]) / float(cand[k]["p50_ms"]) for k in keys]
    delta = [reduction(base[k]["p50_ms"], cand[k]["p50_ms"]) for k in keys]
    row = dict(depth=depth, count=len(keys), speedup=round(geometric_mean(ratios), 5),
               median_pct=round(median(delta), 3), faster=sum(x > 0 for x in delta),
               equal=delta.count(0), slower=sum(x < 0 for x in delta),
               faster2=sum(x > 2 for x in delta), within2=sum(abs(x) <= 2 for x in delta),
               slower2=sum(x < -2 for x in delta))
    for i in range(1, 4):
        row[f"pair{i}"] = round(geometric_mean(p50["base", i][k] / p50["cand", i][k] for k in keys), 5)
    for f in ("p50_ms", "p95_ms"):
        for v, data in zip(versions, (base, cand)):
            row[v + "_" + f] = round(median(float(data[k][f]) for k in keys), 6)
        row[f + "_median_pct"] = round(median(reduction(base[k][f], cand[k][f]) for k in keys), 3)
    for f in ("nodes", "bytes", "qnodes", "cutoffs", "tt"):
        x, y = [sum(int(data[k][f]) for k in keys) for data in (base, cand)]
        row["base_" + f], row["cand_" + f] = x, y
        if f in ("nodes", "bytes"):
            row[f + "_pct"] = round(reduction(x, y), 3)
    for f in ("matches", "tried", "killerCuts", "quietCuts"):
        row[f] = sum(int(probe["cand"][k][f]) for k in keys)
    aggregate.append(row)
output("aggregate.csv", aggregate)

for f in ("p50_ms_reduction_pct", "p95_ms_reduction_pct", "nodes_reduction_pct"):
    print("worst", f)
    for r in sorted(changes, key=lambda r: r[f])[:5]:
        print(*r.values())

secondary = []
for depth in (2, 3):
    signatures = {}
    for v in versions:
        runs = [read(here / f"{v}-{i}-depth{depth}.csv") for i in range(1, 4)]
        for run in runs:
            assert len(run) == 9
            for r in run:
                k = r["position"]
                assert signatures.setdefault(k, (r["score_cp"], r["best_uci"])) == (r["score_cp"], r["best_uci"])
        for name in signatures:
            rows = [r for run in runs for r in run if r["position"] == name and r["strategy"] == "alpha-beta-tt"]
            assert len(rows) == 3
            row = dict(depth=depth, version=v, position=name)
            for f in ("median_ms", "p95_ms", "median_allocated_bytes", "median_nodes"):
                row[f] = median(float(r[f]) for r in rows)
            secondary.append(row)
output("secondary.csv", secondary)

# Sensitivity to the single largest saving, and to between-run noise.
for metric in ("p50_ms", "nodes", "bytes"):
    saved = {k: float(base[k][metric]) - float(cand[k][metric]) for k in base}
    largest = max(saved, key=saved.get)
    print(metric, "largest saving", largest, saved[largest], "total saving", sum(saved.values()))
    print("totals", *(sum(float(data[k][metric]) for k in data) for data in (base, cand)))
print("faster in 0/1/2/3 pairs", [sum(r["pairs_faster"] == i for r in changes) for i in range(4)])
print("non-overlapping ranges faster/slower", sum(float(cand[k]["max_p50_ms"]) < float(base[k]["min_p50_ms"]) for k in base),
      sum(float(base[k]["max_p50_ms"]) < float(cand[k]["min_p50_ms"]) for k in base))
