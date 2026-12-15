"""Compare one deterministic pass of each implementation and summarize timing runs."""
import csv
from collections import Counter
from pathlib import Path
from statistics import median

here = Path(__file__).parent


def read(path):
    with path.open() as stream:
        return list(csv.DictReader(stream))


def key(row):
    return row["id"], int(row["depth"])


versions = {"before": here.parent / "phase03a", "after": here}
cases = {name: {key(r): r for r in read(path / "summary.csv")} for name, path in versions.items()}
old, new = cases.values()
assert old.keys() == new.keys() and len(new) == 102
traces = read(here / "depths.csv")
caps = {key(r) for r in traces if int(r["checked_stand_pat"])}
assert caps == {key(r) for r in read(here / "before-audit.csv") if int(r["checked_at_cap"])}
fields = "nodes qnodes cutoffs tt cp uci".split()
with (here / "changes.csv").open("w") as stream:
    out = csv.writer(stream, lineterminator="\n")
    out.writerow(["id", "depth", "old_checked_limit", *["delta_" + f for f in fields[:4]],
                  "old_cp", "new_cp", "old_uci", "new_uci", "p50_ratio", "p95_ratio", "bytes_ratio"])
    for k, b in new.items():
        a = old[k]
        assert k in caps or all(a[f] == b[f] for f in fields)
        out.writerow([*k, int(k in caps), *[int(b[f])-int(a[f]) for f in fields[:4]],
                      a["cp"], b["cp"], a["uci"], b["uci"],
                      *[round(float(b[f])/float(a[f]), 5) for f in ("p50_ms", "p95_ms", "bytes")]])
for f in fields:
    print(f, "changed", sum(old[k][f] != new[k][f] for k in new))
for name, data in cases.items():
    rows = [r for r in traces if r["version"] == name]
    visits = Counter()
    dist = Counter()
    for r in rows:
        visits[key(r)] += int(r["visits"])
        dist[int(r["qply"])] += int(r["visits"])
    assert visits == {k: int(r["qnodes"]) for k, r in data.items()}
    print(name, "qply visits", sorted(dist.items()), "max ply", max(int(r["max_absolute_ply"]) for r in rows))
    for f in ("live_check", "checked_eval", "checked_stand_pat", "checked_expanded"):
        print(f, sum(int(r[f]) for r in rows))
    for d in (2, 3, 4, 5, None):
        group = [r for k, r in data.items() if d is None or k[1] == d]
        print(name, d, *[median(float(r[f]) for r in group) for f in ("p50_ms", "p95_ms", "bytes")],
              *[sum(int(r[f]) for r in group) for f in ("nodes", "qnodes", "bytes")])
refs = read(here / "reference.csv")
done = [r for r in refs if r["fast_cp"] != "timeout"]
assert all(r["fast_cp"] == r["plain_cp"] and r["fast_uci"] == r["plain_uci"] for r in done)
print("reference matches", len(done), Counter(r["depth"] for r in done))
print("timeouts", [key(r) for r in refs if r not in done])
